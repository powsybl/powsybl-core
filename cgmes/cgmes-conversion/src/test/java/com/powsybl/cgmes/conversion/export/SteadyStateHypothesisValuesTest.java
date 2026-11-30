/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.conversion.export;

import com.powsybl.cgmes.model.statement.CgmesObject;
import com.powsybl.cgmes.model.statement.CgmesProperty;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.ShuntCompensator;
import com.powsybl.iidm.network.Switch;
import com.powsybl.iidm.network.test.FourSubstationsNodeBreakerFactory;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static com.powsybl.cgmes.conversion.Conversion.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The SSH calculations from values give the same results as the SSH export, for the cases that no other test covers.
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
class SteadyStateHypothesisValuesTest {

    @Test
    void equivalentShuntOutOfService() {
        assertTrue(CgmesExportUtil.isEquivalentShuntOutOfService(true, 0));
        assertFalse(CgmesExportUtil.isEquivalentShuntOutOfService(true, 1));
        assertFalse(CgmesExportUtil.isEquivalentShuntOutOfService(false, 0));
    }

    // The SSH writes the terminal of an equivalent shunt with no section in service as disconnected
    @Test
    void equivalentShuntWithZeroSectionCountHasADisconnectedTerminal() {
        Network network = FourSubstationsNodeBreakerFactory.create();
        ShuntCompensator shunt = network.getShuntCompensator("SHUNT");
        shunt.setProperty(PROPERTY_IS_EQUIVALENT_SHUNT, "true");
        CgmesExportContext context = new CgmesExportContext(network);
        String terminalId = CgmesExportUtil.getTerminalId(shunt.getTerminal(), context);

        assertEquals("true", connected(exportObjects(network, context), terminalId));

        shunt.setSectionCount(0);
        assertEquals("false", connected(exportObjects(network, context), terminalId));
    }

    // A switch imported from an ACLineSegment has no SSH Switch object, and its terminals are connected only if it is closed
    @Test
    void switchImportedFromAcLineSegmentWritesItsStateInItsTerminals() {
        Network network = FourSubstationsNodeBreakerFactory.create();
        Switch sw = network.getSwitch("S1VL2_LD2_BREAKER");
        sw.setProperty(PROPERTY_CGMES_ORIGINAL_CLASS, "ACLineSegment");
        CgmesExportContext context = new CgmesExportContext(network);
        String switchId = context.getNamingStrategy().getCgmesId(sw);
        String terminal1Id = context.getNamingStrategy().getCgmesIdFromAlias(sw, ALIAS_TERMINAL1);
        String terminal2Id = context.getNamingStrategy().getCgmesIdFromAlias(sw, ALIAS_TERMINAL2);

        sw.setOpen(false);
        List<CgmesObject> closed = exportObjects(network, context);
        assertTrue(closed.stream().noneMatch(o -> o.subject().equals(switchId)));
        assertEquals("true", connected(closed, terminal1Id));
        assertEquals("true", connected(closed, terminal2Id));

        sw.setOpen(true);
        List<CgmesObject> open = exportObjects(network, context);
        assertEquals("false", connected(open, terminal1Id));
        assertEquals("false", connected(open, terminal2Id));
    }

    private static List<CgmesObject> exportObjects(Network network, CgmesExportContext context) {
        List<CgmesObject> objects = new ArrayList<>();
        SteadyStateHypothesisExport.export(network, objects::add, context);
        return objects;
    }

    private static String connected(List<CgmesObject> objects, String terminalId) {
        return objects.stream()
            .filter(o -> o.subject().equals(terminalId))
            .flatMap(o -> o.properties().stream())
            .filter(p -> p.predicate().endsWith("connected"))
            .map(CgmesProperty::object)
            .findFirst()
            .orElseThrow(() -> new AssertionError("No terminal " + terminalId));
    }
}
