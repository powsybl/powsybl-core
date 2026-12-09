/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.conversion;

import com.powsybl.cgmes.conversion.export.CgmesExportContext;
import com.powsybl.cgmes.conversion.export.SshExportedIdentifiables.UnsupportedChangeBehavior;
import com.powsybl.cgmes.conversion.export.SteadyStateHypothesisExport;
import com.powsybl.cgmes.conversion.export.SteadyStateHypothesisWriter;
import com.powsybl.cgmes.extensions.CgmesMetadataModels;
import com.powsybl.cgmes.extensions.CgmesTapChanger;
import com.powsybl.cgmes.extensions.CgmesTapChangers;
import com.powsybl.cgmes.model.CgmesMetadataModel;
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
import com.powsybl.iidm.network.NetworkFactory;
import com.powsybl.iidm.serde.NetworkSerDe;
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
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;

/**
 * Import an SSH difference model into a network.
 *
 * <p>{@link #plan} checks the difference and makes the changes to apply. It writes nothing to the network.
 * {@link #apply} writes the changes of a plan to the network.
 * The import supports only the content of the SSH difference export: the SSH profile,
 * and the objects and properties of the partial SSH export of the network.
 * The reference of the plan is this export: the current object of each subject is the object of the export of the network now.</p>
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
public final class CgmesDifferenceImport {

    private static final Logger LOGGER = LoggerFactory.getLogger(CgmesDifferenceImport.class);

    private static final String SUPPORTED_CONTENT_DOC = "The import supports only the content of the SSH difference export. "
        + "See the section \"SSH difference export\" of the CGMES export documentation (docs/grid_exchange_formats/cgmes/export.md).";

    /**
     * The name of the partial SSH file that the apply gives to the SSH update. The CGMES import finds the SSH subset by the "_SSH" in the name.
     */
    private static final String PARTIAL_SSH_FILE_NAME = "difference_SSH.xml";

    private CgmesDifferenceImport() {
    }

    /**
     * Check an SSH difference model against a network, and make the change of each subject. The network does not change.
     * <ol>
     *     <li>The header: each profile must be the SSH profile of the CIM version of the network. The difference must supersede the SSH model of the network
     *     in its {@link CgmesMetadataModels}, and its id must not be the id of this model.</li>
     *     <li>A subject with a class statement on one side only adds or removes an object: the import does not support this change.</li>
     *     <li>The current object of each subject is the object of the partial SSH export of the network.
     *     The difference can give the subject with or without the first "_" of its rdf:ID, and encoded as the export writes it.
     *     The import does not support a subject that the network does not know, that the export does not write,
     *     or that has more than one form in the difference.</li>
     *     <li>Each property must be a property of the current object, with not more than one value on each side,
     *     and with the same kind of value: a literal or a resource. A property in the reverse must also be in the forward.</li>
     *     <li>Each reverse value must be equal to the current value, as a lexical value.
     *     A property in the forward must also be in the reverse. If not, the change is a conflict.</li>
     *     <li>The target object is the current object with the forward values.
     *     Thus a difference can give only the changed properties of an object.
     *     The plan contains no change for a subject whose target object is equal to its current object.</li>
     * </ol>
     * A header without an id, a difference without a superseded model, a superseded model that is not the SSH model of the network,
     * and a difference with the id of the SSH model of the network always fail.
     *
     * @param network the network that receives the difference
     * @param difference the difference model, for example of {@link com.powsybl.cgmes.model.statement.CgmesDifferenceXmlReader}
     * @param behavior what to do with a conflict or with content that the import does not support:
     *                 {@link UnsupportedChangeBehavior#FAIL} throws at the first one,
     *                 {@link UnsupportedChangeBehavior#IGNORE} logs a warning. It keeps the forward of a conflict,
     *                 and it leaves out the subject of unsupported content. For a profile that the import does not support,
     *                 it logs a warning and checks all the statements
     * @throws PowsyblException if the check of the header fails, or with {@link UnsupportedChangeBehavior#FAIL},
     *                          at the first conflict or unsupported content
     */
    public static CgmesDifferencePlan plan(Network network, CgmesDifferenceModel difference, UnsupportedChangeBehavior behavior) {
        Objects.requireNonNull(network);
        Objects.requireNonNull(difference);
        Objects.requireNonNull(behavior);
        checkId(difference.header());
        // The context of the export of the current objects: it gives the CIM version of the network
        CgmesExportContext context = new CgmesExportContext(network);
        String sshProfile = CgmesNamespace.getCim(context.getCimVersion()).getProfileUri(CgmesSubset.STEADY_STATE_HYPOTHESIS.getIdentifier());
        checkProfiles(difference.header(), sshProfile, behavior);
        checkSupersedes(network, difference.header());

        Map<String, SubjectStatements> statementsBySubject = statementsBySubject(difference);
        CurrentObjects currentObjects = CurrentObjects.of(network, context, statementsBySubject.keySet());
        List<CgmesObjectChange> changes = new ArrayList<>();
        for (SubjectStatements statements : statementsBySubject.values()) {
            CgmesObjectChange change = change(statements, currentObjects, behavior);
            if (change != null && !change.reverse().equals(change.forward())) {
                changes.add(change);
            }
        }
        return new CgmesDifferencePlan(difference, changes);
    }

    /**
     * Apply the changes of a plan to the network, with the SSH update of the CGMES import.
     * <ol>
     *     <li>The difference of the plan must supersede the SSH model of the network. Thus the same plan can not apply two times.</li>
     *     <li>The method writes the target objects of the plan as a partial SSH file in memory,
     *     with a header that gives the SSH model of the network after the apply, and the dates of the difference.</li>
     *     <li>The SSH update of the CGMES import reads this file with {@link CgmesImport#USE_PREVIOUS_VALUES_DURING_UPDATE},
     *     so the elements without a target object keep their SSH values.
     *     The update sets the state variables of all the elements again.
     *     It also emits the events of the IIDM setters to the listeners of the network.</li>
     *     <li>The update runs first on a copy of the network. If the update of the copy fails, the method throws, and the network does not change.
     *     See {@code updateOrLeaveUnchanged} for the detection of a failed update.</li>
     * </ol>
     * A plan without changes changes only the SSH model, the dates and the state variables of the network.
     * The method does not compare the network with the reverse values again: it overwrites a change of the network after the plan.
     *
     * @param network the network that receives the difference: the network of the plan
     * @param plan the plan of the difference, from {@link #plan}
     * @param reportNode the report node of the update
     * @throws PowsyblException if the header of the difference has no id, if the difference does not supersede the SSH model of the network,
     *                          or if the update of the copy of the network fails. Then the network does not change
     */
    public static void apply(Network network, CgmesDifferencePlan plan, ReportNode reportNode) {
        Objects.requireNonNull(network);
        Objects.requireNonNull(plan);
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

        updateOrLeaveUnchanged(network, plan, partialSsh, reportNode);
    }

    /**
     * Update the network with the partial SSH of a plan, or throw and leave the network unchanged.
     * This method is the only place of the detection and of the rollback of a failed update:
     * <ol>
     *     <li>The update runs first on a copy of the network, with the connectables in the same order.
     *     The report node gets the reports of this update.</li>
     *     <li>The update of the copy fails if it throws, or if the partial SSH export of the copy does not give the target object
     *     of each change. The SSH update ignores some invalid values with no exception, for example a tap step out of range:
     *     then the export gives the old value. If the update of the copy fails, the method throws, and the network does not change.
     *     A {@link PowsyblException} of the update, for example a validation exception, comes with the id of the difference.
     *     Another exception of the update comes as it is.</li>
     *     <li>Else the update runs on the network. It reads the same partial SSH, so it gives the same result.
     *     This update is not checked again.</li>
     * </ol>
     * The copy costs time and memory in proportion to the size of the network.
     * The listeners of the network get only the events of an update of the network, after the update of the copy did not fail.
     */
    private static void updateOrLeaveUnchanged(Network network, CgmesDifferencePlan plan, MemDataSource partialSsh, ReportNode reportNode) {
        String id = plan.difference().header().getId();
        Network copy = NetworkSerDe.copy(network, NetworkFactory.findDefault(), true);
        try {
            sshUpdate(copy, partialSsh, reportNode);
        } catch (PowsyblException e) {
            throw new PowsyblException("The difference model " + id + " can not be imported: the SSH update fails: "
                + Objects.toString(e.getMessage(), e.getClass().getSimpleName()) + ". The network does not change", e);
        }
        List<String> mismatches = mismatches(copy, plan);
        if (!mismatches.isEmpty()) {
            throw new PowsyblException("The difference model " + id + " can not be imported: the SSH update does not give the target values "
                + mismatches + ". The network does not change");
        }
        sshUpdate(network, partialSsh, ReportNode.NO_OP);
    }

    private static void sshUpdate(Network network, MemDataSource partialSsh, ReportNode reportNode) {
        Properties parameters = new Properties();
        parameters.put(CgmesImport.USE_PREVIOUS_VALUES_DURING_UPDATE, "true");
        new CgmesImport().update(network, partialSsh, parameters, reportNode);
    }

    /**
     * The target values that the partial SSH export of the network does not give, as "class subject property: target value, network value".
     * The comparison is on the lexical values, as the comparison of the reverse values in {@link #plan}.
     * Thus a target value must have the form of the export: for example, a step "2.0" does not match the exported step "2".
     */
    private static List<String> mismatches(Network network, CgmesDifferencePlan plan) {
        Set<String> subjects = new LinkedHashSet<>();
        plan.changes().forEach(change -> subjects.add(change.forward().subject()));
        CurrentObjects currentObjects = CurrentObjects.of(network, new CgmesExportContext(network), subjects);
        List<String> mismatches = new ArrayList<>();
        for (CgmesObjectChange change : plan.changes()) {
            CgmesObject target = change.forward();
            Map<String, String> values = new HashMap<>();
            Optional.ofNullable(currentObjects.get(target.subject()))
                .ifPresent(current -> current.properties().forEach(p -> values.put(p.predicate(), p.object())));
            for (CgmesProperty property : target.properties()) {
                if (!property.object().equals(values.get(property.predicate()))) {
                    mismatches.add(target.type() + " " + target.subject() + " " + property.predicate() + ": target " + property.object()
                        + ", network " + values.get(property.predicate()));
                }
            }
        }
        return mismatches;
    }

    /**
     * The SSH model of the network after the apply of the difference, and the dates of the update.
     * The SSH update reads them from the header of the partial SSH file. Thus they become:
     * <ul>
     *     <li>the SSH model of the {@link CgmesMetadataModels} of the network: the current SSH model,
     *     with the id, the version, the description and the superseded models of the difference.
     *     Its profiles, its dependencies and its modeling authority set stay. Thus the next difference supersedes this difference;</li>
     *     <li>the case date of the network: the scenario time of the difference;</li>
     *     <li>the forecast distance of the network: the time from the creation of the difference to its scenario time.</li>
     * </ul>
     * A date that the difference does not give keeps the instant of the network.
     * The header contains the dates in UTC and to the second, so the case date is in UTC and to the second.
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
     * Check that the difference supersedes the SSH model of the network, and that its id is new.
     * <p>A difference without a superseded model always fails, also with {@link UnsupportedChangeBehavior#IGNORE},
     * because a receiver must apply a difference only on the model that it supersedes.</p>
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
    }

    /**
     * Group the statements by subject, in the order of the first statement of each subject in the forward, then in the reverse.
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
    private static CgmesObjectChange change(SubjectStatements statements, CurrentObjects currentObjects, UnsupportedChangeBehavior behavior) {
        String reason = unsupportedReason(statements, currentObjects);
        if (reason != null) {
            unsupported(reason, behavior);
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
            if (reverseStatement != null && !reverseStatement.object().equals(property.object())) {
                conflicts.add(property.predicate() + ": reverse " + reverseStatement.object() + ", network " + property.object());
            } else if (reverseStatement == null && forwardStatement != null) {
                conflicts.add(property.predicate() + ": no reverse value, network " + property.object());
            }
            targetProperties.add(forwardStatement != null ? new CgmesProperty(property.predicate(), forwardStatement.object(), forwardStatement.resource()) : property);
        }
        if (!conflicts.isEmpty()) {
            conflict("the reverse values of " + current.type() + " " + statements.subject + " are not the values of the network: " + conflicts, behavior);
        }
        return new CgmesObjectChange(current, new CgmesObject(current.subject(), current.type(), targetProperties));
    }

    /**
     * Why the import does not support the statements of a subject, or null if it supports them.
     */
    private static String unsupportedReason(SubjectStatements statements, CurrentObjects currentObjects) {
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
                ? "the SSH export of the network writes no object " + subject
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
        String reason = unsupportedStatementsReason(statements.reverse, current.type(), currentProperties);
        if (reason == null) {
            reason = unsupportedStatementsReason(statements.forward, current.type(), currentProperties);
        }
        if (reason != null) {
            return reason;
        }
        Set<String> forwardPredicates = byPredicate(statements.forward).keySet();
        for (CgmesStatement statement : statements.reverse) {
            if (!forwardPredicates.contains(statement.predicate())) {
                return "the difference removes the value of " + current.type() + " " + subject + " " + statement.predicate() + " and gives no new value";
            }
        }
        List<CgmesStatement> allStatements = new ArrayList<>(statements.reverse);
        allStatements.addAll(statements.forward);
        for (CgmesStatement statement : allStatements) {
            if (statement.resource() != currentProperties.get(statement.predicate()).resource()) {
                return "the value " + statement.object() + " of " + current.type() + " " + subject + " " + statement.predicate()
                    + (statement.resource() ? " is a resource, but the export writes a literal" : " is a literal, but the export writes a resource");
            }
        }
        return null;
    }

    /**
     * Why the statements of one side of a subject are not supported: a property that the current object does not have,
     * or a property with more than one value. Null if they are supported.
     */
    private static String unsupportedStatementsReason(List<CgmesStatement> statements, String type, Map<String, CgmesProperty> currentProperties) {
        Set<String> predicates = new LinkedHashSet<>();
        for (CgmesStatement statement : statements) {
            if (!currentProperties.containsKey(statement.predicate())) {
                return "the SSH export writes no property " + statement.predicate() + " for " + type + " " + statement.subject();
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

    /**
     * The current objects of the subjects of a difference: the objects of the partial SSH export of the identifiables of the subjects.
     */
    private static final class CurrentObjects {

        private final Map<String, CgmesObject> objectsBySubject = new HashMap<>();
        private final Set<String> knownSubjects = new LinkedHashSet<>();
        private final Map<String, List<String>> differenceSubjects = new HashMap<>();

        /**
         * Find the identifiable of each subject, then export the SSH objects of these identifiables once.
         * The identifiable of a subject has the subject as id or as alias (a terminal, a tap changer),
         * or as the CGMES id of its regulating control, its generating unit or its tap changer control.
         */
        static CurrentObjects of(Network network, CgmesExportContext context, Set<String> subjects) {
            CurrentObjects currentObjects = new CurrentObjects();
            Set<Identifiable<?>> identifiables = new LinkedHashSet<>();
            Map<String, Identifiable<?>> identifiablesByCgmesId = null;
            for (String subject : subjects) {
                List<String> ids = ids(subject);
                Identifiable<?> identifiable = ids.stream().map(network::getIdentifiable).filter(Objects::nonNull).findFirst().orElse(null);
                if (identifiable == null) {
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
            context.setSshExportedIdentifiables(identifiables);
            SteadyStateHypothesisExport.export(network, cgmesObject -> currentObjects.objectsBySubject.put(cgmesObject.subject(), cgmesObject), context);
            for (String subject : subjects) {
                CgmesObject cgmesObject = currentObjects.get(subject);
                if (cgmesObject != null) {
                    currentObjects.differenceSubjects.computeIfAbsent(cgmesObject.subject(), k -> new ArrayList<>()).add(subject);
                }
            }
            return currentObjects;
        }

        /**
         * The ids of a subject in the network: the subject, then the subject with or without its first "_",
         * then the same two ids decoded. A file gives the rdf:ID of the subject: the export adds a "_" to an id without it,
         * and it encodes the id as a URL.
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
         * The network has no index of these ids: the method visits all the identifiables once.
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
    }
}
