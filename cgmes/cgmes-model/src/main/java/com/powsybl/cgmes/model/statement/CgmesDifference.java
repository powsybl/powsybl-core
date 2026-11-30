/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.model.statement;

import com.powsybl.cgmes.model.CgmesModelException;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The changes of a set of CGMES objects, as in a difference model.
 * The receiver removes the reverse statements and adds the forward statements.
 *
 * @param changes the change of each object, in the order of the file, with only one change for each subject
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
public record CgmesDifference(List<CgmesObjectChange> changes) {

    public CgmesDifference {
        changes = List.copyOf(changes);
        Set<String> subjects = new HashSet<>();
        for (CgmesObjectChange change : changes) {
            if (!subjects.add(change.subject())) {
                throw new CgmesModelException("A difference contains more than one change of the object " + change.subject());
            }
        }
    }

    /**
     * Get the statements of all the objects before the changes, without the class statements.
     */
    public List<CgmesStatement> reverseStatements() {
        return changes.stream().flatMap(change -> change.reverseStatements().stream()).toList();
    }

    /**
     * Get the statements of all the objects after the changes, without the class statements.
     */
    public List<CgmesStatement> forwardStatements() {
        return changes.stream().flatMap(change -> change.forwardStatements().stream()).toList();
    }
}
