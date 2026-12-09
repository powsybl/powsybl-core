/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.conversion;

import com.powsybl.cgmes.model.statement.CgmesDifferenceModel;
import com.powsybl.cgmes.model.statement.CgmesObjectChange;

import java.util.List;
import java.util.Objects;

/**
 * The checked changes of an SSH difference model on a network, before they are applied.
 * {@link CgmesDifferenceImport#plan} makes it, and it writes nothing to the network.
 *
 * @param difference the difference model of the plan, with its header
 * @param changes one change for each subject of the difference whose target object is not equal to its current object,
 *                in the order of its first statement in the forward, then in the reverse. The {@code reverse} of a change is the current object of the subject in the network,
 *                and its {@code forward} is the target object: the current object with the forward values
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
public record CgmesDifferencePlan(CgmesDifferenceModel difference, List<CgmesObjectChange> changes) {

    public CgmesDifferencePlan {
        Objects.requireNonNull(difference);
        changes = List.copyOf(changes);
    }
}
