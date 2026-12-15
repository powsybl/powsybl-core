/**
 * Copyright (c) 2026, SuperGrid Institute (https://www.supergrid-institute.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.iidm.network.tck;

import com.powsybl.commons.PowsyblException;
import com.powsybl.iidm.network.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @author Baptiste Perreyon {@literal <baptiste.perreyon at supergrid-institute.com>}
 */
public abstract class AbstractDcStationTest {

    private static final String STATION_NAME = "name";

    private Network network;

    /**
     * Check that a DC station contains the expected DC equipment.
     *
     * @param station                            The DC station tested.
     * @param expectedDcNodeIds                  The list of DC node ids expected to be in the DC station.
     * @param expectedDcSwitchIds                The list of DC switch ids expected to be in the DC station.
     * @param expectedVoltageSourceConverterIds  The list of voltage source converter ids expected to be in the DC station.
     * @param expectedLineCommutatedConverterIds The list of line commutated converter ids expected to be in the DC station.
     * @param expectedDcGroundIds                The list of DC ground ids expected to be in the DC station.
     */
    private static void checkElements(DcStation station, List<String> expectedDcNodeIds, List<String> expectedDcSwitchIds, List<String> expectedVoltageSourceConverterIds,
                                        List<String> expectedLineCommutatedConverterIds, List<String> expectedDcGroundIds) {
        assertEquals(expectedDcNodeIds, asSortedIds(station.getDcNodeStream()));
        assertEquals(expectedDcNodeIds, asSortedIds(station.getDcNodes()));
        assertEquals(expectedDcSwitchIds, asSortedIds(station.getDcSwitchStream()));
        assertEquals(expectedDcSwitchIds, asSortedIds(station.getDcSwitches()));
        assertEquals(expectedVoltageSourceConverterIds, asSortedIds(station.getVoltageSourceConverterStream()));
        assertEquals(expectedVoltageSourceConverterIds, asSortedIds(station.getVoltageSourceConverters()));
        assertEquals(expectedLineCommutatedConverterIds, asSortedIds(station.getLineCommutatedConverterStream()));
        assertEquals(expectedLineCommutatedConverterIds, asSortedIds(station.getLineCommutatedConverters()));
        assertEquals(expectedDcGroundIds, asSortedIds(station.getDcGroundStream()));
        assertEquals(expectedDcGroundIds, asSortedIds(station.getDcGrounds()));
    }

    /**
     * Sort an iterable of Identifiable and return it as a list.
     */
    private static <T extends Identifiable<T>> List<String> asSortedIds(Iterable<T> iterable) {
        return asSortedIds(StreamSupport.stream(iterable.spliterator(), false));
    }

    /**
     * Sort a stream of Identifiable and return it as a list.
     */
    private static <T extends Identifiable<T>> List<String> asSortedIds(Stream<T> stream) {
        return stream.map(Identifiable::getId).sorted().toList();
    }

    @BeforeEach
    public void initNetwork() {
        network = Network.create("test", "test");
    }

    @Test
    public void testBase() {
        DcStation station = network.newDcStation()
            .setId("dcStation")
            .setName(STATION_NAME)
            .add();

        assertSame(IdentifiableType.DC_STATION, station.getType());
        assertEquals("dcStation", station.getId());
        assertEquals(STATION_NAME, station.getOptionalName().orElse(null));
        assertEquals(STATION_NAME, station.getNameOrId());
        assertEquals(ContainerType.DC_STATION, station.getContainerType());

        // Check that the station is created empty
        checkElements(station, List.of(), List.of(), List.of(), List.of(), List.of());
    }

    @Test
    public void testDuplicateIdIsForbidden() {
        String duplicateId = "duplicateId";
        network.newDcStation()
            .setId(duplicateId)
            .setName(STATION_NAME)
            .add();

        DcStationAdder adder = network.newDcStation()
            .setId(duplicateId)
            .setName(STATION_NAME);
        PowsyblException e = assertThrows(PowsyblException.class, adder::add);
        assertTrue(e.getMessage().contains("with the id 'duplicateId'"));
    }

    @Test
    public void testRemoveFailsBecauseOfADcLine() {
        // Create a network with two DC stations connected via a DC line
        DcStation dcStation1 = network.newDcStation().setId("dcStation1").add();
        dcStation1.newDcNode().setId("dcNode1").setNominalV(500).add();

        DcStation dcStation2 = network.newDcStation().setId("dcStation2").add();
        dcStation2.newDcNode().setId("dcNode2").setNominalV(500).add();

        network.newDcLine()
            .setId("dcLine1")
            .setDcNode1("dcNode1")
            .setDcNode2("dcNode2")
            .setR(0.1)
            .add();

        // Try to remove dcStation1 fails because it is still connected to dcStation2 via dc_line1
        PowsyblException e = assertThrows(PowsyblException.class, dcStation1::remove);
        assertEquals("The DC station dcStation1 is still connected to another DC station", e.getMessage());
    }

    @Test
    public void testRemoveFailsBecauseOfADcSwitch() {
        // Create a network with two DC stations connected via a DC switch
        DcStation dcStation1 = network.newDcStation().setId("dcStation1").add();
        dcStation1.newDcNode().setId("dcNode1").setNominalV(500).add();

        DcStation dcStation2 = network.newDcStation().setId("dcStation2").add();
        dcStation2.newDcNode().setId("dcNode2").setNominalV(500).add();

        network.newDcSwitch()
            .setId("dcSwitch1")
            .setDcNode1("dcNode1")
            .setDcNode2("dcNode2")
            .setKind(DcSwitchKind.BREAKER)
            .setOpen(true)
            .add();

        // Try to remove dcStation1 fails because it is still connected to dcStation2 via dcSwitch1
        PowsyblException e = assertThrows(PowsyblException.class, dcStation1::remove);
        assertEquals("The DC station dcStation1 is still connected to another DC station", e.getMessage());
    }

    @Test
    public void testRemoveFailsBecauseOfAConverter() {
        // Create a network with one DC station connected to a voltage level
        DcStation dcStation = network.newDcStation().setId("dcStation").add();
        dcStation.newDcNode().setId("dcNode1").setNominalV(500).add();
        dcStation.newDcNode().setId("dcNode2").setNominalV(500).add();

        VoltageLevel vl1 = network.newVoltageLevel()
            .setId("VL1")
            .setNominalV(380)
            .setTopologyKind(TopologyKind.BUS_BREAKER)
            .add();
        vl1.getBusBreakerView()
            .newBus()
            .setId("b1")
            .add();
        vl1.newVoltageSourceConverter()
            .setId("VSC")
            .setBus1("b1")
            .setDcNode1("dcNode1")
            .setDcNode2("dcNode2")
            .setControlMode(AcDcConverter.ControlMode.P_PCC)
            .setTargetP(0)
            .setLocalTargetQ(0)
            .add();

        // Try to remove dcStation1 fails because it is still connected to voltage level VL1 via the VSC
        PowsyblException e = assertThrows(PowsyblException.class, dcStation::remove);
        assertEquals("The DC station dcStation is still connected to a voltage level", e.getMessage());

    }

    @Test
    public void testRemoveSucceeds() {
        // Create a network with one DC station
        DcStation dcStation = network.newDcStation().setId("dcStation").add();
        dcStation.newDcNode().setId("dcNode1").setNominalV(500).add();
        dcStation.newDcNode().setId("dcNode2").setNominalV(500).add();

        network.newDcSwitch()
            .setId("dcSwitch1")
            .setDcNode1("dcNode1")
            .setDcNode2("dcNode2")
            .setKind(DcSwitchKind.BREAKER)
            .setOpen(true)
            .add();

        network.newDcSwitch()
            .setId("dcSwitch2")
            .setDcNode1("dcNode1")
            .setDcNode2("dcNode2")
            .setKind(DcSwitchKind.BREAKER)
            .setOpen(true)
            .add();

        // Removal succeeds
        dcStation.remove();
        PowsyblException e = assertThrows(PowsyblException.class, dcStation::getNetwork);
        assertEquals("Cannot access network of removed DC station dcStation", e.getMessage());

        // Elements that were the DC station are no longer accessible
        assertNull(network.getDcNode("dcNode1"));
        assertNull(network.getDcNode("dcNode2"));
        assertNull(network.getDcSwitch("dcSwitch1"));
        assertNull(network.getDcSwitch("dcSwitch2"));
    }

    @Test
    public void testRemoveEdgeCase() {
        // Test that calling DcNode.remove() removes it from the DC station
        // Create a network with one DC station
        DcStation dcStation = network.newDcStation().setId("dcStation").add();
        DcNode dcNode1 = dcStation.newDcNode().setId("dcNode1").setNominalV(500).add();
        DcNode dcNode2 = dcStation.newDcNode().setId("dcNode2").setNominalV(500).add();

        assertEquals(List.of(dcNode1, dcNode2), dcStation.getDcNodeStream().toList());
        // Remove the first DC node and check that the station still has the other DC node
        dcNode1.remove();
        assertEquals(List.of(dcNode2), dcStation.getDcNodeStream().toList());
    }

    @Test
    public void testGettingElementInsideTheStation() {
        DcStation station = network.newDcStation()
            .setId("dcStation")
            .add();

        // Create 3 DC nodes, two AC-DC converter, a DC switch, and a DC ground
        DcNode dcNode1 = station.newDcNode()
            .setId("dcNode1")
            .setNominalV(500)
            .add();
        DcNode dcNode2 = station.newDcNode()
            .setId("dcNode2")
            .setNominalV(500)
            .add();
        DcNode dcNode3 = station.newDcNode()
            .setId("dcNode3")
            .setNominalV(500)
            .add();

        VoltageLevel vl1 = network.newVoltageLevel()
            .setId("VL1")
            .setNominalV(380)
            .setTopologyKind(TopologyKind.BUS_BREAKER)
            .add();
        vl1.getBusBreakerView()
            .newBus()
            .setId("b1")
            .add();
        VoltageSourceConverter vsc = vl1.newVoltageSourceConverter()
            .setId("VSC")
            .setBus1("b1")
            .setDcNode1("dcNode1")
            .setDcNode2("dcNode2")
            .setControlMode(AcDcConverter.ControlMode.P_PCC)
            .setTargetP(0)
            .setLocalTargetQ(0)
            .add();
        LineCommutatedConverter lcc = vl1.newLineCommutatedConverter()
            .setId("LCC")
            .setBus1("b1")
            .setDcNode1("dcNode1")
            .setDcNode2("dcNode2")
            .setControlMode(AcDcConverter.ControlMode.P_PCC)
            .setTargetP(0)
            .add();
        DcSwitch dcSwitch = network.newDcSwitch()
            .setId("dcSwitch")
            .setDcNode1("dcNode1")
            .setDcNode2("dcNode3")
            .setKind(DcSwitchKind.BREAKER)
            .setOpen(false)
            .add();
        DcGround dcGround = network.newDcGround()
            .setId("ground")
            .setDcNode("dcNode2")
            .add();

        // Test getters
        List<String> expectedDcNodeIds = List.of(dcNode1.getId(), dcNode2.getId(), dcNode3.getId());
        List<String> expectedDcSwitchIds = List.of(dcSwitch.getId());
        List<String> expectedVoltageSourceConverterIds = List.of(vsc.getId());
        List<String> expectedLineCommutatedConverterIds = List.of(lcc.getId());
        List<String> expectedDcGroundIds = List.of(dcGround.getId());

        checkElements(station, expectedDcNodeIds, expectedDcSwitchIds, expectedVoltageSourceConverterIds, expectedLineCommutatedConverterIds, expectedDcGroundIds);
    }

    @Test
    public void testGettingElementOutsideTheStation() {
        DcStation station1 = network.newDcStation()
            .setId("dcStation1")
            .add();
        DcStation station2 = network.newDcStation()
            .setId("dcStation2")
            .add();

        // Create 3 DC nodes, a DC switch, two AC-DC converter and a DC ground
        DcNode dcNode1 = station1.newDcNode() // In the station
            .setId("dcNode1")
            .setNominalV(500)
            .add();
        DcNode dcNode2 = station2.newDcNode() // In another station
            .setId("dcNode2")
            .setNominalV(500)
            .add();
        DcNode dcNode3 = network.newDcNode() // In no station
            .setId("dcNode3")
            .setNominalV(500)
            .add();

        VoltageLevel vl1 = network.newVoltageLevel()
            .setId("VL1")
            .setNominalV(380)
            .setTopologyKind(TopologyKind.BUS_BREAKER)
            .add();
        vl1.getBusBreakerView()
            .newBus()
            .setId("b1")
            .add();
        for (String outsideDcNodeId : List.of(dcNode2.getId(), dcNode3.getId())) {
            vl1.newVoltageSourceConverter()
                .setId("VSC_with_" + outsideDcNodeId)
                .setBus1("b1")
                .setDcNode1("dcNode1")
                .setDcNode2(outsideDcNodeId)
                .setControlMode(AcDcConverter.ControlMode.P_PCC)
                .setTargetP(0)
                .setLocalTargetQ(0)
                .add();
            vl1.newLineCommutatedConverter()
                .setId("LCC_with_" + outsideDcNodeId)
                .setBus1("b1")
                .setDcNode1("dcNode1")
                .setDcNode2(outsideDcNodeId)
                .setControlMode(AcDcConverter.ControlMode.P_PCC)
                .setTargetP(0)
                .add();
            network.newDcSwitch()
                .setId("dcSwitch_with_" + outsideDcNodeId)
                .setDcNode1("dcNode1")
                .setDcNode2(outsideDcNodeId)
                .setKind(DcSwitchKind.BREAKER)
                .setOpen(false)
                .add();

            // Test getters. Only dcNode1 should be in the DC station
            checkElements(station1, List.of(dcNode1.getId()), List.of(), List.of(), List.of(), List.of());
        }
    }
}
