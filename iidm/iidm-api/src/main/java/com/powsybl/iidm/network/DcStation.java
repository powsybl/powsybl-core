/**
 * Copyright (c) 2026, SuperGrid Institute (https://www.supergrid-institute.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.iidm.network;

import java.util.stream.Stream;

/**
 * A DC station is a collection of DC nodes located at the same geographical site.
 * <p>It is composed of several DC nodes, and is associated to the DC switches and AC-DC converters that connects them. A station with AC-DC converters represents a converter station, that allows to
 * connect to an AC grid, while a station with DC switches only represents a switching station.
 * <p>To create a DC station, see {@link DcStationAdder}
 *
 * @author Baptiste Perreyon {@literal <baptiste.perreyon at supergrid-institute.com>}
 * @see DcNode
 * @see DcSwitch
 * @see AcDcConverter
 * @see DcStationAdder
 */
public interface DcStation extends Container<DcStation> {

    /**
     * Get a builder to create a new DC node in the DC station.
     */
    DcNodeAdder newDcNode();

    /**
     * Get the DC nodes of the DC station.
     */
    Iterable<DcNode> getDcNodes();

    /**
     * Get the DC nodes of the DC station.
     */
    Stream<DcNode> getDcNodeStream();

    /**
     * Get the DC switches of the DC station.
     * A DC switch is considered to be part of a given DC station if its two DC nodes are in that DC station.
     */
    Iterable<DcSwitch> getDcSwitches();

    /**
     * Get the DC switches of the DC station.
     * A DC switch is considered to be part of a given DC station if its two DC nodes are in that DC station.
     */
    Stream<DcSwitch> getDcSwitchStream();

    /**
     * Get the AC-DC voltage source converters of the DC station.
     * A voltage source converter is considered to be part of a given DC station if its two DC nodes are in that DC station.
     */
    Iterable<VoltageSourceConverter> getVoltageSourceConverters();

    /**
     * Get the AC-DC voltage source converters of the DC station.
     * A voltage source converter is considered to be part of a given DC station if its two DC nodes are in that DC station.
     */
    Stream<VoltageSourceConverter> getVoltageSourceConverterStream();

    /**
     * Get the AC-DC line commutated converters of the DC station.
     * A line commutated converter is considered to be part of a given DC station if its two DC nodes are in that DC station.
     */
    Iterable<LineCommutatedConverter> getLineCommutatedConverters();

    /**
     * Get the AC-DC line commutated converters of the DC station.
     * A line commutated converter is considered to be part of a given DC station if its two DC nodes are in that DC station.
     */
    Stream<LineCommutatedConverter> getLineCommutatedConverterStream();

    /**
     * Get the DC grounds of the DC station.
     * A DC ground is considered to be part of a given DC station if its DC node is in that DC station.
     */
    Iterable<DcGround> getDcGrounds();

    /**
     * Get the DC grounds of the DC station.
     * A DC ground is considered to be part of a given DC station if its DC node is in that DC station.
     */
    Stream<DcGround> getDcGroundStream();

    /**
     * Remove this DC station from the network.
     */
    default void remove() {
        throw new UnsupportedOperationException("Not implemented");
    }

    @Override
    default IdentifiableType getType() {
        return IdentifiableType.DC_STATION;
    }

}
