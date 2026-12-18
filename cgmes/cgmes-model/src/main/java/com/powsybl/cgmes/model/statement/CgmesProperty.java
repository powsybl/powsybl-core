/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.model.statement;

import java.util.Objects;

/**
 * A property of a {@link CgmesObject}: the predicate and the object of one RDF statement.
 *
 * @param predicate the local name of the predicate, for example {@code SynchronousMachine.referencePriority}
 * @param object the object as it is written in the file: the lexical form of a literal, or the IRI of a resource
 * @param resource {@code true} if the object is a resource (an enumeration value or a reference), {@code false} if it is a literal
 * @param namespace the namespace of the predicate, or null for the CIM namespace
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
public record CgmesProperty(String predicate, String object, boolean resource, String namespace) {

    public CgmesProperty {
        Objects.requireNonNull(predicate);
        Objects.requireNonNull(object);
    }

    /**
     * A property with a predicate in the CIM namespace.
     */
    public CgmesProperty(String predicate, String object, boolean resource) {
        this(predicate, object, resource, null);
    }

    /**
     * True if the two objects are equal, or are "-0" and "0": the same xsd:float value with the two signs of zero.
     */
    public static boolean sameObject(String object1, String object2) {
        return Objects.equals(zeroWithoutSign(object1), zeroWithoutSign(object2));
    }

    private static String zeroWithoutSign(String object) {
        return "-0".equals(object) ? "0" : object;
    }
}
