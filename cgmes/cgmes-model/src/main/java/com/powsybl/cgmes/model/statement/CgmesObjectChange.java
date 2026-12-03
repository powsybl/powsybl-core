/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.model.statement;

import com.powsybl.cgmes.model.CgmesModelException;

import java.util.List;
import java.util.Objects;

/**
 * The change of one CGMES object: the object before the change and the object after the change.
 * The two objects have the same subject and the same class. Each object contains all its properties.
 *
 * <p>A change always has both sides. To support additions and removals, make one side optional
 * (an addition has only {@code forward}, a removal only {@code reverse}), and write that side with its class,
 * because the receiver must create or delete the object.
 * Today, {@link CgmesDifferenceXmlWriter} writes no class, and the export rejects additions and removals as unsupported changes.</p>
 *
 * @param reverse the object before the change
 * @param forward the object after the change
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
public record CgmesObjectChange(CgmesObject reverse, CgmesObject forward) {

    public CgmesObjectChange {
        Objects.requireNonNull(reverse);
        Objects.requireNonNull(forward);
        if (!reverse.subject().equals(forward.subject()) || !reverse.type().equals(forward.type())) {
            throw new CgmesModelException(String.format("The two objects of a change must have the same subject and class: %s %s, %s %s",
                reverse.type(), reverse.subject(), forward.type(), forward.subject()));
        }
    }

    /**
     * Get the subject of the changed object.
     */
    public String subject() {
        return forward.subject();
    }

    /**
     * Get the statements of the object before the change, without the class statement.
     */
    public List<CgmesStatement> reverseStatements() {
        return propertyStatements(reverse);
    }

    /**
     * Get the statements of the object after the change, without the class statement.
     */
    public List<CgmesStatement> forwardStatements() {
        return propertyStatements(forward);
    }

    /**
     * Get the statements of the object without the class statement. A change does not change the class of an object.
     */
    private static List<CgmesStatement> propertyStatements(CgmesObject cgmesObject) {
        return cgmesObject.statements().stream()
            .filter(statement -> !CgmesStatement.TYPE.equals(statement.predicate()))
            .toList();
    }
}
