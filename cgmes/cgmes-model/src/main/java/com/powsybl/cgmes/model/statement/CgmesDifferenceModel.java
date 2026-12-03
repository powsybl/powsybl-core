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
 * A CGMES difference model: the header and the statements of its two containers, as they are written.
 * The receiver removes the reverse statements and adds the forward statements.
 *
 * <p>This record knows no network. {@link CgmesDifferenceXmlReader} makes it from a file.
 * A caller can also make it from statements, without XML.</p>
 *
 * @param header the metadata of the model: id, description, version, modeling authority set, profiles, dependencies and superseded models
 * @param scenarioTime the scenario time of the model, or {@code null} if the header has no scenario time
 * @param created the creation time of the model, or {@code null} if the header has no creation time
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
