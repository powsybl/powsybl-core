/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.conversion;

import com.powsybl.cgmes.conversion.export.CgmesExportContext;
import com.powsybl.cgmes.conversion.export.SshDifferenceStatements;
import com.powsybl.cgmes.conversion.export.SshExportedIdentifiables.UnsupportedChangeBehavior;
import com.powsybl.cgmes.conversion.export.SteadyStateHypothesisWriter;
import com.powsybl.cgmes.extensions.CgmesMetadataModels;
import com.powsybl.cgmes.model.CgmesMetadataModel;
import com.powsybl.cgmes.model.CgmesNames;
import com.powsybl.cgmes.model.CgmesNamespace;
import com.powsybl.cgmes.model.CgmesSubset;
import com.powsybl.cgmes.model.statement.CgmesDifferenceModel;
import com.powsybl.cgmes.model.statement.CgmesObject;
import com.powsybl.cgmes.model.statement.CgmesObjectChange;
import com.powsybl.cgmes.model.statement.CgmesProperty;
import com.powsybl.cgmes.model.statement.CgmesStatement;
import com.powsybl.commons.PowsyblException;
import com.powsybl.commons.datasource.MemDataSource;
import com.powsybl.commons.exceptions.UncheckedXmlStreamException;
import com.powsybl.commons.report.ReportNode;
import com.powsybl.commons.xml.XmlUtil;
import com.powsybl.iidm.network.Network;
import com.powsybl.triplestore.api.QueryCatalog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Import an SSH difference model into a network.
 * {@link #plan} checks the difference and makes the changes to apply. It writes nothing to the network.
 * {@link #apply} writes the changes of a plan to the network.
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
public final class CgmesDifferenceImport {

    private static final Logger LOGGER = LoggerFactory.getLogger(CgmesDifferenceImport.class);

    private static final String SUPPORTED_CONTENT_DOC = "The import supports only the content of the SSH difference export. "
        + "See the section \"SSH difference export\" of the CGMES export documentation (docs/grid_exchange_formats/cgmes/export.md).";

    private static final String APPLY_FAILURE_DOC = "See the section \"Apply of a plan\" of the CGMES import documentation "
        + "(docs/grid_exchange_formats/cgmes/import.md).";

    /**
     * The CGMES import finds the SSH subset by the "_SSH" in the name.
     */
    private static final String PARTIAL_SSH_FILE_NAME = "difference_SSH.xml";

    private static final Pattern CIM_PREDICATE = Pattern.compile("cim:(\\w+\\.\\w+)");

    private CgmesDifferenceImport() {
    }

    /**
     * Check an SSH difference model against a network, and make the change of each subject. The network does not change.
     * <p>
     * The import supports only the content of the SSH difference export: the SSH profile,
     * and the objects and properties of the partial SSH export of the network.
     * The export also writes properties that the SSH update does not read, because the network has no attribute for them.
     * The changes ignore the difference values of these properties, as the update does: the value of the export stays,
     * and a reverse value that is not the value of the export is not a conflict.
     *
     * @param network the network that receives the difference
     * @param difference the difference model
     * @param behavior what to do with a conflict or with content that the import does not support:
     *                 {@link UnsupportedChangeBehavior#FAIL} throws at the first one;
     *                 {@link UnsupportedChangeBehavior#IGNORE} logs a warning, keeps the forward values of a conflict,
     *                 and leaves out the subject of unsupported content
     * @return the plan, with the change of each subject that the difference changes
     * @throws PowsyblException if the header has no id, if the difference does not supersede the SSH model of the network
     *                          or has its id, or with {@link UnsupportedChangeBehavior#FAIL}, at the first conflict or unsupported content
     */
    public static CgmesDifferencePlan plan(Network network, CgmesDifferenceModel difference, UnsupportedChangeBehavior behavior) {
        Objects.requireNonNull(network);
        Objects.requireNonNull(difference);
        Objects.requireNonNull(behavior);
        checkId(difference.header());
        CgmesExportContext context = new CgmesExportContext(network);
        String sshProfile = CgmesNamespace.getCim(context.getCimVersion()).getProfileUri(CgmesSubset.STEADY_STATE_HYPOTHESIS.getIdentifier());
        checkProfiles(difference.header(), sshProfile, behavior);
        checkSupersedes(network, difference.header());

        SshDifferenceStatements statements = SshDifferenceStatements.of(network, context, difference.reverse(), difference.forward());
        Set<String> updatePredicates = updatePredicates(context.getCimVersion());
        List<CgmesObjectChange> changes = new ArrayList<>();
        for (String subject : statements.subjects()) {
            CgmesObjectChange change = change(subject, statements, updatePredicates, behavior);
            if (change != null && !change.reverse().sameAs(change.forward())) {
                changes.add(change);
            }
        }
        return new CgmesDifferencePlan(difference, changes);
    }

    /**
     * Apply the changes of a plan to the network with the SSH update of the CGMES import, as a partial SSH file.
     * After the apply, the SSH model and the dates of the network are those of the difference, and the state variables are not set.
     *
     * @param network the network that receives the difference: the network of the plan
     * @param plan the plan of the difference, from {@link #plan}
     * @param reportNode the report node of the update
     * @throws PowsyblException if the header of the difference has no id, if the difference does not supersede the SSH model of the network,
     *                          or if the update fails. Then the network does not change, except if the undo of the update fails:
     *                          then the exception of the undo is a suppressed exception
     */
    public static void apply(Network network, CgmesDifferencePlan plan, ReportNode reportNode) {
        apply(network, plan, new Properties(), reportNode);
    }

    /**
     * Apply the changes of a plan to the network, as {@link #apply(Network, CgmesDifferencePlan, ReportNode)},
     * with the import parameters of the SSH update. The update is always only for the objects of the plan, with the previous values.
     *
     * @param parameters the import parameters of the SSH update
     */
    public static void apply(Network network, CgmesDifferencePlan plan, Properties parameters, ReportNode reportNode) {
        Objects.requireNonNull(network);
        Objects.requireNonNull(plan);
        Objects.requireNonNull(parameters);
        Objects.requireNonNull(reportNode);
        CgmesDifferenceModel difference = plan.difference();
        checkId(difference.header());
        checkSupersedes(network, difference.header());

        CgmesExportContext context = new CgmesExportContext(network);
        CgmesMetadataModel sshModel = sshModelAfterTheApply(network, difference, context);
        MemDataSource partialSsh = new MemDataSource();
        try (OutputStream os = partialSsh.newOutputStream(PARTIAL_SSH_FILE_NAME, false)) {
            XMLStreamWriter writer = XmlUtil.initializeWriter(false, null, os);
            SteadyStateHypothesisWriter sshWriter = new SteadyStateHypothesisWriter(writer, context);
            sshWriter.writeRdfRoot();
            sshWriter.writeModelDescription(network, CgmesSubset.STEADY_STATE_HYPOTHESIS, sshModel);
            for (CgmesObjectChange change : plan.changes()) {
                sshWriter.write(change.forward());
            }
            sshWriter.writeEndDocument();
            writer.close();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (XMLStreamException e) {
            throw new UncheckedXmlStreamException(e);
        }

        updateOrLeaveUnchanged(network, plan, partialSsh, parameters, reportNode);
    }

    /**
     * Update the network, or throw and set the network back.
     */
    @SuppressWarnings("checkstyle:IllegalCatchWarning") // Every exception of the update sets the network back, and is rethrown
    private static void updateOrLeaveUnchanged(Network network, CgmesDifferencePlan plan, MemDataSource partialSsh, Properties parameters,
                                               ReportNode reportNode) {
        String id = plan.difference().header().getId();
        SshUpdateUndo undo = SshUpdateUndo.start(network);
        try {
            sshUpdate(network, partialSsh, parameters, reportNode, id);
        } catch (Exception e) {
            undo.stop();
            undoAfter(undo, e);
            throw e;
        }
        undo.stop();
    }

    @SuppressWarnings("checkstyle:IllegalCatchWarning") // The failure of the update stays the main exception
    private static void undoAfter(SshUpdateUndo undo, Exception failure) {
        try {
            undo.undo();
        } catch (Exception e) {
            failure.addSuppressed(e);
        }
    }

    private static void sshUpdate(Network network, MemDataSource partialSsh, Properties userParameters, ReportNode reportNode, String id) {
        Properties parameters = new Properties();
        parameters.putAll(userParameters);
        parameters.put(CgmesImport.UPDATE_ONLY_OBJECTS_IN_FILES, "true");
        parameters.put(CgmesImport.USE_PREVIOUS_VALUES_DURING_UPDATE, "true");
        try {
            new CgmesImport().update(network, partialSsh, parameters, reportNode);
        } catch (PowsyblException e) {
            throw new PowsyblException("The difference model " + id + " can not be imported: the SSH update fails: "
                + Objects.toString(e.getMessage(), e.getClass().getSimpleName()) + ". " + APPLY_FAILURE_DOC, e);
        }
    }

    /**
     * The header of the partial SSH file: the current SSH model with the id, the version, the description and the superseded models
     * of the difference, and the dates of the difference. A date that the difference does not give keeps the date of the network.
     */
    private static CgmesMetadataModel sshModelAfterTheApply(Network network, CgmesDifferenceModel difference, CgmesExportContext context) {
        CgmesMetadataModel header = difference.header();
        CgmesMetadataModel sshModel = CgmesExport.initializeModelForExport(network, CgmesSubset.STEADY_STATE_HYPOTHESIS, context, true, false)
            .setId(header.getId())
            .setVersion(header.getVersion())
            .setDescription(header.getDescription())
            .clearSupersedes()
            .addSupersedes(header.getSupersedes());
        ZonedDateTime scenarioTime = difference.scenarioTime() != null ? difference.scenarioTime() : network.getCaseDate();
        ZonedDateTime created = difference.created() != null ? difference.created() : scenarioTime.minusMinutes(network.getForecastDistance());
        context.setScenarioTime(scenarioTime).setModelCreated(created);
        return sshModel;
    }

    private static void checkId(CgmesMetadataModel header) {
        if (header.getId() == null) {
            throw new PowsyblException("The difference model can not be imported: its header has no id");
        }
    }

    private static void checkProfiles(CgmesMetadataModel header, String sshProfile, UnsupportedChangeBehavior behavior) {
        if (header.getProfiles().isEmpty()) {
            unsupported("the header of the difference model has no profile", behavior);
        }
        for (String profile : header.getProfiles()) {
            if (!sshProfile.equals(profile)) {
                unsupported("the difference model has the profile " + profile + ", but the import supports only the SSH profile " + sshProfile
                    + " of the network", behavior);
            }
        }
    }

    /**
     * Check that the difference supersedes the SSH model of the network and has a new id. It fails also with IGNORE.
     */
    private static void checkSupersedes(Network network, CgmesMetadataModel header) {
        CgmesMetadataModels models = network.getExtension(CgmesMetadataModels.class);
        CgmesMetadataModel sshModel = models != null ? models.getModelForSubset(CgmesSubset.STEADY_STATE_HYPOTHESIS).orElse(null) : null;
        if (sshModel == null) {
            throw new PowsyblException("The difference model " + header.getId() + " can not be imported: the network " + network.getId()
                + " has no SSH model in its CGMES metadata, so the plan can not check the superseded model");
        }
        String sshModelId = sshModel.getId();
        if (header.getSupersedes().isEmpty()) {
            throw new PowsyblException("The difference model " + header.getId() + " has no superseded model. It must supersede the SSH model "
                + sshModelId + " of the network");
        } else if (!header.getSupersedes().contains(sshModelId)) {
            throw new PowsyblException("The difference model " + header.getId() + " supersedes " + header.getSupersedes()
                + ", but the SSH model of the network is " + sshModelId);
        }
        if (header.getId().equals(sshModelId)) {
            throw new PowsyblException("The difference model has the id " + header.getId()
                + " of the SSH model of the network. A difference must have a new id");
        }
    }

    /**
     * The change of one subject, or null if its content is not supported and the behavior is IGNORE.
     * A property that the SSH update does not read keeps the value of the export.
     */
    private static CgmesObjectChange change(String subject, SshDifferenceStatements statements, Set<String> updatePredicates,
                                            UnsupportedChangeBehavior behavior) {
        String reason = statements.unsupportedReason(subject);
        if (reason != null) {
            unsupported(reason, behavior);
            return null;
        }
        CgmesObject current = statements.current(subject);
        Map<String, CgmesStatement> reverse = statements.reverse(subject);
        Map<String, CgmesStatement> forward = statements.forward(subject);
        List<String> conflicts = new ArrayList<>();
        List<CgmesProperty> targetProperties = new ArrayList<>();
        for (CgmesProperty property : current.properties()) {
            boolean read = isReadByUpdate(current, property, updatePredicates);
            CgmesStatement reverseStatement = read ? reverse.get(property.predicate()) : null;
            CgmesStatement forwardStatement = read ? forward.get(property.predicate()) : null;
            if (reverseStatement != null && !CgmesProperty.sameObject(reverseStatement.object(), property.object())) {
                conflicts.add(property.predicate() + ": reverse " + reverseStatement.object() + ", network " + property.object());
            } else if (reverseStatement == null && forwardStatement != null) {
                conflicts.add(property.predicate() + ": no reverse value, network " + property.object());
            }
            targetProperties.add(forwardStatement != null ? new CgmesProperty(property.predicate(), forwardStatement.object(), forwardStatement.resource()) : property);
        }
        if (!conflicts.isEmpty()) {
            conflict("the reverse values of " + current.type() + " " + subject + " are not the values of the network: " + conflicts, behavior);
        }
        return new CgmesObjectChange(current, new CgmesObject(current.subject(), current.type(), targetProperties));
    }

    /**
     * The predicates that the queries of the SSH update read for the CIM version, as {@code Class.property}.
     */
    private static Set<String> updatePredicates(int cimVersion) {
        QueryCatalog queryCatalog = new QueryCatalog(String.format("CIM%d%s.sparql", cimVersion, Conversion.QUERY_CATALOG_NAME_UPDATE));
        Set<String> predicates = new HashSet<>();
        queryCatalog.values().forEach(query -> CIM_PREDICATE.matcher(query).results().forEach(result -> predicates.add(result.group(1))));
        return predicates;
    }

    /**
     * True if the SSH update reads the property. The update uses {@code RegulatingControl.discrete} only to find the control,
     * and the target deadband only of a discrete control.
     */
    private static boolean isReadByUpdate(CgmesObject current, CgmesProperty property, Set<String> updatePredicates) {
        boolean read = updatePredicates.contains(property.predicate()) && !CgmesNames.REGULATING_CONTROL_DISCRETE.equals(property.predicate());
        if (read && CgmesNames.REGULATING_CONTROL_TARGET_DEADBAND.equals(property.predicate())) {
            read = current.properties().stream()
                .anyMatch(p -> CgmesNames.REGULATING_CONTROL_DISCRETE.equals(p.predicate()) && Boolean.parseBoolean(p.object()));
        }
        return read;
    }

    /**
     * The policy for content that the import does not support: fail, or log a warning and leave out the subject.
     */
    private static void unsupported(String reason, UnsupportedChangeBehavior behavior) {
        String message = "The difference model can not be imported: " + reason + ". " + SUPPORTED_CONTENT_DOC;
        if (behavior == UnsupportedChangeBehavior.FAIL) {
            throw new PowsyblException(message);
        }
        LOGGER.warn("{}", message);
    }

    /**
     * The policy for a conflict: fail, or log a warning and keep the forward values.
     */
    private static void conflict(String reason, UnsupportedChangeBehavior behavior) {
        String message = "Conflict in the difference model: " + reason;
        if (behavior == UnsupportedChangeBehavior.FAIL) {
            throw new PowsyblException(message);
        }
        LOGGER.warn("{}. The plan keeps the forward values", message);
    }
}
