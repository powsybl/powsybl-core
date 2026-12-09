/**
 * Copyright (c) 2026, SuperGrid Institute (https://www.supergrid-institute.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.iidm.network;

/**
 * To create a DC station, from a <code>Network</code> instance call the {@link Network#newDcStation()} method to get a DC station builder instance.
 * <p>
 * Example:
 * <pre>
 *    Network n = ...
 *    DcStation s = n.newDcStation()
 *            .setId("s1")
 *            ...
 *        .add();
 * </pre>
 *
 * @author Baptiste Perreyon {@literal <baptiste.perreyon at supergrid-institute.com>}
 * @see DcStation
 * @see Network
 */
public interface DcStationAdder extends IdentifiableAdder<DcStation, DcStationAdder> {

    @Override
    DcStation add();
}
