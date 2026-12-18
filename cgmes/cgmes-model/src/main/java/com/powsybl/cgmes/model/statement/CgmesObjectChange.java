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
 * An addition has only the object after the change, and a removal only the object before the change:
 * their statements contain the class, because the receiver must create or delete the object.
 *
 * @param reverse the object before the change, or null for an addition
 * @param forward the object after the change, or null for a removal
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
public record CgmesObjectChange(CgmesObject reverse, CgmesObject forward) {

    public CgmesObjectChange {
        if (reverse == null && forward == null) {
            throw new CgmesModelException("A change must have an object before or after the change");
        }
        if (reverse != null && forward != null
            && (!reverse.subject().equals(forward.subject()) || !reverse.type().equals(forward.type()))) {
            throw new CgmesModelException(String.format("The two objects of a change must have the same subject and class: %s %s, %s %s",
                reverse.type(), reverse.subject(), forward.type(), forward.subject()));
        }
    }

    /**
     * Get the addition of the given object.
     */
    public static CgmesObjectChange addition(CgmesObject forward) {
        return new CgmesObjectChange(null, Objects.requireNonNull(forward));
    }

    /**
     * Get the removal of the given object.
     */
    public static CgmesObjectChange removal(CgmesObject reverse) {
        return new CgmesObjectChange(Objects.requireNonNull(reverse), null);
    }

    /**
     * True if the change adds or removes the object.
     */
    public boolean isAdditionOrRemoval() {
        return reverse == null || forward == null;
    }

    /**
     * Get the subject of the changed object.
     */
    public String subject() {
        return forward != null ? forward.subject() : reverse.subject();
    }

    /**
     * Get the statements of the object before the change. They contain the class only for a removal.
     */
    public List<CgmesStatement> reverseStatements() {
        return statements(reverse);
    }

    /**
     * Get the statements of the object after the change. They contain the class only for an addition.
     */
    public List<CgmesStatement> forwardStatements() {
        return statements(forward);
    }

    /**
     * Get the statements of the given side. A change of an object that stays does not change its class.
     */
    private List<CgmesStatement> statements(CgmesObject cgmesObject) {
        List<CgmesStatement> statements = List.of();
        if (cgmesObject != null && isAdditionOrRemoval()) {
            statements = cgmesObject.statements();
        } else if (cgmesObject != null) {
            statements = cgmesObject.statements().stream()
                .filter(statement -> !CgmesStatement.TYPE.equals(statement.predicate()))
                .toList();
        }
        return statements;
    }
}
