/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.conversion.export;

import com.powsybl.cgmes.conversion.Conversion;
import com.powsybl.cgmes.extensions.CgmesTapChanger;
import com.powsybl.cgmes.extensions.CgmesTapChangers;
import com.powsybl.cgmes.model.statement.CgmesObject;
import com.powsybl.cgmes.model.statement.CgmesProperty;
import com.powsybl.cgmes.model.statement.CgmesStatement;
import com.powsybl.iidm.network.Identifiable;
import com.powsybl.iidm.network.Network;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * The reverse and forward statements of an SSH difference, grouped by subject, with the current object of each subject in the network.
 * The current object is the object of the partial SSH export of the network: it gives the class and all the SSH properties of the subject.
 * The statements can come from a difference file or from another tool.
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
public final class SshDifferenceStatements {

    private final Map<String, SubjectStatements> statementsBySubject;
    private final CurrentObjects currentObjects;

    private SshDifferenceStatements(Map<String, SubjectStatements> statementsBySubject, CurrentObjects currentObjects) {
        this.statementsBySubject = statementsBySubject;
        this.currentObjects = currentObjects;
    }

    /**
     * Group the statements by subject, in the order of the forward, then of the reverse,
     * and export the current objects of these subjects once, with a default {@link CgmesExportContext} of the network.
     */
    public static SshDifferenceStatements of(Network network, List<CgmesStatement> reverse, List<CgmesStatement> forward) {
        return of(network, new CgmesExportContext(network), reverse, forward);
    }

    /**
     * As {@link #of(Network, List, List)}, with a default context of the network that the caller gives.
     * The method sets the exported identifiables of the context.
     */
    public static SshDifferenceStatements of(Network network, CgmesExportContext context, List<CgmesStatement> reverse, List<CgmesStatement> forward) {
        Objects.requireNonNull(network);
        Objects.requireNonNull(context);
        Objects.requireNonNull(reverse);
        Objects.requireNonNull(forward);
        Map<String, SubjectStatements> statementsBySubject = bySubject(reverse, forward);
        CurrentObjects currentObjects = CurrentObjects.of(network, context, statementsBySubject.keySet());
        return new SshDifferenceStatements(statementsBySubject, currentObjects);
    }

    /**
     * Group the statements by subject, in the order of the forward, then of the reverse.
     */
    static Map<String, SubjectStatements> bySubject(List<CgmesStatement> reverse, List<CgmesStatement> forward) {
        Map<String, SubjectStatements> statementsBySubject = new LinkedHashMap<>();
        for (CgmesStatement statement : forward) {
            SubjectStatements statements = statementsBySubject.computeIfAbsent(statement.subject(), SubjectStatements::new);
            if (CgmesStatement.TYPE.equals(statement.predicate())) {
                statements.forwardTypes.add(statement.object());
            } else {
                statements.forward.add(statement);
            }
        }
        for (CgmesStatement statement : reverse) {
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
     * Get the subjects of the statements, in the order of the forward, then of the reverse.
     */
    public Set<String> subjects() {
        return statementsBySubject.keySet();
    }

    /**
     * Get the current object of the subject, or null if the SSH export of the network writes no object with one of the ids of the subject.
     */
    public CgmesObject current(String subject) {
        return currentObjects.get(subject);
    }

    /**
     * Get the reverse statements of the subject by predicate, without the class statements. The subject is one of {@link #subjects}.
     * A supported subject has at most one statement for each predicate.
     */
    public Map<String, CgmesStatement> reverse(String subject) {
        return Collections.unmodifiableMap(byPredicate(statementsBySubject.get(subject).reverse));
    }

    /**
     * Get the forward statements of the subject by predicate, without the class statements. The subject is one of {@link #subjects}.
     * A supported subject has at most one statement for each predicate.
     */
    public Map<String, CgmesStatement> forward(String subject) {
        return Collections.unmodifiableMap(byPredicate(statementsBySubject.get(subject).forward));
    }

    /**
     * Why an SSH difference does not support the statements of the subject, or null. The subject is one of {@link #subjects}.
     */
    public String unsupportedReason(String subject) {
        return unsupportedReason(statementsBySubject.get(subject), currentObjects);
    }

    /**
     * The statements of one subject: its class on each side, and its other statements.
     */
    static final class SubjectStatements {
        final String subject;
        final List<String> reverseTypes = new ArrayList<>();
        final List<String> forwardTypes = new ArrayList<>();
        final List<CgmesStatement> reverse = new ArrayList<>();
        final List<CgmesStatement> forward = new ArrayList<>();

        private SubjectStatements(String subject) {
            this.subject = subject;
        }
    }

    private static String unsupportedReason(SubjectStatements statements, CurrentObjects currentObjects) {
        String reason = objectReason(statements, currentObjects, "SSH");
        if (reason != null) {
            return reason;
        }
        String subject = statements.subject;
        CgmesObject current = currentObjects.get(subject);
        Map<String, CgmesProperty> currentProperties = new HashMap<>();
        current.properties().forEach(property -> currentProperties.put(property.predicate(), property));
        reason = unsupportedStatementsReason(statements.reverse, current.type(), currentProperties);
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
     * Why the difference does not support the object of a subject, or null: an added or removed object, no current object,
     * more than one subject for the object, or another class. The export is SSH or EQ.
     */
    static String objectReason(SubjectStatements statements, CurrentObjects currentObjects, String export) {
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
                ? "the " + export + " export of the network writes no object " + subject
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
        return null;
    }

    /**
     * Why the statements of one side of a subject are not supported, or null.
     */
    private static String unsupportedStatementsReason(List<CgmesStatement> statements, String type, Map<String, CgmesProperty> currentProperties) {
        Set<String> predicates = new LinkedHashSet<>();
        for (CgmesStatement statement : statements) {
            // The SSH export writes its properties in the CIM namespace: a property in another namespace is another property
            CgmesProperty currentProperty = currentProperties.get(statement.predicate());
            if (currentProperty == null || !Objects.equals(statement.namespace(), currentProperty.namespace())) {
                return "the SSH export writes no property " + Objects.toString(statement.namespace(), "") + statement.predicate()
                    + " for " + type + " " + statement.subject();
            }
            if (!predicates.add(statement.predicate())) {
                return "the difference gives more than one value to " + type + " " + statement.subject() + " " + statement.predicate();
            }
        }
        return null;
    }

    static Map<String, CgmesStatement> byPredicate(List<CgmesStatement> statements) {
        Map<String, CgmesStatement> byPredicate = new LinkedHashMap<>();
        statements.forEach(statement -> byPredicate.put(statement.predicate(), statement));
        return byPredicate;
    }

    /**
     * The current objects of the subjects of a difference, from the partial SSH export of the network.
     */
    static final class CurrentObjects {

        final Map<String, CgmesObject> objectsBySubject = new HashMap<>();
        final Set<String> knownSubjects = new LinkedHashSet<>();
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
            currentObjects.indexDifferenceSubjects(subjects);
            return currentObjects;
        }

        /**
         * Keep the subjects of the difference that give each current object, after the export of the current objects.
         */
        void indexDifferenceSubjects(Set<String> subjects) {
            for (String subject : subjects) {
                CgmesObject cgmesObject = get(subject);
                if (cgmesObject != null) {
                    differenceSubjects.computeIfAbsent(cgmesObject.subject(), k -> new ArrayList<>()).add(subject);
                }
            }
        }

        /**
         * The possible ids of a subject: the subject with and without its first "_", then the same ids decoded as a URL.
         */
        static List<String> ids(String subject) {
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
