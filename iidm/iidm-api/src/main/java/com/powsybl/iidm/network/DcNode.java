/**
 * Copyright (c) 2025, Coreso SA (https://www.coreso.eu/) and TSCNET Services GmbH (https://www.tscnet.eu/)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.iidm.network;

import java.util.Optional;

/**
 * DC nodes are points where DC terminals of DC conducting equipment are connected together with zero impedance.
 *
 * <p> To create a DcNode, see {@link DcNodeAdder}
 *
 * <p>
 *  Characteristics
 * </p>
 *
 * <table style="border: 1px solid black; border-collapse: collapse">
 *     <thead>
 *         <tr>
 *             <th style="border: 1px solid black">Attribute</th>
 *             <th style="border: 1px solid black">Type</th>
 *             <th style="border: 1px solid black">Unit</th>
 *             <th style="border: 1px solid black">Required</th>
 *             <th style="border: 1px solid black">Default value</th>
 *             <th style="border: 1px solid black">Description</th>
 *         </tr>
 *     </thead>
 *     <tbody>
 *         <tr>
 *             <td style="border: 1px solid black">Id</td>
 *             <td style="border: 1px solid black">String</td>
 *             <td style="border: 1px solid black"> - </td>
 *             <td style="border: 1px solid black">yes</td>
 *             <td style="border: 1px solid black"> - </td>
 *             <td style="border: 1px solid black">Unique identifier of the DcNode</td>
 *         </tr>
 *         <tr>
 *             <td style="border: 1px solid black">Name</td>
 *             <td style="border: 1px solid black">String</td>
 *             <td style="border: 1px solid black">-</td>
 *             <td style="border: 1px solid black">no</td>
 *             <td style="border: 1px solid black"> - </td>
 *             <td style="border: 1px solid black">Human-readable name of the DcNode</td>
 *         </tr>
 *         <tr>
 *             <td style="border: 1px solid black">NominalV</td>
 *             <td style="border: 1px solid black">double</td>
 *             <td style="border: 1px solid black">kV</td>
 *             <td style="border: 1px solid black">yes</td>
 *             <td style="border: 1px solid black"> - </td>
 *             <td style="border: 1px solid black">The nominal voltage, always positive</td>
 *         </tr>
 *         <tr>
 *             <td style="border: 1px solid black">LowVoltageLimit</td>
 *             <td style="border: 1px solid black">double</td>
 *             <td style="border: 1px solid black">kV</td>
 *             <td style="border: 1px solid black">no</td>
 *             <td style="border: 1px solid black"> - </td>
 *             <td style="border: 1px solid black">The low voltage limit</td>
 *         </tr>
 *         <tr>
 *             <td style="border: 1px solid black">HighVoltageLimit</td>
 *             <td style="border: 1px solid black">double</td>
 *             <td style="border: 1px solid black">kV</td>
 *             <td style="border: 1px solid black">no</td>
 *             <td style="border: 1px solid black"> - </td>
 *             <td style="border: 1px solid black">The high voltage limit</td>
 *         </tr>
 *     </tbody>
 * </table>
 *
 * <p>
 * The voltage limits bound the magnitude of the voltage returned by {@link #getV()}. The DC Node is within its
 * limits when {@code LowVoltageLimit < |V| < HighVoltageLimit}, an undefined
 * limit imposing no bound. The limits must be positive, zero or NaN (undefined), and
 * {@code LowVoltageLimit <= HighVoltageLimit}.
 * </p>
 *
 * @author Damien Jeandemange {@literal <damien.jeandemange at artelys.com>}
 */
public interface DcNode extends Identifiable<DcNode>, DcTopologyVisitable {

    @Override
    default IdentifiableType getType() {
        return IdentifiableType.DC_NODE;
    }

    /**
     * @return the nominal voltage in kV.
     */
    double getNominalV();

    /**
     * @param nominalV new nominal voltage in kV.
     * @return self for method chaining
     */
    DcNode setNominalV(double nominalV);

    /**
     * Get the low voltage limit in kV. The limit bounds the magnitude of the voltage {@link #getV()}
     * and is positive, zero or NaN (undefined).
     *
     * @return the low voltage limit or NaN if undefined
     */
    double getLowVoltageLimit();

    /**
     * Set the low voltage limit in kV. The limit bounds the magnitude of the voltage {@link #getV()}.
     * It must be positive, zero or NaN (undefined), and less than or equal to highVoltageLimit if they are both defined.
     *
     * @param lowVoltageLimit new low voltage limit in kV
     * @return self for method chaining
     */
    DcNode setLowVoltageLimit(double lowVoltageLimit);

    /**
     * Get the high voltage limit in kV. The limit bounds the magnitude of the voltage {@link #getV()}
     * and is positive, zero or NaN (undefined).
     *
     * @return the high voltage limit or NaN if undefined
     */
    double getHighVoltageLimit();

    /**
     * Set the high voltage limit in kV. The limit bounds the magnitude of the voltage {@link #getV()}.
     * It must be positive, zero or NaN (undefined), and greater than or equal to lowVoltageLimit if they are both defined.
     *
     * @param highVoltageLimit new high voltage limit in kV
     * @return self for method chaining
     */
    DcNode setHighVoltageLimit(double highVoltageLimit);

    /**
     * Get the voltage of the DC node in kV.
     */
    double getV();

    /**
     * Set the voltage of the DC node in kV.
     * @return self for method chaining
     */
    DcNode setV(double v);

    /**
     * Get the DcBus the DcNode is part of.
     */
    DcBus getDcBus();

    /**
     * Get the DcStation the DcNode is part of. Empty if the DC node does not belong to any DcStation
     */
    Optional<DcStation> getDcStation();

    /**
     * Get the DcStation the DcNode is part of. Null if the DC node does not belong to any DcStation
     */
    default DcStation getNullableDcStation() {
        return getDcStation().orElse(null);
    }

    /**
     * remove the DcNode from the network
     */
    void remove();
}
