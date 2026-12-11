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
import com.powsybl.iidm.network.Identifiable;
import com.powsybl.iidm.network.Network;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Import an SSH difference model into a network.
 * {@link #plan} checks the difference and makes the changes to apply. It writes nothing to the network.
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
public final class CgmesDifferenceImport {

    private static final Logger LOGGER = LoggerFactory.getLogger(CgmesDifferenceImport.class);

    private static final String SUPPORTED_CONTENT_DOC = "The import supports only the content of the SSH difference export. "
        + "See the section \"SSH difference export\" of the CGMES export documentation (docs/grid_exchange_formats/cgmes/export.md).";

    private CgmesDifferenceImport() {
    }

    /**
     * Check an SSH difference model against a network, and make the change of each subject. The network does not change.
     * The import supports only the content of the SSH difference export: the SSH profile,
     * and the objects and properties of the partial SSH export of the network.
     *
     * @param network the network that receives the difference
     * @param difference the difference model
     * @param behavior what to do with a conflict or with content that the import does not support:
     *                 {@link UnsupportedChangeBehavior#FAIL} throws at the first one.
     *                 {@link UnsupportedChangeBehavior#IGNORE} logs a warning, keeps the forward values of a conflict,
     *                 and leaves out the subject of unsupported content
     * @throws PowsyblException if the header has no id, if the difference does not supersede the SSH model of the network
     *                          or has its id, or with {@link UnsupportedChangeBehavior#FAIL}, at the first conflict or unsupported content
     */
    public static CgmesDifferencePlan plan(Network network, CgmesDifferenceModel difference, UnsupportedChangeBehavior behavior) {
        Objects.requireNonNull(network);
        Objects.requireNonNull(difference);
        Objects.requireNonNull(behavior);
        if (difference.header().getId() == null) {
            throw new PowsyblException("The difference model can not be imported: its header has no id");
        }
        CgmesExportContext context = new CgmesExportContext(network);
        String sshProfile = CgmesNamespace.getCim(context.getCimVersion()).getProfileUri(CgmesSubset.STEADY_STATE_HYPOTHESIS.getIdentifier());
        checkProfiles(difference.header(), sshProfile, behavior);
        checkSupersedes(network, difference.header());

        Map<String, SubjectStatements> statementsBySubject = statementsBySubject(difference);
        CurrentObjects currentObjects = CurrentObjects.of(network, context, statementsBySubject.keySet());
        List<CgmesObjectChange> changes = new ArrayList<>();
        for (SubjectStatements statements : statementsBySubject.values()) {
            CgmesObjectChange change = change(statements, currentObjects, behavior);
            if (change != null && !change.reverse().sameAs(change.forward())) {
                changes.add(change);
            }
        }
        return new CgmesDifferencePlan(difference, changes);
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
            if (reverseStatement != null && !CgmesProperty.sameObject(reverseStatement.object(), property.object())) {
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
     * Why the import does not support the statements of a subject, or null.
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
     * Why the statements of one side of a subject are not supported, or null.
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
     * The current objects of the subjects of a difference, from the partial SSH export of the network.
     */
    private static final class CurrentObjects {

        private final Map<String, CgmesObject> objectsBySubject = new HashMap<>();
        private final Set<String> knownSubjects = new LinkedHashSet<>();
        private final Map<String, List<String>> differenceSubjects = new HashMap<>();

        /**
         * Find the identifiable of each subject, then export the SSH objects of these identifiables once.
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
    }
}
