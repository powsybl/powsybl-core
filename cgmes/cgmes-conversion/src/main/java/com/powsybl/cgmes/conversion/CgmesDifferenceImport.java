/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.conversion;

import com.powsybl.cgmes.conversion.export.CgmesExportContext;
import com.powsybl.cgmes.conversion.export.EqDifferenceApply;
import com.powsybl.cgmes.conversion.export.EqDifferenceStatements;
import com.powsybl.cgmes.conversion.export.EquipmentExport;
import com.powsybl.cgmes.conversion.export.SshDifferenceStatements;
import com.powsybl.cgmes.conversion.export.SshExportedIdentifiables.UnsupportedChangeBehavior;
import com.powsybl.cgmes.conversion.export.SteadyStateHypothesisWriter;
import com.powsybl.cgmes.extensions.CgmesMetadataModels;
import com.powsybl.cgmes.extensions.CgmesMetadataModelsAdder;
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
import com.powsybl.iidm.network.OperationalLimitsGroup;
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
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Import an SSH or an EQ difference model into a network.
 * {@link #plan} checks the difference and makes the changes to apply. It writes nothing to the network.
 * {@link #apply} writes the changes of a plan to the network.
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
public final class CgmesDifferenceImport {

    private static final Logger LOGGER = LoggerFactory.getLogger(CgmesDifferenceImport.class);

    private static final String SUPPORTED_CONTENT_DOC = "The import supports only the content of the SSH difference export. "
        + "See the section \"SSH difference export\" of the CGMES export documentation (docs/grid_exchange_formats/cgmes/export.md).";

    private static final String EQ_SUPPORTED_CONTENT_DOC = "The import supports only the content of the EQ difference export. "
        + EquipmentExport.EQ_DIFFERENCE_DOC;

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
     * Check an SSH or an EQ difference model against a network, and make the change of each subject. The network does not change.
     * <p>
     * The import supports only the content of the SSH difference export: the SSH profile,
     * and the objects and properties of the partial SSH export of the network.
     * The export also writes properties that the SSH update does not read, because the network has no attribute for them.
     * The changes ignore the difference values of these properties, as the update does: the value of the export stays,
     * and a reverse value that is not the value of the export is not a conflict.
     * <p>
     * A difference model with the EQ profile is an EQ difference model. The import supports only the content of the EQ difference export:
     * the EQ and EquipmentOperation profiles, and the objects and properties of {@link EquipmentExport#exportObjects}.
     *
     * @param network the network that receives the difference
     * @param difference the difference model
     * @param behavior what to do with a conflict or with content that the import does not support:
     *                 {@link UnsupportedChangeBehavior#FAIL} throws at the first one;
     *                 {@link UnsupportedChangeBehavior#IGNORE} logs a warning, keeps the forward values of a conflict,
     *                 and leaves out the subject of unsupported content
     * @return the plan, with the change of each subject that the difference changes
     * @throws PowsyblException if the header has no id, if the difference does not supersede the SSH or EQ model of the network
     *                          or has its id, or with {@link UnsupportedChangeBehavior#FAIL}, at the first conflict or unsupported content
     */
    public static CgmesDifferencePlan plan(Network network, CgmesDifferenceModel difference, UnsupportedChangeBehavior behavior) {
        Objects.requireNonNull(network);
        Objects.requireNonNull(difference);
        Objects.requireNonNull(behavior);
        checkId(difference.header());
        CgmesExportContext context = new CgmesExportContext(network);
        Profile profile = Profile.of(difference.header(), context);
        checkProfiles(difference.header(), profile, behavior);
        checkSupersedes(network, difference.header(), profile);

        List<CgmesObjectChange> changes = new ArrayList<>();
        if (profile.isEq()) {
            EqDifferenceStatements statements = EqDifferenceStatements.of(network, context, difference.reverse(), difference.forward());
            for (String subject : statements.subjects()) {
                addIfChange(changes, change(subject, statements.unsupportedReason(subject), statements.current(subject),
                    statements.reverse(subject), statements.forward(subject), profile, behavior));
            }
        } else {
            SshDifferenceStatements statements = SshDifferenceStatements.of(network, context, difference.reverse(), difference.forward());
            for (String subject : statements.subjects()) {
                addIfChange(changes, change(subject, statements.unsupportedReason(subject), statements.current(subject),
                    statements.reverse(subject), statements.forward(subject), profile, behavior));
            }
        }
        return new CgmesDifferencePlan(difference, changes);
    }

    private static void addIfChange(List<CgmesObjectChange> changes, CgmesObjectChange change) {
        if (change != null && !change.reverse().sameAs(change.forward())) {
            changes.add(change);
        }
    }

    /**
     * Apply the changes of a plan to the network.
     * An SSH difference goes through the SSH update of the CGMES import, as a partial SSH file.
     * After the apply, the SSH model and the dates of the network are those of the difference, and the state variables are not set.
     * An EQ difference goes through the IIDM setters of the changed values, see {@link EqDifferenceApply}.
     * After the apply, the EQ model of the network is that of the difference. The dates of the network do not change.
     *
     * @param network the network that receives the difference: the network of the plan
     * @param plan the plan of the difference, from {@link #plan}
     * @param reportNode the report node of the update
     * @throws PowsyblException if the header of the difference has no id, if the difference does not supersede the SSH or EQ model of the network,
     *                          if the apply can not set a changed EQ value, or if the update fails.
     *                          Then the network does not change, except if the undo of the update fails:
     *                          then the exception of the undo is a suppressed exception
     */
    public static void apply(Network network, CgmesDifferencePlan plan, ReportNode reportNode) {
        apply(network, plan, new Properties(), reportNode);
    }

    /**
     * Apply the changes of a plan to the network, as {@link #apply(Network, CgmesDifferencePlan, ReportNode)},
     * with the import parameters of the SSH update. The update is always only for the objects of the plan, with the previous values.
     *
     * @param parameters the import parameters of the SSH update. An EQ difference does not use them
     */
    public static void apply(Network network, CgmesDifferencePlan plan, Properties parameters, ReportNode reportNode) {
        Objects.requireNonNull(plan);
        apply(network, List.of(plan), parameters, reportNode);
    }

    /**
     * Plan one EQ and one SSH difference model, or one of them, as {@link #plan}.
     *
     * @throws PowsyblException if there are two differences of one profile, or, for an EQ and an SSH difference,
     *                          if the SSH difference does not depend on the EQ difference or on the EQ model of the network
     */
    static List<CgmesDifferencePlan> plan(Network network, List<CgmesDifferenceModel> differences, UnsupportedChangeBehavior behavior) {
        Objects.requireNonNull(network);
        Objects.requireNonNull(differences);
        List<CgmesDifferencePlan> plans = eqFirst(differences, difference -> difference, new CgmesExportContext(network)).stream()
            .map(difference -> plan(network, difference, behavior))
            .toList();
        checkDependsOnEq(network, plans);
        return plans;
    }

    /**
     * Apply the plans of one EQ and one SSH difference model, or of one of them, as {@link #apply(Network, CgmesDifferencePlan, Properties, ReportNode)}.
     * The EQ plan goes first. If one apply fails, the network does not change.
     *
     * @throws PowsyblException as {@link #plan(Network, List, UnsupportedChangeBehavior)}, or as {@link #apply(Network, CgmesDifferencePlan, ReportNode)}
     */
    static void apply(Network network, List<CgmesDifferencePlan> plans, Properties parameters, ReportNode reportNode) {
        Objects.requireNonNull(network);
        Objects.requireNonNull(plans);
        Objects.requireNonNull(parameters);
        Objects.requireNonNull(reportNode);
        CgmesExportContext context = new CgmesExportContext(network);
        List<CgmesDifferencePlan> eqFirst = eqFirst(plans, CgmesDifferencePlan::difference, context);
        for (CgmesDifferencePlan plan : eqFirst) {
            CgmesMetadataModel header = plan.difference().header();
            checkSupersedes(network, header, Profile.of(header, context));
        }
        checkDependsOnEq(network, eqFirst);
        List<PlanApply> applies = new ArrayList<>();
        for (CgmesDifferencePlan plan : eqFirst) {
            if (Profile.of(plan.difference().header(), context).isEq()) {
                applies.add(applyEq(network, plan, context));
            } else {
                applies.add(applySsh(network, plan, context, parameters, reportNode));
            }
        }
        Set<OperationalLimitsGroup> limitsGroups = new HashSet<>();
        applies.forEach(planApply -> limitsGroups.addAll(planApply.limitsGroups()));
        updateOrLeaveUnchanged(network, limitsGroups, () -> applies.forEach(planApply -> planApply.change().run()));
    }

    /**
     * The change of the network for one plan, and the limits groups whose properties the undo keeps.
     */
    private record PlanApply(Set<OperationalLimitsGroup> limitsGroups, Runnable change) {
    }

    /**
     * The differences with the EQ difference first, after the check of at most one difference of each profile.
     */
    private static <T> List<T> eqFirst(List<T> differences, Function<T, CgmesDifferenceModel> difference, CgmesExportContext context) {
        T eq = null;
        T ssh = null;
        for (T d : differences) {
            CgmesMetadataModel header = difference.apply(d).header();
            checkId(header);
            Profile profile = Profile.of(header, context);
            T previous = profile.isEq() ? eq : ssh;
            if (previous != null) {
                throw new PowsyblException("An update takes at most one EQ and one SSH difference model, but the difference models "
                    + difference.apply(previous).header().getId() + " and " + header.getId() + " are both " + profile.name() + " difference models");
            }
            if (profile.isEq()) {
                eq = d;
            } else {
                ssh = d;
            }
        }
        List<T> eqFirst = new ArrayList<>();
        if (eq != null) {
            eqFirst.add(eq);
        }
        if (ssh != null) {
            eqFirst.add(ssh);
        }
        return eqFirst;
    }

    /**
     * For an EQ and an SSH plan, in this order, check that the SSH difference depends on the EQ difference or on the EQ model of the network.
     */
    private static void checkDependsOnEq(Network network, List<CgmesDifferencePlan> eqFirst) {
        if (eqFirst.size() == 2) {
            CgmesMetadataModel eqHeader = eqFirst.get(0).difference().header();
            CgmesMetadataModel sshHeader = eqFirst.get(1).difference().header();
            String eqModelId = network.getExtension(CgmesMetadataModels.class).getModelForSubset(CgmesSubset.EQUIPMENT).orElseThrow().getId();
            Set<String> dependentOn = sshHeader.getDependentOn();
            if (!dependentOn.contains(eqHeader.getId()) && !dependentOn.contains(eqModelId)) {
                throw new PowsyblException("The SSH difference model " + sshHeader.getId() + " depends on " + dependentOn.stream().sorted().toList()
                    + ", but it must depend on the EQ difference model " + eqHeader.getId() + " or on the EQ model " + eqModelId + " of the network");
            }
        }
    }

    /**
     * Write the partial SSH file of the changes, then update the network with it.
     */
    private static PlanApply applySsh(Network network, CgmesDifferencePlan plan, CgmesExportContext context, Properties parameters,
                                      ReportNode reportNode) {
        CgmesDifferenceModel difference = plan.difference();
        String id = difference.header().getId();
        return new PlanApply(Set.of(), () -> {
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
            sshUpdate(network, partialSsh, parameters, reportNode, id);
        });
    }

    /**
     * Check the changes. The change sets them with the IIDM setters, and gives the EQ model of the difference to the network.
     */
    private static PlanApply applyEq(Network network, CgmesDifferencePlan plan, CgmesExportContext context) {
        CgmesMetadataModel header = plan.difference().header();
        EqDifferenceApply eqApply;
        try {
            eqApply = EqDifferenceApply.of(network, context, plan.changes());
        } catch (PowsyblException e) {
            throw new PowsyblException("The difference model " + header.getId() + " can not be imported: " + e.getMessage() + ". " + APPLY_FAILURE_DOC, e);
        }
        CgmesMetadataModel eqModel = CgmesExport.initializeModelForExport(network, CgmesSubset.EQUIPMENT, context, true, false)
            .setId(header.getId())
            .setVersion(header.getVersion())
            .setDescription(header.getDescription())
            .clearSupersedes()
            .addSupersedes(header.getSupersedes());
        return new PlanApply(eqApply.limitsGroups(), () -> {
            try {
                eqApply.apply();
            } catch (PowsyblException e) {
                throw new PowsyblException("The difference model " + header.getId() + " can not be imported: the EQ apply fails: "
                    + Objects.toString(e.getMessage(), e.getClass().getSimpleName()) + ". " + APPLY_FAILURE_DOC, e);
            }
            replaceModel(network, eqModel);
        });
    }

    /**
     * Give the network a new CGMES metadata with the model instead of the model of the same subset.
     * The other models depend on the new model instead of the replaced model.
     */
    private static void replaceModel(Network network, CgmesMetadataModel model) {
        CgmesMetadataModels previous = network.getExtension(CgmesMetadataModels.class);
        String replacedId = previous.getModelForSubset(model.getSubset()).map(CgmesMetadataModel::getId).orElse(null);
        CgmesMetadataModelsAdder modelsAdder = network.newExtension(CgmesMetadataModelsAdder.class);
        List<CgmesMetadataModel> models = new ArrayList<>(previous.getModels().stream().filter(m -> m.getSubset() != model.getSubset()).toList());
        models.add(model);
        for (CgmesMetadataModel m : models) {
            CgmesMetadataModelsAdder.ModelAdder modelAdder = modelsAdder.newModel()
                .setId(m.getId())
                .setSubset(m.getSubset())
                .setDescription(m.getDescription())
                .setVersion(m.getVersion())
                .setModelingAuthoritySet(m.getModelingAuthoritySet());
            m.getProfiles().forEach(modelAdder::addProfile);
            m.getDependentOn().forEach(id -> modelAdder.addDependentOn(id.equals(replacedId) ? model.getId() : id));
            m.getSupersedes().forEach(modelAdder::addSupersedes);
            modelAdder.add();
        }
        network.removeExtension(CgmesMetadataModels.class);
        modelsAdder.add();
    }

    /**
     * Change the network, or throw and set the network back.
     */
    @SuppressWarnings("checkstyle:IllegalCatchWarning") // Every exception of the change sets the network back, and is rethrown
    private static void updateOrLeaveUnchanged(Network network, Set<OperationalLimitsGroup> limitsGroups, Runnable change) {
        SshUpdateUndo undo = SshUpdateUndo.start(network);
        undo.keepProperties(limitsGroups);
        try {
            change.run();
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

    private static void checkProfiles(CgmesMetadataModel header, Profile profile, UnsupportedChangeBehavior behavior) {
        if (header.getProfiles().isEmpty()) {
            unsupported("the header of the difference model has no profile", profile, behavior);
        }
        for (String uri : header.getProfiles()) {
            if (!profile.uris().contains(uri)) {
                String supported = profile.isEq() ? "the EQ profiles " + profile.uris() : "the SSH profile " + profile.uris().get(0);
                unsupported("the difference model has the profile " + uri + ", but the import supports only " + supported
                    + " of the network", profile, behavior);
            }
        }
    }

    /**
     * Check that the difference supersedes the SSH or EQ model of the network and has a new id. It fails also with IGNORE.
     */
    private static void checkSupersedes(Network network, CgmesMetadataModel header, Profile profile) {
        CgmesMetadataModels models = network.getExtension(CgmesMetadataModels.class);
        CgmesMetadataModel model = models != null ? models.getModelForSubset(profile.subset()).orElse(null) : null;
        String name = profile.name();
        if (model == null) {
            throw new PowsyblException("The difference model " + header.getId() + " can not be imported: the network " + network.getId()
                + " has no " + name + " model in its CGMES metadata, so the plan can not check the superseded model");
        }
        String modelId = model.getId();
        if (header.getSupersedes().isEmpty()) {
            throw new PowsyblException("The difference model " + header.getId() + " has no superseded model. It must supersede the " + name + " model "
                + modelId + " of the network");
        } else if (!header.getSupersedes().contains(modelId)) {
            throw new PowsyblException("The difference model " + header.getId() + " supersedes " + header.getSupersedes()
                + ", but the " + name + " model of the network is " + modelId);
        }
        if (header.getId().equals(modelId)) {
            throw new PowsyblException("The difference model has the id " + header.getId()
                + " of the " + name + " model of the network. A difference must have a new id");
        }
    }

    /**
     * The profile of a difference model: SSH, or EQ with the EquipmentOperation profile, in the CIM version of the network.
     * For SSH, the predicates that the SSH update reads. An EQ change takes the difference values of all the predicates.
     */
    private record Profile(CgmesSubset subset, String name, List<String> uris, String supportedContentDoc, Set<String> readPredicates) {

        /**
         * EQ if the header has the EQ profile, else SSH.
         */
        static Profile of(CgmesMetadataModel header, CgmesExportContext context) {
            CgmesNamespace.Cim cim = CgmesNamespace.getCim(context.getCimVersion());
            String eqProfile = cim.getProfileUri(CgmesSubset.EQUIPMENT.getIdentifier());
            Profile profile;
            if (header.getProfiles().contains(eqProfile)) {
                profile = new Profile(CgmesSubset.EQUIPMENT, "EQ", List.of(eqProfile, cim.getProfileUri("EQ_OP")), EQ_SUPPORTED_CONTENT_DOC, null);
            } else {
                profile = ssh(context);
            }
            return profile;
        }

        static Profile ssh(CgmesExportContext context) {
            String sshProfile = CgmesNamespace.getCim(context.getCimVersion()).getProfileUri(CgmesSubset.STEADY_STATE_HYPOTHESIS.getIdentifier());
            return new Profile(CgmesSubset.STEADY_STATE_HYPOTHESIS, "SSH", List.of(sshProfile), SUPPORTED_CONTENT_DOC,
                updatePredicates(context.getCimVersion()));
        }

        boolean isEq() {
            return subset == CgmesSubset.EQUIPMENT;
        }

        /**
         * True if the change takes the difference values of the property: always for EQ, and as {@link #isReadByUpdate} for SSH.
         */
        boolean isRead(CgmesObject current, CgmesProperty property) {
            return isEq() || isReadByUpdate(current, property, readPredicates);
        }
    }

    /**
     * The change of one subject, or null if its content is not supported and the behavior is IGNORE.
     * An optional EQ property can be absent from the network, or from the target.
     * A property that the SSH update does not read keeps the value of the export.
     */
    private static CgmesObjectChange change(String subject, String reason, CgmesObject current, Map<String, CgmesStatement> reverse,
                                            Map<String, CgmesStatement> forward, Profile profile, UnsupportedChangeBehavior behavior) {
        if (reason != null) {
            unsupported(reason, profile, behavior);
            return null;
        }
        List<String> conflicts = new ArrayList<>();
        List<CgmesProperty> targetProperties = new ArrayList<>();
        for (CgmesProperty property : current.properties()) {
            boolean read = profile.isRead(current, property);
            CgmesStatement reverseStatement = read ? reverse.get(property.predicate()) : null;
            CgmesStatement forwardStatement = read ? forward.get(property.predicate()) : null;
            if (reverseStatement != null && !CgmesProperty.sameObject(reverseStatement.object(), property.object())) {
                conflicts.add(property.predicate() + ": reverse " + reverseStatement.object() + ", network " + property.object());
            } else if (reverseStatement == null && forwardStatement != null) {
                conflicts.add(property.predicate() + ": no reverse value, network " + property.object());
            }
            if (forwardStatement != null) {
                targetProperties.add(new CgmesProperty(property.predicate(), forwardStatement.object(), forwardStatement.resource()));
            } else if (reverseStatement == null) {
                targetProperties.add(property);
            }
            // Else the difference removes the value of an optional EQ property: the target has no value
        }
        Set<String> currentPredicates = new HashSet<>();
        current.properties().forEach(property -> currentPredicates.add(property.predicate()));
        for (CgmesStatement reverseStatement : reverse.values()) {
            if (!currentPredicates.contains(reverseStatement.predicate())) {
                conflicts.add(reverseStatement.predicate() + ": reverse " + reverseStatement.object() + ", no network value");
            }
        }
        for (CgmesStatement forwardStatement : forward.values()) {
            if (!currentPredicates.contains(forwardStatement.predicate())) {
                insert(targetProperties, property(forwardStatement), List.copyOf(forward.keySet()));
            }
        }
        if (!conflicts.isEmpty()) {
            conflict("the reverse values of " + current.type() + " " + subject + " are not the values of the network: " + conflicts, behavior);
        }
        return new CgmesObjectChange(current, new CgmesObject(current.subject(), current.type(), targetProperties));
    }

    private static CgmesProperty property(CgmesStatement statement) {
        return new CgmesProperty(statement.predicate(), statement.object(), statement.resource());
    }

    /**
     * Insert a property after the last property that comes before it in the forward statements.
     */
    private static void insert(List<CgmesProperty> properties, CgmesProperty property, List<String> forwardPredicates) {
        List<String> previous = forwardPredicates.subList(0, forwardPredicates.indexOf(property.predicate()));
        int index = 0;
        for (int i = 0; i < properties.size(); i++) {
            if (previous.contains(properties.get(i).predicate())) {
                index = i + 1;
            }
        }
        properties.add(index, property);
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
    private static void unsupported(String reason, Profile profile, UnsupportedChangeBehavior behavior) {
        String message = "The difference model can not be imported: " + reason + ". " + profile.supportedContentDoc();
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
