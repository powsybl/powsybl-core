/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.conversion.export;

import com.powsybl.commons.PowsyblException;
import com.powsybl.iidm.network.*;
import com.powsybl.iidm.network.events.ExtensionCreationNetworkEvent;
import com.powsybl.iidm.network.events.ExtensionUpdateNetworkEvent;
import com.powsybl.iidm.network.events.NetworkEvent;
import com.powsybl.iidm.network.events.UpdateNetworkEvent;
import com.powsybl.iidm.network.regulation.RegulationMode;
import com.powsybl.iidm.network.test.EurostagTutorialExample1Factory;
import com.powsybl.iidm.network.test.HvdcTestNetwork;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
class SshOldValuesTest {

    private static List<NetworkEvent> record(Network network, Consumer<Network> change) {
        NetworkEventRecorder recorder = new NetworkEventRecorder();
        network.addListener(recorder);
        change.accept(network);
        network.removeListener(recorder);
        return recorder.getEvents();
    }

    // A changed attribute has the old value of its first event, and an attribute with no event has its live value
    @Test
    void oldValueOfTheFirstEvent() {
        Network network = EurostagTutorialExample1Factory.create();
        Generator generator = network.getGenerator("GEN");
        double targetP = generator.getTargetP();
        SshOldValues oldValues = SshOldValues.of(network, record(network, n -> {
            generator.setTargetP(targetP + 10);
            generator.setTargetP(targetP + 20);
        }));

        assertTrue(oldValues.isChanged(generator, "targetP"));
        assertEquals(targetP, oldValues.getDouble(generator, "targetP", generator.getTargetP()), 0.0);
        assertFalse(oldValues.isChanged(generator, "localTargetQ"));
        assertEquals(12.0, oldValues.getDouble(generator, "localTargetQ", 12.0), 0.0);
    }

    // The old values of an enum, an integer, a boolean and a float keep their type
    @Test
    void oldValuesOfEachType() {
        Network network = HvdcTestNetwork.createLcc();
        HvdcLine line = network.getHvdcLine("L");
        LccConverterStation station = network.getLccConverterStation("C1");
        HvdcLine.ConvertersMode convertersMode = line.getConvertersMode();
        float powerFactor = station.getPowerFactor();
        ShuntCompensator shunt = network.getShuntCompensator("C1_Filter1");
        int sectionCount = shunt.getSectionCount();
        boolean connected = shunt.getTerminal().isConnected();
        SshOldValues oldValues = SshOldValues.of(network, record(network, n -> {
            line.setConvertersMode(HvdcLine.ConvertersMode.SIDE_1_INVERTER_SIDE_2_RECTIFIER == convertersMode
                ? HvdcLine.ConvertersMode.SIDE_1_RECTIFIER_SIDE_2_INVERTER : HvdcLine.ConvertersMode.SIDE_1_INVERTER_SIDE_2_RECTIFIER);
            station.setPowerFactor(0.2f);
            shunt.setSectionCount(0);
            shunt.getTerminal().disconnect();
        }));

        assertEquals(convertersMode, oldValues.getObject(line, "convertersMode", HvdcLine.ConvertersMode.class, line.getConvertersMode()));
        assertEquals(powerFactor, oldValues.getFloat(station, "powerFactor", station.getPowerFactor()), 0.0f);
        assertEquals(sectionCount, oldValues.getInt(shunt, "sectionCount", shunt.getSectionCount()));
        assertEquals(connected, oldValues.getBoolean(shunt, "connected", shunt.getTerminal().isConnected()));
    }

    // The events of another variant are not used, and the events with no variant are used
    @Test
    void eventsOfTheWorkingVariantAndWithNoVariant() {
        Network network = EurostagTutorialExample1Factory.create();
        Generator generator = network.getGenerator("GEN");
        List<NetworkEvent> events = List.of(
            new UpdateNetworkEvent("GEN", "targetP", "other", 1.0, 2.0),
            new UpdateNetworkEvent("GEN", "minP", null, 3.0, 4.0),
            new UpdateNetworkEvent("GEN", "localTargetV", network.getVariantManager().getWorkingVariantId(), 5.0, 6.0));
        SshOldValues oldValues = SshOldValues.of(network, events);

        assertFalse(oldValues.isChanged(generator, "targetP"));
        assertEquals(3.0, oldValues.getDouble(generator, "minP", generator.getMinP()), 0.0);
        assertEquals(5.0, oldValues.getDouble(generator, "localTargetV", generator.getLocalTargetV()), 0.0);
    }

    @Test
    void oldValueOfAVoltageRegulation() {
        Network network = EurostagTutorialExample1Factory.create();
        Generator generator = network.getGenerator("GEN");
        SshOldValues oldValues = SshOldValues.of(network, List.of(
            new UpdateNetworkEvent("GEN", "VoltageRegulation.RegulationMode", null, RegulationMode.REACTIVE_POWER, RegulationMode.VOLTAGE)));

        assertEquals(RegulationMode.REACTIVE_POWER,
            oldValues.getObject(generator, "VoltageRegulation.RegulationMode", RegulationMode.class, RegulationMode.VOLTAGE));
    }

    // An old value of another type, or a null old value, is unknown: the change is then unsupported
    @Test
    void unknownOldValues() {
        Network network = EurostagTutorialExample1Factory.create();
        Generator generator = network.getGenerator("GEN");
        SshOldValues oldValues = SshOldValues.of(network, List.of(
            new UpdateNetworkEvent("GEN", "targetP", null, "text", 1.0),
            new UpdateNetworkEvent("GEN", "VoltageRegulation.isRegulating", null, null, true)));
        double targetP = generator.getTargetP();
        PowsyblException e = assertThrows(SshOldValues.UnknownOldValueException.class, () -> oldValues.getDouble(generator, "targetP", targetP));
        assertEquals("The old value of targetP of GEN is not a Number: text", e.getMessage());
        e = assertThrows(SshOldValues.UnknownOldValueException.class, () -> oldValues.getBoolean(generator, "VoltageRegulation.isRegulating", true));
        assertEquals("The old value of VoltageRegulation.isRegulating of GEN is not a Boolean: null", e.getMessage());
    }

    // An extension that the changes created did not exist before them
    @Test
    void createdExtension() {
        Network network = EurostagTutorialExample1Factory.create();
        Generator generator = network.getGenerator("GEN");
        SshOldValues oldValues = SshOldValues.of(network, List.of(
            new ExtensionCreationNetworkEvent("GEN", "referencePriorities"),
            new ExtensionUpdateNetworkEvent("GEN", "activePowerControl", "participationFactor", null, 0.5, 0.8)));

        assertTrue(oldValues.isExtensionCreated(generator, "referencePriorities"));
        assertFalse(oldValues.isExtensionCreated(generator, "activePowerControl"));
        assertEquals(0, oldValues.getExtensionInt(generator, "referencePriorities", "referencePriority", 0, 2));
        assertEquals(0.5, oldValues.getExtensionDouble(generator, "activePowerControl", "participationFactor", 0.8), 0.0);
        assertFalse(SshOldValues.NONE.isExtensionCreated(generator, "referencePriorities"));
        assertEquals(2, SshOldValues.NONE.getExtensionInt(generator, "referencePriorities", "referencePriority", 0, 2));
    }
}
