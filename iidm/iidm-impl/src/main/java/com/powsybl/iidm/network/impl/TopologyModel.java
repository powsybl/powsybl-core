/**
 * Copyright (c) 2024, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.iidm.network.impl;

import com.powsybl.iidm.network.Terminal;

import java.util.Set;
import java.util.function.Predicate;

/**
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
interface TopologyModel {

    void invalidateCache(boolean exceptBusBreakerView);

    void invalidateCache();

    /**
     * Attach the terminal for all the variants
     */
    void attach(TerminalExt terminal, boolean test);

    /**
     * Attach the terminal only for the current variant
     */
    void attachInCurrentVariant(TerminalExt terminal, boolean test);

    /**
     * Detach the terminal for all the variant
     */
    void detach(TerminalExt terminal);

    /**
     * Detach the terminal only for the current variant
     */
    void detachInCurrentVariant(TerminalExt terminal);

    boolean connect(TerminalExt terminal, Predicate<? super SwitchImpl> isTypeSwitchToOperate);

    boolean disconnect(TerminalExt terminal, Predicate<? super SwitchImpl> isSwitchOpenable);

    /**
     * Dry run of {@link #connect(TerminalExt, Predicate)}: the switches which would be closed are added to the set
     */
    boolean getConnectingSwitches(Terminal terminal, Predicate<? super SwitchImpl> isSwitchOperable, Set<SwitchImpl> switchForConnection);

    /**
     * Dry run of {@link #disconnect(TerminalExt, Predicate)}: the switches which would be opened are added to the set
     */
    boolean getDisconnectingSwitches(Terminal terminal, Predicate<? super SwitchImpl> isSwitchOpenable, Set<SwitchImpl> switchForDisconnection);

    default void updateBusId(String id, String newId) {
    }

    default void updateSwitchId(String id, String newId) {
    }
}
