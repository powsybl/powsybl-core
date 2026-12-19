/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.conversion;

import com.powsybl.cgmes.conversion.export.CgmesExportContext;
import com.powsybl.cgmes.conversion.export.CgmesExportUtil;
import com.powsybl.cgmes.conversion.export.CgmesRecords;
import com.powsybl.cgmes.conversion.export.EquipmentExport;
import com.powsybl.cgmes.conversion.export.SshExportedIdentifiables.UnsupportedChangeBehavior;
import com.powsybl.cgmes.conversion.export.SteadyStateHypothesisExport;
import com.powsybl.cgmes.conversion.export.SteadyStateHypothesisWriter;
import com.powsybl.cgmes.extensions.CgmesMetadataModels;
import com.powsybl.cgmes.extensions.CgmesTapChanger;
import com.powsybl.cgmes.extensions.CgmesTapChangers;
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
import com.powsybl.iidm.network.Identifiable;
import com.powsybl.iidm.network.Network;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;

/**
 * Import an SSH or an EQ difference model into a network.
 * {@link #plan} checks the difference and makes the changes to apply. It writes nothing to the network.
 * {@link #apply} writes the changes of a plan to the network. It supports only an SSH difference model.
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
public final class CgmesDifferenceImport {

    private static final Logger LOGGER = LoggerFactory.getLogger(CgmesDifferenceImport.class);

    private static final String SUPPORTED_CONTENT_DOC = "The import supports only the content of the SSH difference export. "
        + "See the section \"SSH difference export\" of the CGMES export documentation (docs/grid_exchange_formats/cgmes/export.md).";

    private static final String EQ_SUPPORTED_CONTENT_DOC = "The import supports only the content of the EQ difference export. "
        + EquipmentExport.EQ_DIFFERENCE_DOC;

    private static final Set<String> LIMIT_VALUE_CLASSES = Set.of(CgmesNames.CURRENT_LIMIT, CgmesNames.ACTIVE_POWER_LIMIT, CgmesNames.APPARENT_POWER_LIMIT);

    /**
     * The EQ properties that the export writes only for some values: gch if it is not zero, and a voltage limit if it is defined.
     */
    private static final Set<String> EQ_OPTIONAL_PREDICATES = Set.of(CgmesNames.AC_LINE_SEGMENT_GCH,
        CgmesNames.VOLTAGE_LEVEL_LOW_VOLTAGE_LIMIT, CgmesNames.VOLTAGE_LEVEL_HIGH_VOLTAGE_LIMIT);

    /**
     * The EQ properties of a limit value that an EQ difference does not change.
     */
    private static final Set<String> LIMIT_VALUE_FIXED_PREDICATES = Set.of(CgmesNames.IDENTIFIED_OBJECT_NAME,
        CgmesNames.OPERATIONAL_LIMIT_OPERATIONAL_LIMIT_SET, CgmesNames.OPERATIONAL_LIMIT_OPERATIONAL_LIMIT_TYPE);

    private static final String APPLY_FAILURE_DOC = "See the section \"Apply of a plan\" of the CGMES import documentation "
        + "(docs/grid_exchange_formats/cgmes/import.md).";

    /**
     * The CGMES import finds the SSH subset by the "_SSH" in the name.
     */
    private static final String PARTIAL_SSH_FILE_NAME = "difference_SSH.xml";

    private CgmesDifferenceImport() {
    }

    /**
     * Check an SSH or an EQ difference model against a network, and make the change of each subject. The network does not change.
     * The import supports only the content of the SSH difference export: the SSH profile,
     * and the objects and properties of the partial SSH export of the network.
     * A difference model with the EQ profile is an EQ difference model. The import supports only the content of the EQ difference export:
     * the EQ and EquipmentOperation profiles, the objects and properties of {@link EquipmentExport#exportObjects},
     * and the additions and removals of limit values and limit types of a new duration of a temporary limit.
     *
     * @param network the network that receives the difference
     * @param difference the difference model
     * @param behavior what to do with a conflict or with content that the import does not support:
     *                 {@link UnsupportedChangeBehavior#FAIL} throws at the first one.
     *                 {@link UnsupportedChangeBehavior#IGNORE} logs a warning, keeps the forward values of a conflict,
     *                 and leaves out the subject of unsupported content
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

        Map<String, SubjectStatements> statementsBySubject = statementsBySubject(difference);
        CurrentObjects currentObjects = CurrentObjects.of(network, context, statementsBySubject.keySet(), profile);
        AdditionsAndRemovals additionsAndRemovals = profile.isEq()
            ? AdditionsAndRemovals.of(statementsBySubject.values(), currentObjects, context, profile, behavior)
            : null;
        List<CgmesObjectChange> changes = new ArrayList<>();
        for (SubjectStatements statements : statementsBySubject.values()) {
            CgmesObjectChange change;
            if (additionsAndRemovals != null && statements.isAdditionOrRemoval()) {
                change = additionsAndRemovals.change(statements, behavior);
            } else {
                change = change(statements, currentObjects, profile, behavior);
            }
            if (change != null && (change.isAdditionOrRemoval() || !change.reverse().sameAs(change.forward()))) {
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
     * @throws PowsyblException if the header of the difference has no id, if the difference is an EQ difference model,
     *                          if the difference does not supersede the SSH model of the network, or if the update fails.
     *                          Then the network does not change, except if the undo of the update fails:
     *                          then the exception of the undo is a suppressed exception
     */
    public static void apply(Network network, CgmesDifferencePlan plan, ReportNode reportNode) {
        Objects.requireNonNull(network);
        Objects.requireNonNull(plan);
        Objects.requireNonNull(reportNode);
        CgmesDifferenceModel difference = plan.difference();
        checkId(difference.header());
        CgmesExportContext context = new CgmesExportContext(network);
        Profile profile = Profile.of(difference.header(), context);
        if (profile.isEq()) {
            throw new PowsyblException("The difference model " + difference.header().getId()
                + " can not be imported: the apply supports only an SSH difference model, not an EQ difference model");
        }
        checkSupersedes(network, difference.header(), profile);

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

        updateOrLeaveUnchanged(network, plan, partialSsh, reportNode);
    }

    /**
     * Update the network, or throw and set the network back. The update fails if it throws,
     * or if it ignores a target value with no exception, for example a tap step out of range.
     */
    @SuppressWarnings("checkstyle:IllegalCatchWarning") // Every exception of the update sets the network back, and is rethrown
    private static void updateOrLeaveUnchanged(Network network, CgmesDifferencePlan plan, MemDataSource partialSsh, ReportNode reportNode) {
        String id = plan.difference().header().getId();
        SshUpdateUndo undo = SshUpdateUndo.start(network);
        try {
            sshUpdate(network, partialSsh, reportNode, id);
            List<String> mismatches = mismatches(network, plan);
            if (!mismatches.isEmpty()) {
                throw new PowsyblException("The difference model " + id + " can not be imported: the SSH update does not give the target values "
                    + mismatches + ". " + APPLY_FAILURE_DOC);
            }
        } catch (Exception e) {
            undo.stop();
            undoAfter(undo, e);
            throw e;
        } finally {
            undo.stop();
        }
    }

    @SuppressWarnings("checkstyle:IllegalCatchWarning") // The failure of the update stays the main exception
    private static void undoAfter(SshUpdateUndo undo, Exception failure) {
        try {
            undo.undo();
        } catch (Exception e) {
            failure.addSuppressed(e);
        }
    }

    private static void sshUpdate(Network network, MemDataSource partialSsh, ReportNode reportNode, String id) {
        Properties parameters = new Properties();
        parameters.put(CgmesImport.USE_PREVIOUS_VALUES_DURING_UPDATE, "true");
        try {
            new CgmesImport().update(network, partialSsh, parameters, reportNode);
        } catch (PowsyblException e) {
            throw new PowsyblException("The difference model " + id + " can not be imported: the SSH update fails: "
                + Objects.toString(e.getMessage(), e.getClass().getSimpleName()) + ". " + APPLY_FAILURE_DOC, e);
        }
    }

    /**
     * The target values that the SSH export of the network does not give. The comparison is that of {@link #plan}.
     */
    private static List<String> mismatches(Network network, CgmesDifferencePlan plan) {
        Set<String> subjects = new LinkedHashSet<>();
        plan.changes().forEach(change -> subjects.add(change.forward().subject()));
        CgmesExportContext context = new CgmesExportContext(network);
        CurrentObjects currentObjects = CurrentObjects.of(network, context, subjects, Profile.ssh(context));
        List<String> mismatches = new ArrayList<>();
        for (CgmesObjectChange change : plan.changes()) {
            CgmesObject target = change.forward();
            Map<String, String> values = new HashMap<>();
            Optional.ofNullable(currentObjects.get(target.subject()))
                .ifPresent(current -> current.properties().forEach(p -> values.put(p.predicate(), p.object())));
            for (CgmesProperty property : target.properties()) {
                if (!CgmesProperty.sameObject(property.object(), values.get(property.predicate()))) {
                    mismatches.add(target.type() + " " + target.subject() + " " + property.predicate() + ": target " + property.object()
                        + ", network " + values.get(property.predicate()));
                }
            }
        }
        return mismatches;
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
     */
    private record Profile(CgmesSubset subset, String name, List<String> uris, String supportedContentDoc) {

        /**
         * EQ if the header has the EQ profile, else SSH.
         */
        static Profile of(CgmesMetadataModel header, CgmesExportContext context) {
            CgmesNamespace.Cim cim = CgmesNamespace.getCim(context.getCimVersion());
            String eqProfile = cim.getProfileUri(CgmesSubset.EQUIPMENT.getIdentifier());
            Profile profile;
            if (header.getProfiles().contains(eqProfile)) {
                profile = new Profile(CgmesSubset.EQUIPMENT, "EQ", List.of(eqProfile, cim.getProfileUri("EQ_OP")), EQ_SUPPORTED_CONTENT_DOC);
            } else {
                profile = ssh(context);
            }
            return profile;
        }

        static Profile ssh(CgmesExportContext context) {
            String sshProfile = CgmesNamespace.getCim(context.getCimVersion()).getProfileUri(CgmesSubset.STEADY_STATE_HYPOTHESIS.getIdentifier());
            return new Profile(CgmesSubset.STEADY_STATE_HYPOTHESIS, "SSH", List.of(sshProfile), SUPPORTED_CONTENT_DOC);
        }

        boolean isEq() {
            return subset == CgmesSubset.EQUIPMENT;
        }
    }

    /**
     * The statements of one subject: its class on each side, and its other statements.
     */
    private static final class SubjectStatements {
        private final String subject;
        private final List<String> reverseTypes = new ArrayList<>();
        private final List<String> forwardTypes = new ArrayList<>();
        private final List<CgmesStatement> reverse = new ArrayList<>();
        private final List<CgmesStatement> forward = new ArrayList<>();

        private SubjectStatements(String subject) {
            this.subject = subject;
        }

        /**
         * True if the class of the object is on one side only: the difference adds or removes the object.
         */
        boolean isAdditionOrRemoval() {
            return reverseTypes.isEmpty() != forwardTypes.isEmpty();
        }
    }

    /**
     * Group the statements by subject, in the order of the forward, then of the reverse.
     */
    private static Map<String, SubjectStatements> statementsBySubject(CgmesDifferenceModel difference) {
        Map<String, SubjectStatements> statementsBySubject = new LinkedHashMap<>();
        for (CgmesStatement statement : difference.forward()) {
            SubjectStatements statements = statementsBySubject.computeIfAbsent(statement.subject(), SubjectStatements::new);
            if (CgmesStatement.TYPE.equals(statement.predicate())) {
                statements.forwardTypes.add(statement.object());
            } else {
                statements.forward.add(statement);
            }
        }
        for (CgmesStatement statement : difference.reverse()) {
            SubjectStatements statements = statementsBySubject.computeIfAbsent(statement.subject(), SubjectStatements::new);
            if (CgmesStatement.TYPE.equals(statement.predicate())) {
                statements.reverseTypes.add(statement.object());
            } else {
                statements.reverse.add(statement);
            }
        }
        return statementsBySubject;
    }

    /**
     * The change of one subject, or null if its content is not supported and the behavior is IGNORE.
     */
    private static CgmesObjectChange change(SubjectStatements statements, CurrentObjects currentObjects, Profile profile, UnsupportedChangeBehavior behavior) {
        String reason = unsupportedReason(statements, currentObjects, profile);
        if (reason != null) {
            unsupported(reason, profile, behavior);
            return null;
        }
        CgmesObject current = currentObjects.get(statements.subject);
        Map<String, CgmesStatement> reverse = byPredicate(statements.reverse);
        Map<String, CgmesStatement> forward = byPredicate(statements.forward);
        List<String> conflicts = new ArrayList<>();
        List<CgmesProperty> targetProperties = new ArrayList<>();
        for (CgmesProperty property : current.properties()) {
            CgmesStatement reverseStatement = reverse.get(property.predicate());
            CgmesStatement forwardStatement = forward.get(property.predicate());
            if (reverseStatement != null && !CgmesProperty.sameObject(reverseStatement.object(), property.object())) {
                conflicts.add(property.predicate() + ": reverse " + reverseStatement.object() + ", network " + property.object());
            } else if (reverseStatement == null && forwardStatement != null) {
                conflicts.add(property.predicate() + ": no reverse value, network " + property.object());
            }
            if (forwardStatement != null) {
                targetProperties.add(new CgmesProperty(property.predicate(), forwardStatement.object(), forwardStatement.resource(), property.namespace()));
            } else if (reverseStatement == null) {
                targetProperties.add(property);
            }
            // Else the difference removes the value of an optional EQ property: the target has no value
        }
        Set<String> currentPredicates = new HashSet<>();
        current.properties().forEach(property -> currentPredicates.add(property.predicate()));
        for (CgmesStatement reverseStatement : statements.reverse) {
            if (!currentPredicates.contains(reverseStatement.predicate())) {
                conflicts.add(reverseStatement.predicate() + ": reverse " + reverseStatement.object() + ", no network value");
            }
        }
        for (CgmesStatement forwardStatement : statements.forward) {
            if (!currentPredicates.contains(forwardStatement.predicate())) {
                insert(targetProperties, property(forwardStatement), statements.forward);
            }
        }
        if (!conflicts.isEmpty()) {
            conflict("the reverse values of " + current.type() + " " + statements.subject + " are not the values of the network: " + conflicts, behavior);
        }
        return new CgmesObjectChange(current, new CgmesObject(current.subject(), current.type(), targetProperties));
    }

    private static CgmesProperty property(CgmesStatement statement) {
        return new CgmesProperty(statement.predicate(), statement.object(), statement.resource(), statement.namespace());
    }

    /**
     * Insert a property after the last property that comes before it in the forward statements.
     */
    private static void insert(List<CgmesProperty> properties, CgmesProperty property, List<CgmesStatement> forward) {
        List<String> forwardPredicates = forward.stream().map(CgmesStatement::predicate).toList();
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
     * Why the import does not support the statements of a subject, or null.
     */
    private static String unsupportedReason(SubjectStatements statements, CurrentObjects currentObjects, Profile profile) {
        String subject = statements.subject;
        if (statements.reverseTypes.isEmpty() && !statements.forwardTypes.isEmpty()) {
            return "the difference adds the object " + subject + " of class " + statements.forwardTypes.get(0);
        }
        if (!statements.reverseTypes.isEmpty() && statements.forwardTypes.isEmpty()) {
            return "the difference removes the object " + subject + " of class " + statements.reverseTypes.get(0);
        }
        CgmesObject current = currentObjects.get(subject);
        if (current == null) {
            return currentObjects.knows(subject)
                ? "the " + profile.name() + " export of the network writes no object " + subject
                : "the network has no object " + subject;
        }
        List<String> forms = currentObjects.subjectsOf(current);
        if (forms.size() > 1) {
            return "the difference gives the object " + current.subject() + " with more than one subject: " + forms;
        }
        Set<String> types = new LinkedHashSet<>(statements.reverseTypes);
        types.addAll(statements.forwardTypes);
        if (!types.isEmpty() && !types.equals(Set.of(current.type()))) {
            return "the difference gives the class " + types + " to the object " + subject + ", but its class in the network is " + current.type();
        }
        Map<String, CgmesProperty> currentProperties = new HashMap<>();
        current.properties().forEach(property -> currentProperties.put(property.predicate(), property));
        String reason = unsupportedStatementsReason(statements.reverse, current.type(), currentProperties, profile);
        if (reason == null) {
            reason = unsupportedStatementsReason(statements.forward, current.type(), currentProperties, profile);
        }
        if (reason != null) {
            return reason;
        }
        Set<String> forwardPredicates = byPredicate(statements.forward).keySet();
        for (CgmesStatement statement : statements.reverse) {
            if (!forwardPredicates.contains(statement.predicate()) && !isOptional(statement.predicate(), profile)) {
                return "the difference removes the value of " + current.type() + " " + subject + " " + statement.predicate() + " and gives no new value";
            }
        }
        List<CgmesStatement> allStatements = new ArrayList<>(statements.reverse);
        allStatements.addAll(statements.forward);
        for (CgmesStatement statement : allStatements) {
            String formReason = formReason(statement, currentProperties.get(statement.predicate()), current.type());
            if (formReason != null) {
                return formReason;
            }
        }
        return profile.isEq() ? fixedValueChangeReason(statements.forward, current, currentProperties) : null;
    }

    /**
     * Why the statement is not a resource or a literal in the namespace of the export, or null.
     */
    private static String formReason(CgmesStatement statement, CgmesProperty currentProperty, String type) {
        // An optional EQ property that the network does not have is a literal in the CIM namespace
        boolean resource = currentProperty != null && currentProperty.resource();
        String namespace = currentProperty != null ? currentProperty.namespace() : null;
        String reason = null;
        if (statement.resource() != resource) {
            reason = "the value " + statement.object() + " of " + type + " " + statement.subject() + " " + statement.predicate()
                + (statement.resource() ? " is a resource, but the export writes a literal" : " is a literal, but the export writes a resource");
        } else if (!Objects.equals(statement.namespace(), namespace)) {
            reason = "the property " + statement.predicate() + " of " + type + " " + statement.subject() + " is in the namespace "
                + namespaceName(statement.namespace()) + ", but the export writes it in the namespace " + namespaceName(namespace);
        }
        return reason;
    }

    private static String namespaceName(String namespace) {
        return namespace != null ? namespace : "of CIM";
    }

    /**
     * True if the export writes the property only for some values.
     */
    private static boolean isOptional(String predicate, Profile profile) {
        return profile.isEq() && EQ_OPTIONAL_PREDICATES.contains(predicate);
    }

    /**
     * Why the forward changes the name, the set or the type of a limit value, or a limit type, or null.
     */
    private static String fixedValueChangeReason(List<CgmesStatement> forward, CgmesObject current, Map<String, CgmesProperty> currentProperties) {
        String reason = null;
        boolean limitType = CgmesNames.OPERATIONAL_LIMIT_TYPE.equals(current.type());
        boolean limitValue = LIMIT_VALUE_CLASSES.contains(current.type());
        for (CgmesStatement statement : forward) {
            boolean fixed = limitType || limitValue && LIMIT_VALUE_FIXED_PREDICATES.contains(statement.predicate());
            if (reason == null && fixed && !CgmesProperty.sameObject(statement.object(), currentProperties.get(statement.predicate()).object())) {
                reason = "the difference changes " + current.type() + " " + current.subject() + " " + statement.predicate()
                    + ", but an EQ difference changes only the values of the limits, the impedances and the voltage limits";
            }
        }
        return reason;
    }

    /**
     * Why the statements of one side of a subject are not supported, or null.
     */
    private static String unsupportedStatementsReason(List<CgmesStatement> statements, String type, Map<String, CgmesProperty> currentProperties,
                                                      Profile profile) {
        Set<String> predicates = new LinkedHashSet<>();
        for (CgmesStatement statement : statements) {
            boolean optional = isOptional(statement.predicate(), profile) && statement.predicate().startsWith(type + ".");
            if (!currentProperties.containsKey(statement.predicate()) && !optional) {
                return "the " + profile.name() + " export writes no property " + statement.predicate() + " for " + type + " " + statement.subject();
            }
            if (!predicates.add(statement.predicate())) {
                return "the difference gives more than one value to " + type + " " + statement.subject() + " " + statement.predicate();
            }
        }
        return null;
    }

    private static Map<String, CgmesStatement> byPredicate(List<CgmesStatement> statements) {
        Map<String, CgmesStatement> byPredicate = new LinkedHashMap<>();
        statements.forEach(statement -> byPredicate.put(statement.predicate(), statement));
        return byPredicate;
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

    /**
     * The additions and the removals of an EQ difference (a new duration of a temporary limit), kept or left out all together.
     */
    private static final class AdditionsAndRemovals {

        private final CurrentObjects currentObjects;
        private final CgmesExportContext context;
        private final Profile profile;
        private boolean supported = true;

        /**
         * The references to the limit types that the limit values of the network use after the changes.
         */
        private final Set<String> usedLimitTypes = new HashSet<>();

        private AdditionsAndRemovals(CurrentObjects currentObjects, CgmesExportContext context, Profile profile) {
            this.currentObjects = currentObjects;
            this.context = context;
            this.profile = profile;
        }

        /**
         * Check the additions and the removals together: if they are not supported, fail, or log a warning and leave them all out.
         */
        static AdditionsAndRemovals of(Collection<SubjectStatements> statementsBySubject, CurrentObjects currentObjects, CgmesExportContext context,
                                       Profile profile, UnsupportedChangeBehavior behavior) {
            AdditionsAndRemovals additionsAndRemovals = new AdditionsAndRemovals(currentObjects, context, profile);
            List<SubjectStatements> subjects = statementsBySubject.stream().filter(SubjectStatements::isAdditionOrRemoval).toList();
            String reason = subjects.isEmpty() ? null : additionsAndRemovals.unsupportedReason(subjects);
            if (reason != null) {
                unsupported(reason, profile, behavior);
                additionsAndRemovals.supported = false;
            }
            return additionsAndRemovals;
        }

        /**
         * The addition or removal of one subject, or null if it is left out or the network keeps or has the limit type.
         */
        CgmesObjectChange change(SubjectStatements statements, UnsupportedChangeBehavior behavior) {
            CgmesObjectChange change = null;
            CgmesObject current = currentObjects.get(statements.subject);
            if (supported && statements.reverseTypes.isEmpty() && current == null) {
                change = CgmesObjectChange.addition(added(statements));
            } else if (supported && !statements.reverseTypes.isEmpty()) {
                CgmesObject removed = EquipmentExport.withMasterResourceId(current, context);
                checkReverseValues(statements, removed, behavior);
                boolean usedLimitType = CgmesNames.OPERATIONAL_LIMIT_TYPE.equals(current.type()) && usedLimitTypes.contains(reference(current.subject()));
                if (!usedLimitType) {
                    change = CgmesObjectChange.removal(removed);
                }
            }
            return change;
        }

        /**
         * The policy for a conflict if the reverse values of a removed object are not the values of the network.
         */
        private static void checkReverseValues(SubjectStatements statements, CgmesObject removed, UnsupportedChangeBehavior behavior) {
            List<String> conflicts = new ArrayList<>();
            for (CgmesStatement statement : statements.reverse) {
                String value = value(removed, statement.predicate());
                if (!CgmesProperty.sameObject(statement.object(), value)) {
                    conflicts.add(statement.predicate() + ": reverse " + statement.object() + ", network " + value);
                }
            }
            if (!conflicts.isEmpty()) {
                conflict("the reverse values of " + removed.type() + " " + removed.subject() + " are not the values of the network: " + conflicts, behavior);
            }
        }

        /**
         * Why the additions and removals are not supported, or null. References are compared in the form {@code #_id}.
         */
        private String unsupportedReason(List<SubjectStatements> subjects) {
            String reason = null;
            Map<String, Integer> addedMinusRemoved = new TreeMap<>();
            Map<String, String> addedLimitValueTypes = new LinkedHashMap<>();
            Set<String> addedLimitTypes = new LinkedHashSet<>();
            Set<String> removedSubjects = new HashSet<>();
            for (SubjectStatements statements : subjects) {
                if (reason == null && statements.reverseTypes.isEmpty()) {
                    reason = additionReason(statements, addedMinusRemoved, addedLimitValueTypes, addedLimitTypes);
                } else if (reason == null) {
                    reason = removalReason(statements, addedMinusRemoved, removedSubjects);
                }
            }
            addedMinusRemoved.values().removeIf(count -> count == 0);
            if (reason == null && !addedMinusRemoved.isEmpty()) {
                reason = "the difference does not replace each removed limit value by an added limit value of the same class and limit set: "
                    + "added minus removed limit values " + addedMinusRemoved;
            }
            // The current objects contain all the limit values of a removed limit type
            for (CgmesObject cgmesObject : currentObjects.objects()) {
                if (LIMIT_VALUE_CLASSES.contains(cgmesObject.type()) && !removedSubjects.contains(cgmesObject.subject())) {
                    usedLimitTypes.add(value(cgmesObject, CgmesNames.OPERATIONAL_LIMIT_OPERATIONAL_LIMIT_TYPE));
                }
            }
            usedLimitTypes.addAll(addedLimitValueTypes.values());
            for (Map.Entry<String, String> addedLimitValueType : addedLimitValueTypes.entrySet()) {
                String limitType = addedLimitValueType.getValue();
                boolean currentLimitType = limitType.startsWith("#") && currentObjects.hasEqObject(limitType.substring(1));
                if (reason == null && !currentLimitType && !addedLimitTypes.contains(limitType)) {
                    reason = "the difference adds the limit value " + addedLimitValueType.getKey() + " with the limit type " + limitType
                        + ", but the network does not have this limit type and the difference does not add it";
                }
            }
            for (String limitType : addedLimitTypes) {
                if (reason == null && !addedLimitValueTypes.containsValue(limitType)) {
                    reason = "the difference adds the OperationalLimitType " + limitType + ", but no added limit value uses it";
                }
            }
            return reason;
        }

        private String additionReason(SubjectStatements statements, Map<String, Integer> addedMinusRemoved, Map<String, String> addedLimitValueTypes,
                                      Set<String> addedLimitTypes) {
            String subject = statements.subject;
            String type = statements.forwardTypes.get(0);
            CgmesObject current = currentObjects.get(subject);
            CgmesObject added = added(statements);
            String reason;
            if (!isLimitValueOrType(type)) {
                reason = "the difference adds the object " + subject + " of class " + type;
            } else if (new HashSet<>(statements.forwardTypes).size() > 1) {
                reason = "the difference gives more than one class to the object " + subject + ": " + statements.forwardTypes;
            } else if (!statements.reverse.isEmpty()) {
                reason = "the difference adds the object " + subject + " and gives it values before the change";
            } else if (current != null && !(CgmesNames.OPERATIONAL_LIMIT_TYPE.equals(type)
                && new CgmesObject(current.subject(), type, added.properties()).sameAs(EquipmentExport.withMasterResourceId(current, context)))) {
                reason = "the difference adds the object " + subject + ", but the network has the " + current.type() + " " + current.subject()
                    + " with other values";
            } else {
                reason = propertiesReason(added, template(type, subject));
            }
            if (reason == null && LIMIT_VALUE_CLASSES.contains(type)) {
                addedMinusRemoved.merge(type + " of " + value(added, CgmesNames.OPERATIONAL_LIMIT_OPERATIONAL_LIMIT_SET), 1, Integer::sum);
                addedLimitValueTypes.put(subject, value(added, CgmesNames.OPERATIONAL_LIMIT_OPERATIONAL_LIMIT_TYPE));
            } else if (reason == null && current == null) {
                addedLimitTypes.add("#" + subject);
            }
            return reason;
        }

        private String removalReason(SubjectStatements statements, Map<String, Integer> addedMinusRemoved, Set<String> removedSubjects) {
            String subject = statements.subject;
            String type = statements.reverseTypes.get(0);
            CgmesObject current = currentObjects.get(subject);
            String reason;
            if (!isLimitValueOrType(type)) {
                reason = "the difference removes the object " + subject + " of class " + type;
            } else if (new HashSet<>(statements.reverseTypes).size() > 1) {
                reason = "the difference gives more than one class to the object " + subject + ": " + statements.reverseTypes;
            } else if (!statements.forward.isEmpty()) {
                reason = "the difference removes the object " + subject + " and gives it values after the change";
            } else if (current == null) {
                reason = "the network has no object " + subject;
            } else if (!type.equals(current.type())) {
                reason = "the difference gives the class " + type + " to the object " + subject + ", but its class in the network is " + current.type();
            } else {
                CgmesObject removed = EquipmentExport.withMasterResourceId(current, context);
                Map<String, CgmesProperty> removedProperties = new HashMap<>();
                removed.properties().forEach(property -> removedProperties.put(property.predicate(), property));
                reason = unsupportedStatementsReason(statements.reverse, type, removedProperties, profile);
                for (CgmesStatement statement : statements.reverse) {
                    if (reason == null) {
                        reason = formReason(statement, removedProperties.get(statement.predicate()), type);
                    }
                }
            }
            if (reason == null) {
                removedSubjects.add(current.subject());
            }
            if (reason == null && LIMIT_VALUE_CLASSES.contains(type)) {
                addedMinusRemoved.merge(type + " of " + value(current, CgmesNames.OPERATIONAL_LIMIT_OPERATIONAL_LIMIT_SET), -1, Integer::sum);
            }
            return reason;
        }

        /**
         * Why the properties of an added object are not the properties of the template, or null.
         */
        private static String propertiesReason(CgmesObject added, CgmesObject template) {
            List<PropertyKind> kinds = added.properties().stream().map(PropertyKind::of).toList();
            Set<PropertyKind> expected = new HashSet<>(template.properties().stream().map(PropertyKind::of).toList());
            String reason = null;
            if (kinds.size() != expected.size() || !expected.equals(new HashSet<>(kinds))) {
                reason = "the difference adds the " + added.type() + " " + added.subject() + " with the properties " + kinds
                    + ", but the EQ export writes " + template.properties().stream().map(PropertyKind::of).toList();
            }
            return reason;
        }

        /**
         * An object with the properties that the EQ export writes for an added object of the class. The values do not count.
         */
        private CgmesObject template(String type, String subject) {
            CgmesObject template;
            if (CgmesNames.OPERATIONAL_LIMIT_TYPE.equals(type)) {
                template = new CgmesRecords.OperationalLimitTypeEq(subject, "", 1, false, "tatl").normalize(context);
            } else {
                template = new CgmesRecords.OperationalLimitEq(type, subject, "", 0, subject, subject).normalize(context);
            }
            return EquipmentExport.withMasterResourceId(template, context);
        }

        private String reference(String subject) {
            return CgmesExportUtil.toRdfAbout(subject, context);
        }

        private static boolean isLimitValueOrType(String type) {
            return LIMIT_VALUE_CLASSES.contains(type) || CgmesNames.OPERATIONAL_LIMIT_TYPE.equals(type);
        }

        private static CgmesObject added(SubjectStatements statements) {
            return new CgmesObject(statements.subject, statements.forwardTypes.get(0),
                statements.forward.stream().map(CgmesDifferenceImport::property).toList());
        }

        private static String value(CgmesObject cgmesObject, String predicate) {
            return cgmesObject.properties().stream()
                .filter(property -> property.predicate().equals(predicate))
                .map(CgmesProperty::object)
                .findFirst()
                .orElse(null);
        }
    }

    /**
     * The namespace, the predicate and the resource flag of a property.
     */
    private record PropertyKind(String namespace, String predicate, boolean resource) {

        static PropertyKind of(CgmesProperty property) {
            return new PropertyKind(property.namespace(), property.predicate(), property.resource());
        }

        @Override
        public String toString() {
            return namespace != null ? namespace + predicate : predicate;
        }
    }

    /**
     * The current objects of the subjects of a difference, from the partial SSH export or the EQ export of the network.
     */
    private static final class CurrentObjects {

        private final Map<String, CgmesObject> objectsBySubject = new HashMap<>();
        private final Set<String> knownSubjects = new LinkedHashSet<>();
        private final Map<String, List<String>> differenceSubjects = new HashMap<>();
        private Map<String, Set<Identifiable<?>>> identifiablesByEqObjectId;
        private Network network;
        private CgmesExportContext context;

        /**
         * Find the identifiable of each subject, then export the SSH or EQ objects of these identifiables once.
         * An EQ subject that is not an identifiable (a transformer end, a limit value or type) is found with {@link EquipmentExport#identifiablesByEqObjectId}.
         */
        static CurrentObjects of(Network network, CgmesExportContext context, Set<String> subjects, Profile profile) {
            CurrentObjects currentObjects = new CurrentObjects();
            currentObjects.network = network;
            currentObjects.context = context;
            Set<Identifiable<?>> identifiables = new LinkedHashSet<>();
            Map<String, Identifiable<?>> identifiablesByCgmesId = null;
            for (String subject : subjects) {
                List<String> ids = ids(subject);
                Identifiable<?> identifiable = ids.stream().map(network::getIdentifiable).filter(Objects::nonNull).findFirst().orElse(null);
                if (identifiable == null && profile.isEq()) {
                    identifiables.addAll(currentObjects.eqIdentifiables(subject));
                } else if (identifiable == null) {
                    if (identifiablesByCgmesId == null) {
                        identifiablesByCgmesId = identifiablesByCgmesId(network);
                    }
                    identifiable = ids.stream().map(identifiablesByCgmesId::get).filter(Objects::nonNull).findFirst().orElse(null);
                }
                if (identifiable != null) {
                    identifiables.add(identifiable);
                    currentObjects.knownSubjects.add(subject);
                }
            }
            if (profile.isEq()) {
                exportEqObjects(network, context, identifiables, currentObjects.objectsBySubject);
            } else {
                context.setSshExportedIdentifiables(identifiables);
                SteadyStateHypothesisExport.export(network, cgmesObject -> currentObjects.objectsBySubject.put(cgmesObject.subject(), cgmesObject), context);
            }
            for (String subject : subjects) {
                CgmesObject cgmesObject = currentObjects.get(subject);
                if (cgmesObject != null) {
                    currentObjects.differenceSubjects.computeIfAbsent(cgmesObject.subject(), k -> new ArrayList<>()).add(subject);
                }
            }
            return currentObjects;
        }

        /**
         * The identifiables that give the EQ object of a subject, from the index of the EQ object ids, made once.
         */
        private Set<Identifiable<?>> eqIdentifiables(String subject) {
            if (identifiablesByEqObjectId == null) {
                identifiablesByEqObjectId = EquipmentExport.identifiablesByEqObjectId(network, context);
            }
            return ids(subject).stream()
                .map(identifiablesByEqObjectId::get)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(Set.of());
        }

        /**
         * True if the network has the EQ object of the subject, also if it is not a subject of the difference.
         */
        boolean hasEqObject(String subject) {
            return get(subject) != null || !eqIdentifiables(subject).isEmpty();
        }

        private static void exportEqObjects(Network network, CgmesExportContext context, Set<Identifiable<?>> identifiables,
                                            Map<String, CgmesObject> objectsBySubject) {
            try {
                EquipmentExport.exportObjects(network, identifiables, cgmesObject -> objectsBySubject.put(cgmesObject.subject(), cgmesObject), context);
            } catch (XMLStreamException e) {
                throw new UncheckedXmlStreamException(e);
            }
        }

        /**
         * The possible ids of a subject: the subject with and without its first "_", then the same ids decoded as a URL.
         */
        private static List<String> ids(String subject) {
            Set<String> ids = new LinkedHashSet<>();
            for (String id : List.of(subject, decode(subject))) {
                ids.add(id);
                ids.add(id.startsWith("_") ? id.substring(1) : "_" + id);
            }
            return List.copyOf(ids);
        }

        /**
         * The subject decoded as a URL, or the subject if it is not a valid URL encoding.
         */
        private static String decode(String subject) {
            try {
                return URLDecoder.decode(subject, StandardCharsets.UTF_8);
            } catch (IllegalArgumentException e) {
                return subject;
            }
        }

        /**
         * The identifiables by the CGMES ids of their regulating control, their generating unit and their tap changers.
         */
        private static Map<String, Identifiable<?>> identifiablesByCgmesId(Network network) {
            Map<String, Identifiable<?>> identifiablesByCgmesId = new HashMap<>();
            for (Identifiable<?> identifiable : network.getIdentifiables()) {
                for (String property : List.of(Conversion.PROPERTY_REGULATING_CONTROL, Conversion.PROPERTY_GENERATING_UNIT)) {
                    if (identifiable.hasProperty(property)) {
                        identifiablesByCgmesId.putIfAbsent(identifiable.getProperty(property), identifiable);
                    }
                }
                if (identifiable.getExtensionByName(CgmesTapChangers.NAME) instanceof CgmesTapChangers<?> tapChangers) {
                    for (CgmesTapChanger tapChanger : tapChangers.getTapChangers()) {
                        identifiablesByCgmesId.putIfAbsent(tapChanger.getId(), identifiable);
                        if (tapChanger.getControlId() != null) {
                            identifiablesByCgmesId.putIfAbsent(tapChanger.getControlId(), identifiable);
                        }
                    }
                }
            }
            return identifiablesByCgmesId;
        }

        /**
         * The current object of the subject, or null if the export writes no object with one of the ids of the subject.
         */
        CgmesObject get(String subject) {
            for (String id : ids(subject)) {
                CgmesObject cgmesObject = objectsBySubject.get(id);
                if (cgmesObject != null) {
                    return cgmesObject;
                }
            }
            return null;
        }

        /**
         * The subjects of the difference that give the current object, in the order of the difference.
         */
        List<String> subjectsOf(CgmesObject current) {
            return differenceSubjects.get(current.subject());
        }

        /**
         * True if the network has an identifiable of the subject.
         */
        boolean knows(String subject) {
            return knownSubjects.contains(subject);
        }

        /**
         * All the current objects.
         */
        Collection<CgmesObject> objects() {
            return objectsBySubject.values();
        }
    }
}
