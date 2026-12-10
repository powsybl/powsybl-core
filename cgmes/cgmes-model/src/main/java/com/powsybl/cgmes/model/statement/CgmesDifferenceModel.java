/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.model.statement;

import com.powsybl.cgmes.model.CgmesMetadataModel;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Objects;

/**
 * A CGMES difference model: the header and the statements of its reverse and forward containers.
 *
 * @param header the metadata of the model
 * @param scenarioTime the scenario time, or {@code null} if the header has none
 * @param created the creation time, or {@code null} if the header has none
 * @param reverse the statements of {@code dm:reverseDifferences}, in the order of the file
 * @param forward the statements of {@code dm:forwardDifferences}, in the order of the file
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
public record CgmesDifferenceModel(CgmesMetadataModel header, ZonedDateTime scenarioTime, ZonedDateTime created,
                                   List<CgmesStatement> reverse, List<CgmesStatement> forward) {

    public CgmesDifferenceModel {
        Objects.requireNonNull(header);
        reverse = List.copyOf(reverse);
        forward = List.copyOf(forward);
    }
}
