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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * The reverse and forward statements of an EQ difference, grouped by subject, with the current object of each subject in the network.
 * The current object is the object of {@link EquipmentExport#exportObjects}: it gives the class and all the EQ properties of the subject.
 * It is the mirror of {@link SshDifferenceStatements} for the EQ profile, with the additions and removals of a new duration of a temporary limit.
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
    private String additionsAndRemovalsReason;

    /**
     * The references to the limit types that the limit values of the network use after the changes.
     */
    private final Set<String> usedLimitTypes = new HashSet<>();

    private EqDifferenceStatements(Network network, CgmesExportContext context, Map<String, SubjectStatements> statementsBySubject) {
        this.network = network;
        this.context = context;
        this.statementsBySubject = statementsBySubject;
    }

    /**
     * Group the statements by subject, in the order of the forward, then of the reverse,
     * export the current objects of these subjects once, and check the additions and removals together.
     * An EQ subject that is not an identifiable (a transformer end, a limit value or type) is found with {@link EquipmentExport#identifiablesByEqObjectId}.
     */
    public static EqDifferenceStatements of(Network network, CgmesExportContext context, List<CgmesStatement> reverse, List<CgmesStatement> forward) {
        Objects.requireNonNull(network);
        Objects.requireNonNull(context);
        Objects.requireNonNull(reverse);
        Objects.requireNonNull(forward);
        EqDifferenceStatements statements = new EqDifferenceStatements(network, context, SshDifferenceStatements.bySubject(reverse, forward));
        statements.exportCurrentObjects();
        List<SubjectStatements> additionsAndRemovals = statements.statementsBySubject.values().stream()
            .filter(EqDifferenceStatements::isAdditionOrRemoval)
            .toList();
        statements.additionsAndRemovalsReason = additionsAndRemovals.isEmpty() ? null : statements.additionsAndRemovalsReason(additionsAndRemovals);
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
     * True if the class of the subject is on one side only: the difference adds or removes the object.
     */
    public boolean isAdditionOrRemoval(String subject) {
        return isAdditionOrRemoval(statementsBySubject.get(subject));
    }

    /**
     * True if the difference adds the object of the subject.
     */
    public boolean isAddition(String subject) {
        SubjectStatements statements = statementsBySubject.get(subject);
        return statements.reverseTypes.isEmpty() && !statements.forwardTypes.isEmpty();
    }

    /**
     * Why an EQ difference does not support the statements of the subject, or null. The subject is one of {@link #subjects},
     * and the difference does not add or remove its object.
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
     * Why the additions and the removals of the difference are not supported, or null. They are supported or not all together.
     */
    public String additionsAndRemovalsReason() {
        return additionsAndRemovalsReason;
    }

    /**
     * The object that the difference adds for the subject, with the forward statements. The difference adds the object of the subject.
     */
    public CgmesObject added(String subject) {
        SubjectStatements statements = statementsBySubject.get(subject);
        return new CgmesObject(statements.subject, statements.forwardTypes.get(0), statements.forward.stream().map(EqDifferenceStatements::property).toList());
    }

    /**
     * The current object that the difference removes for the subject, with the values of the EQ export. The difference removes the object of the subject.
     */
    public CgmesObject removed(String subject) {
        return EquipmentExport.withMasterResourceId(currentObjects.get(subject), context);
    }

    /**
     * True if the subject is a limit type that a limit value of the network uses after the changes: the network keeps it.
     */
    public boolean isUsedLimitType(String subject) {
        CgmesObject current = currentObjects.get(subject);
        return current != null && CgmesNames.OPERATIONAL_LIMIT_TYPE.equals(current.type())
            && usedLimitTypes.contains(CgmesExportUtil.toRdfAbout(current.subject(), context));
    }

    private static boolean isAdditionOrRemoval(SubjectStatements statements) {
        return statements.reverseTypes.isEmpty() != statements.forwardTypes.isEmpty();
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
     * True if the network has the EQ object of the subject, also if it is not a subject of the difference.
     */
    private boolean hasEqObject(String subject) {
        return currentObjects.get(subject) != null || !eqIdentifiables(subject).isEmpty();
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
     * Why the additions and removals are not supported, or null. References are compared in the form {@code #_id}.
     */
    private String additionsAndRemovalsReason(List<SubjectStatements> subjects) {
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
        for (CgmesObject cgmesObject : currentObjects.objectsBySubject.values()) {
            if (LIMIT_VALUE_CLASSES.contains(cgmesObject.type()) && !removedSubjects.contains(cgmesObject.subject())) {
                usedLimitTypes.add(value(cgmesObject, CgmesNames.OPERATIONAL_LIMIT_OPERATIONAL_LIMIT_TYPE));
            }
        }
        usedLimitTypes.addAll(addedLimitValueTypes.values());
        for (Map.Entry<String, String> addedLimitValueType : addedLimitValueTypes.entrySet()) {
            String limitType = addedLimitValueType.getValue();
            boolean currentLimitType = limitType.startsWith("#") && hasEqObject(limitType.substring(1));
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
        CgmesObject added = added(subject);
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
            reason = unsupportedStatementsReason(statements.reverse, type, removedProperties);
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

    private static boolean isLimitValueOrType(String type) {
        return LIMIT_VALUE_CLASSES.contains(type) || CgmesNames.OPERATIONAL_LIMIT_TYPE.equals(type);
    }

    private static CgmesProperty property(CgmesStatement statement) {
        return new CgmesProperty(statement.predicate(), statement.object(), statement.resource(), statement.namespace());
    }

    private static String value(CgmesObject cgmesObject, String predicate) {
        return cgmesObject.properties().stream()
            .filter(property -> property.predicate().equals(predicate))
            .map(CgmesProperty::object)
            .findFirst()
            .orElse(null);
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
}
