/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.conversion.export;

import com.powsybl.cgmes.conversion.export.SshDifferenceStatements.CurrentObjects;
import com.powsybl.cgmes.conversion.export.SshDifferenceStatements.SubjectStatements;
import com.powsybl.cgmes.model.CgmesNames;
import com.powsybl.cgmes.model.statement.CgmesObject;
import com.powsybl.cgmes.model.statement.CgmesProperty;
import com.powsybl.cgmes.model.statement.CgmesStatement;
import com.powsybl.commons.exceptions.UncheckedXmlStreamException;
import com.powsybl.iidm.network.Identifiable;
import com.powsybl.iidm.network.Network;

import javax.xml.stream.XMLStreamException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * The reverse and forward statements of an EQ difference, grouped by subject, with the current object of each subject in the network.
 * The current object is the object of {@link EquipmentExport#exportObjects}: it gives the class and all the EQ properties of the subject.
 * It is the mirror of {@link SshDifferenceStatements} for the EQ profile.
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
public final class EqDifferenceStatements {

    private static final Set<String> LIMIT_VALUE_CLASSES = Set.of(CgmesNames.CURRENT_LIMIT, CgmesNames.ACTIVE_POWER_LIMIT, CgmesNames.APPARENT_POWER_LIMIT);

    /**
     * The EQ properties that the export writes only for some values: gch if it is not zero, and a voltage limit if it is defined.
     */
    private static final Set<String> OPTIONAL_PREDICATES = Set.of(CgmesNames.AC_LINE_SEGMENT_GCH,
        CgmesNames.VOLTAGE_LEVEL_LOW_VOLTAGE_LIMIT, CgmesNames.VOLTAGE_LEVEL_HIGH_VOLTAGE_LIMIT);

    /**
     * The EQ properties of a limit value that an EQ difference does not change.
     */
    private static final Set<String> LIMIT_VALUE_FIXED_PREDICATES = Set.of(CgmesNames.IDENTIFIED_OBJECT_NAME,
        CgmesNames.OPERATIONAL_LIMIT_OPERATIONAL_LIMIT_SET, CgmesNames.OPERATIONAL_LIMIT_OPERATIONAL_LIMIT_TYPE);

    private final Map<String, SubjectStatements> statementsBySubject;
    private final CurrentObjects currentObjects = new CurrentObjects();
    private final Network network;
    private final CgmesExportContext context;
    private Map<String, Set<Identifiable<?>>> identifiablesByEqObjectId;

    private EqDifferenceStatements(Network network, CgmesExportContext context, Map<String, SubjectStatements> statementsBySubject) {
        this.network = network;
        this.context = context;
        this.statementsBySubject = statementsBySubject;
    }

    /**
     * Group the statements by subject, in the order of the forward, then of the reverse,
     * and export the current objects of these subjects once.
     * An EQ subject that is not an identifiable (a transformer end, a limit value or type) is found with {@link EquipmentExport#identifiablesByEqObjectId}.
     */
    public static EqDifferenceStatements of(Network network, CgmesExportContext context, List<CgmesStatement> reverse, List<CgmesStatement> forward) {
        Objects.requireNonNull(network);
        Objects.requireNonNull(context);
        Objects.requireNonNull(reverse);
        Objects.requireNonNull(forward);
        EqDifferenceStatements statements = new EqDifferenceStatements(network, context, SshDifferenceStatements.bySubject(reverse, forward));
        statements.exportCurrentObjects();
        return statements;
    }

    /**
     * Get the subjects of the statements, in the order of the forward, then of the reverse.
     */
    public Set<String> subjects() {
        return statementsBySubject.keySet();
    }

    /**
     * Get the current object of the subject, or null if the EQ export of the network writes no object with one of the ids of the subject.
     */
    public CgmesObject current(String subject) {
        return currentObjects.get(subject);
    }

    /**
     * Get the reverse statements of the subject by predicate, without the class statements. The subject is one of {@link #subjects}.
     */
    public Map<String, CgmesStatement> reverse(String subject) {
        return Collections.unmodifiableMap(SshDifferenceStatements.byPredicate(statementsBySubject.get(subject).reverse));
    }

    /**
     * Get the forward statements of the subject by predicate, without the class statements. The subject is one of {@link #subjects}.
     */
    public Map<String, CgmesStatement> forward(String subject) {
        return Collections.unmodifiableMap(SshDifferenceStatements.byPredicate(statementsBySubject.get(subject).forward));
    }

    /**
     * Why an EQ difference does not support the statements of the subject, or null. The subject is one of {@link #subjects}.
     */
    public String unsupportedReason(String subject) {
        SubjectStatements statements = statementsBySubject.get(subject);
        String reason = SshDifferenceStatements.objectReason(statements, currentObjects, "EQ");
        if (reason != null) {
            return reason;
        }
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
        Set<String> forwardPredicates = SshDifferenceStatements.byPredicate(statements.forward).keySet();
        for (CgmesStatement statement : statements.reverse) {
            if (!forwardPredicates.contains(statement.predicate()) && !OPTIONAL_PREDICATES.contains(statement.predicate())) {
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
        return fixedValueChangeReason(statements.forward, current, currentProperties);
    }

    /**
     * Find the identifiable of each subject, then export the EQ objects of these identifiables once.
     */
    private void exportCurrentObjects() {
        Set<Identifiable<?>> identifiables = new LinkedHashSet<>();
        for (String subject : subjects()) {
            Identifiable<?> identifiable = CurrentObjects.ids(subject).stream().map(network::getIdentifiable).filter(Objects::nonNull).findFirst().orElse(null);
            if (identifiable == null) {
                identifiables.addAll(eqIdentifiables(subject));
            } else {
                identifiables.add(identifiable);
                currentObjects.knownSubjects.add(subject);
            }
        }
        try {
            EquipmentExport.exportObjects(network, identifiables, cgmesObject -> currentObjects.objectsBySubject.put(cgmesObject.subject(), cgmesObject), context);
        } catch (XMLStreamException e) {
            throw new UncheckedXmlStreamException(e);
        }
        currentObjects.indexDifferenceSubjects(subjects());
    }

    /**
     * The identifiables that give the EQ object of a subject, from the index of the EQ object ids, made once.
     */
    private Set<Identifiable<?>> eqIdentifiables(String subject) {
        if (identifiablesByEqObjectId == null) {
            identifiablesByEqObjectId = EquipmentExport.identifiablesByEqObjectId(network, context);
        }
        return CurrentObjects.ids(subject).stream()
            .map(identifiablesByEqObjectId::get)
            .filter(Objects::nonNull)
            .findFirst()
            .orElse(Set.of());
    }

    /**
     * Why the statements of one side of a subject are not supported, or null.
     */
    private static String unsupportedStatementsReason(List<CgmesStatement> statements, String type, Map<String, CgmesProperty> currentProperties) {
        Set<String> predicates = new LinkedHashSet<>();
        for (CgmesStatement statement : statements) {
            boolean optional = OPTIONAL_PREDICATES.contains(statement.predicate()) && statement.predicate().startsWith(type + ".");
            if (!currentProperties.containsKey(statement.predicate()) && !optional) {
                return "the EQ export writes no property " + statement.predicate() + " for " + type + " " + statement.subject();
            }
            if (!predicates.add(statement.predicate())) {
                return "the difference gives more than one value to " + type + " " + statement.subject() + " " + statement.predicate();
            }
        }
        return null;
    }

    /**
     * Why the statement is not a resource or a literal as in the export, or null.
     */
    private static String formReason(CgmesStatement statement, CgmesProperty currentProperty, String type) {
        // An optional EQ property that the network does not have is a literal
        boolean resource = currentProperty != null && currentProperty.resource();
        String reason = null;
        if (statement.resource() != resource) {
            reason = "the value " + statement.object() + " of " + type + " " + statement.subject() + " " + statement.predicate()
                + (statement.resource() ? " is a resource, but the export writes a literal" : " is a literal, but the export writes a resource");
        }
        return reason;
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
}
