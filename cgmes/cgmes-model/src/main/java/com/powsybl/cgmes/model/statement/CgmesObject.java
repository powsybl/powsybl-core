/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.model.statement;

import com.powsybl.cgmes.model.CgmesModelException;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The RDF statements of one CGMES object in one profile, grouped by their subject.
 *
 * @param subject the rdf:ID of the CGMES object
 * @param type the CIM class of the object, for example {@code SynchronousMachine}
 * @param properties the properties of the object, in the order of the file
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
public record CgmesObject(String subject, String type, List<CgmesProperty> properties) {

    public CgmesObject {
        Objects.requireNonNull(subject);
        Objects.requireNonNull(type);
        properties = List.copyOf(properties);
    }

    /**
     * Group the given statements by subject: the inverse of {@link #statements}.
     * The objects are in the order of the first statement of each subject. The properties keep the order of the statements.
     * The {@link CgmesStatement#TYPE} statement of a subject gives its class.
     *
     * @throws CgmesModelException if a subject has no class or more than one class
     */
    public static List<CgmesObject> fromStatements(Collection<CgmesStatement> statements) {
        Map<String, String> types = new LinkedHashMap<>();
        Map<String, List<CgmesProperty>> properties = new LinkedHashMap<>();
        for (CgmesStatement statement : statements) {
            List<CgmesProperty> subjectProperties = properties.computeIfAbsent(statement.subject(), subject -> new ArrayList<>());
            if (CgmesStatement.TYPE.equals(statement.predicate())) {
                String type = types.putIfAbsent(statement.subject(), statement.object());
                if (type != null && !type.equals(statement.object())) {
                    throw new CgmesModelException("The object " + statement.subject() + " has more than one class: " + type + ", " + statement.object());
                }
            } else {
                subjectProperties.add(new CgmesProperty(statement.predicate(), statement.object(), statement.resource()));
            }
        }
        List<CgmesObject> objects = new ArrayList<>(properties.size());
        properties.forEach((subject, subjectProperties) -> {
            String type = types.get(subject);
            if (type == null) {
                throw new CgmesModelException("The object " + subject + " has no class: no " + CgmesStatement.TYPE + " statement");
            }
            objects.add(new CgmesObject(subject, type, subjectProperties));
        });
        return objects;
    }

    /**
     * Get the statements of this object: first the class, then one statement for each property.
     * A statement has no namespace: only {@link CgmesObjectXmlWriter} writes the namespace of a property.
     */
    public List<CgmesStatement> statements() {
        List<CgmesStatement> statements = new ArrayList<>(properties.size() + 1);
        statements.add(new CgmesStatement(subject, CgmesStatement.TYPE, type, true));
        for (CgmesProperty property : properties) {
            statements.add(new CgmesStatement(subject, property.predicate(), property.object(), property.resource()));
        }
        return statements;
    }

    /**
     * True if the other object has the same subject, type and properties, with the objects of the properties compared by
     * {@link CgmesProperty#sameObject}.
     */
    public boolean sameAs(CgmesObject other) {
        boolean same = subject.equals(other.subject) && type.equals(other.type) && properties.size() == other.properties.size();
        for (int i = 0; same && i < properties.size(); i++) {
            CgmesProperty property = properties.get(i);
            CgmesProperty otherProperty = other.properties.get(i);
            same = property.predicate().equals(otherProperty.predicate()) && property.resource() == otherProperty.resource()
                && Objects.equals(property.namespace(), otherProperty.namespace())
                && CgmesProperty.sameObject(property.object(), otherProperty.object());
        }
        return same;
    }

    /**
     * Start a new object of the given class.
     */
    public static Builder builder(String type, String subject) {
        return new Builder(type, subject);
    }

    /**
     * Collect the properties of a {@link CgmesObject} in the order of the file.
     */
    public static final class Builder {

        private final String type;
        private final String subject;
        private final List<CgmesProperty> properties = new ArrayList<>();

        private Builder(String type, String subject) {
            this.type = type;
            this.subject = subject;
        }

        /**
         * Add a property with a literal object.
         */
        public Builder literal(String predicate, String object) {
            properties.add(new CgmesProperty(predicate, object, false));
            return this;
        }

        /**
         * Add a property with a resource object.
         */
        public Builder resource(String predicate, String object) {
            properties.add(new CgmesProperty(predicate, object, true));
            return this;
        }

        /**
         * Add a property with a resource object and a predicate in the given namespace.
         */
        public Builder resource(String namespace, String predicate, String object) {
            properties.add(new CgmesProperty(predicate, object, true, Objects.requireNonNull(namespace)));
            return this;
        }

        public CgmesObject build() {
            return new CgmesObject(subject, type, properties);
        }
    }
}
