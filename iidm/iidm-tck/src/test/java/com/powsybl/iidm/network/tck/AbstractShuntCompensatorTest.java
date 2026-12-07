/**
 * Copyright (c) 2017, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.iidm.network.tck;

import com.powsybl.commons.PowsyblException;
import com.powsybl.iidm.network.*;
import com.powsybl.iidm.network.regulation.RegulationMode;
import com.powsybl.iidm.network.regulation.VoltageRegulation;
import com.powsybl.iidm.network.regulation.VoltageRegulationBuilder;
import com.powsybl.iidm.network.test.EurostagTutorialExample1Factory;
import com.powsybl.iidm.network.test.NoEquipmentNetworkFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.OptionalInt;

import static org.junit.jupiter.api.Assertions.*;

public abstract class AbstractShuntCompensatorTest {

    interface FooModel extends ShuntCompensatorModel {
    }

    private static final String INVALID = "invalid";

    private static final String SHUNT = "shunt";

    private static final String TEST_MULTI_VARIANT = "testMultiVariant";

    private Network network;
    private VoltageLevel voltageLevel;
    private Terminal terminal;

    @BeforeEach
    public void setUp() {
        network = NoEquipmentNetworkFactory.create();
        network.getVoltageLevel("vl2").newLoad()
                .setId("load")
                .setBus("busB")
                .setConnectableBus("busB")
                .setP0(0)
                .setQ0(0)
                .add();
        terminal = network.getLoad("load").getTerminal();
        voltageLevel = network.getVoltageLevel("vl1");
    }

    @Test
    public void baseLinearShuntTest() {
        // adder
        ShuntCompensatorAdder adder = createShuntAdder(SHUNT, "shuntName", 6, terminal, true, 200, 10);
        adder.newLinearModel()
                .setBPerSection(5.0)
                .setGPerSection(4.0)
                .setMaximumSectionCount(10)
                .add();
        ShuntCompensator shuntCompensator = adder.add();

        assertEquals(IdentifiableType.SHUNT_COMPENSATOR, shuntCompensator.getType());
        assertEquals("shuntName", shuntCompensator.getOptionalName().orElse(null));
        assertEquals(SHUNT, shuntCompensator.getId());
        assertEquals(6, shuntCompensator.getSectionCount());
        assertNull(shuntCompensator.getSolvedSectionCount());
        assertEquals(10, shuntCompensator.getMaximumSectionCount());
        assertEquals(30.0, shuntCompensator.getB(), 0.0);
        assertEquals(24.0, shuntCompensator.getG(), 0.0);
        assertEquals(0.0, shuntCompensator.getB(0), 0.0);
        assertEquals(30.0, shuntCompensator.getB(6), 0.0);
        assertEquals(0.0, shuntCompensator.getG(0), 0.0);
        assertEquals(24.0, shuntCompensator.getG(6), 0.0);
        assertSame(terminal, shuntCompensator.getRegulatingTerminal());
        assertTrue(shuntCompensator.isRegulatingWithMode(RegulationMode.VOLTAGE));
        assertEquals(200, shuntCompensator.getRegulatingTargetV(), 0.0);
        assertEquals(10, shuntCompensator.getVoltageRegulation().getTargetDeadband(), 0.0);
        assertEquals(ShuntCompensatorModelType.LINEAR, shuntCompensator.getModelType());
        ShuntCompensatorLinearModel shuntLinearModel = shuntCompensator.getModel(ShuntCompensatorLinearModel.class);
        assertEquals(5.0, shuntLinearModel.getBPerSection(), 0.0);
        assertEquals(4.0, shuntLinearModel.getGPerSection(), 0.0);
        assertFalse(shuntCompensator.isEquivalent());
        shuntCompensator.setEquivalent(true);
        assertTrue(shuntCompensator.isEquivalent());

        // try get incorrect shunt model
        try {
            shuntCompensator.getModel(FooModel.class);
            fail();
        } catch (ValidationException ignored) {
            // ignore
        }

        // currentSectionCount
        try {
            shuntCompensator.setSectionCount(-1);
            fail();
        } catch (ValidationException ignored) {
            // ignore
        }
        try {
            // max = 10, current could not be 20
            shuntCompensator.setSectionCount(20);
            fail();
        } catch (ValidationException ignored) {
            // ignore
        }
        shuntCompensator.setSectionCount(6);
        assertEquals(6, shuntCompensator.getSectionCount());

        // b
        try {
            shuntCompensator.getB(-1);
            fail();
        } catch (PowsyblException ignored) {
            // ignore
        }
        try {
            shuntCompensator.getB(1000);
            fail();
        } catch (PowsyblException ignored) {
            // ignore
        }

        // g
        try {
            shuntCompensator.getG(-1);
            fail();
        } catch (PowsyblException ignored) {
            // ignore
        }
        try {
            shuntCompensator.getG(1000);
            fail();
        } catch (PowsyblException ignored) {
            // ignore
        }

        // for linear model
        shuntLinearModel.setBPerSection(-1.0);
        assertEquals(-1.0, shuntLinearModel.getBPerSection(), 0.0);
        assertEquals(-6.0, shuntCompensator.getB(), 0.0);

        // gPerSection
        shuntLinearModel.setGPerSection(-2.0);
        assertEquals(-2.0, shuntLinearModel.getGPerSection(), 0.0);
        assertEquals(-12.0, shuntCompensator.getG(), 0.0);

        // maximumSectionCount
        try {
            shuntLinearModel.setMaximumSectionCount(1);
            fail();
        } catch (ValidationException ignored) {
            // ignore
        }
        shuntLinearModel.setMaximumSectionCount(20);
        assertEquals(20, shuntCompensator.getMaximumSectionCount());

        ShuntCompensatorModel shuntCompensatorModel1 = shuntCompensator.getModel();

        // remove
        int count = network.getShuntCompensatorCount();
        shuntCompensator.remove();
        assertNull(network.getShuntCompensator(SHUNT));
        assertNotNull(shuntCompensator);
        assertEquals(count - 1L, network.getShuntCompensatorCount());

        // Reuse adder tests
        // Create second model from same adder
        adder.setSectionCount(2)
             .setLocalTargetV(120)
             .newNonLinearModel()
                .beginSection()
                .setB(5.0)
                .setG(2.0)
                .endSection()
                .beginSection()
                .setB(6.0)
                .setG(2.0)
                .endSection()
                .add();
        // Create second ShuntCompensator from same adder
        ShuntCompensator shuntCompensator2 = adder.setId(SHUNT + "_2").add();
        assertNotSame(shuntCompensatorModel1, shuntCompensator2.getModel());
        assertEquals(ShuntCompensatorModelType.NON_LINEAR, shuntCompensator2.getModelType());
    }

    @Test
    public void testDefaultShuntCompensator() {
        ShuntCompensatorAdder adder = createShuntAdder(SHUNT, "shuntName", 6, terminal, true, 200, 10);
        adder.newLinearModel()
                .setBPerSection(5.0)
                .setMaximumSectionCount(10)
                .add();
        ShuntCompensator shuntCompensator = adder.add();

        ShuntCompensatorLinearModel shuntLinearModel = shuntCompensator.getModel(ShuntCompensatorLinearModel.class);
        assertTrue(Double.isNaN(shuntLinearModel.getGPerSection()));
        assertEquals(0.0, shuntCompensator.getG(), 0.0);

        shuntCompensator.remove();
        adder.setSectionCount(1)
             .setLocalTargetV(120)
             .newNonLinearModel()
                .beginSection()
                    .setB(5.0)
                .endSection()
                .add();
        ShuntCompensator shuntCompensator2 = adder.setId(SHUNT + "_2").add();
        assertEquals(0.0, shuntCompensator2.getG(0), 0.0);
    }

    @Test
    public void invalidbPerSection() {
        ValidationException e = assertThrows(ValidationException.class, () -> createLinearShunt(INVALID, INVALID, Double.NaN, Double.NaN, 5, 10, null, false, Double.NaN, Double.NaN));
        assertTrue(e.getMessage().contains("section susceptance is invalid"));
    }

    @Test
    public void invalidNegativeMaxPerSection() {
        ValidationException e = assertThrows(ValidationException.class, () -> createLinearShunt(INVALID, INVALID, 2.0, Double.NaN, 0, -1, null, false, Double.NaN, Double.NaN));
        assertTrue(e.getMessage().contains("should be greater than 0"));
    }

    @Test
    public void baseNonLinearShuntTest() {
        // adder
        ShuntCompensatorAdder adder = voltageLevel.newShuntCompensator()
                .setId(SHUNT)
                .setName("shuntName")
                .setConnectableBus("busA")
                .setSectionCount(1)
            .newVoltageRegulation()
                .withTerminal(terminal)
                .withRegulating(true)
                .withTargetValue(200)
                .withTargetDeadband(10)
                .withMode(RegulationMode.VOLTAGE)
                .add();
        adder.newNonLinearModel()
                .beginSection()
                .setB(5.0)
                .setG(2.0)
                .endSection()
                .beginSection()
                .setB(6.0)
                .setG(2.0)
                .endSection()
                .add();
        ShuntCompensator shuntCompensator = adder.add();

        assertEquals(IdentifiableType.SHUNT_COMPENSATOR, shuntCompensator.getType());
        assertEquals("shuntName", shuntCompensator.getOptionalName().orElse(null));
        assertEquals("shuntName", shuntCompensator.getNameOrId());
        assertEquals(SHUNT, shuntCompensator.getId());
        assertEquals(1, shuntCompensator.getSectionCount());
        assertEquals(2, shuntCompensator.getMaximumSectionCount());
        assertEquals(5.0, shuntCompensator.getB(), 0.0);
        assertEquals(2.0, shuntCompensator.getG(), 0.0);
        assertEquals(0.0, shuntCompensator.getB(0), 0.0);
        assertEquals(5.0, shuntCompensator.getB(1), 0.0);
        assertEquals(6.0, shuntCompensator.getB(2), 0.0);
        assertEquals(0.0, shuntCompensator.getG(0), 0.0);
        assertEquals(2.0, shuntCompensator.getG(1), 0.0);
        assertEquals(2.0, shuntCompensator.getG(2), 0.0);
        assertSame(terminal, shuntCompensator.getRegulatingTerminal());
        assertTrue(shuntCompensator.isRegulatingWithMode(RegulationMode.VOLTAGE));
        assertEquals(200, shuntCompensator.getRegulatingTargetV(), 0.0);
        assertEquals(10, shuntCompensator.getVoltageRegulation().getTargetDeadband(), 0.0);
        assertEquals(ShuntCompensatorModelType.NON_LINEAR, shuntCompensator.getModelType());
        ShuntCompensatorNonLinearModel shuntNonLinearModel = shuntCompensator.getModel(ShuntCompensatorNonLinearModel.class);
        assertEquals(2, shuntNonLinearModel.getAllSections().size());

        // try get incorrect shunt model
        try {
            shuntCompensator.getModel(FooModel.class);
            fail();
        } catch (ValidationException ignored) {
            // ignore
        }

        // currentSectionCount
        try {
            shuntCompensator.setSectionCount(-1);
            fail();
        } catch (ValidationException ignored) {
            // ignore
        }
        try {
            // exiting = 0, 1, 2, current could not be 20
            shuntCompensator.setSectionCount(20);
            fail();
        } catch (ValidationException ignored) {
            // ignore
        }
        shuntCompensator.setSectionCount(2);
        assertEquals(2, shuntCompensator.getSectionCount());

        // b
        try {
            shuntCompensator.getB(-1);
            fail();
        } catch (PowsyblException ignored) {
            // ignore
        }
        try {
            shuntCompensator.getB(1000);
            fail();
        } catch (PowsyblException ignored) {
            // ignore
        }

        // g
        try {
            shuntCompensator.getG(-1);
            fail();
        } catch (PowsyblException ignored) {
            // ignore
        }
        try {
            shuntCompensator.getG(1000);
            fail();
        } catch (PowsyblException ignored) {
            // ignore
        }

        // Reuse adder tests
        ShuntCompensator shuntCompensator2 = adder.setId(SHUNT + "_2").add();
        assertNotSame(shuntCompensator.getModel(), shuntCompensator2.getModel());
    }

    @Test
    public void invalidEmptyNonLinearModel() {
        ShuntCompensatorAdder adder = createShuntAdder(INVALID, INVALID, 6, terminal, true, 200, 10);
        ValidationException e = assertThrows(ValidationException.class, () -> adder.newNonLinearModel().add());
        assertTrue(e.getMessage().contains("a shunt compensator must have at least one section"));
    }

    @Test
    public void undefinedModel() {
        ValidationException e = assertThrows(ValidationException.class, () -> voltageLevel.newShuntCompensator()
                .setId(INVALID)
                .setName(INVALID)
                .setConnectableBus("busA")
                .setSectionCount(6)
                .newVoltageRegulation()
                    .withTerminal(terminal)
                    .withRegulating(false)
                    .withTargetValue(Double.NaN)
                    .withTargetDeadband(Double.NaN)
                    .withMode(RegulationMode.VOLTAGE)
                    .add()
                .add());
        assertTrue(e.getMessage().contains("the shunt compensator model has not been defined"));
    }

    @Test
    public void regulationTest() {
        ShuntCompensator shuntCompensator = createLinearShunt(SHUNT, "shuntName", 5.0, 4.0, 6, 10, terminal, true,
                200, 10);

        // regulating terminal
        VoltageRegulation voltageRegulation = shuntCompensator.getVoltageRegulation();
        Network tmp = EurostagTutorialExample1Factory.create();
        Terminal tmpTerminal = tmp.getGenerator("GEN").getTerminal();
        try {
            voltageRegulation.setTerminal(tmpTerminal, Double.NaN);
            fail();
        } catch (ValidationException exception) {
            // ignore
            assertEquals("Shunt compensator 'shunt': voltageRegulation.terminal is not part of the network", exception.getMessage());
        }
        shuntCompensator.setLocalTargetV(120.0);
        voltageRegulation.setTerminal(null, Double.NaN);
        assertSame(shuntCompensator.getTerminal(), shuntCompensator.getRegulatingTerminal());

        // voltageRegulatorOn
        voltageRegulation.setRegulating(false);
        assertFalse(shuntCompensator.isRegulatingWithMode(RegulationMode.VOLTAGE));

        // targetV
        voltageRegulation.setRegulating(true);
        ValidationException validationException = assertThrows(ValidationException.class, () -> shuntCompensator.setLocalTargetV(Double.NaN));
        assertEquals("Shunt compensator 'shunt': invalid value (NaN) for localTargetV (voltageRegulation is set with VOLTAGE mode and regulating true and the terminal is unset)",
            validationException.getMessage());

        voltageRegulation.setRegulating(false);
        shuntCompensator.setLocalTargetV(Double.NaN);
        validationException = assertThrows(ValidationException.class, () -> voltageRegulation.setRegulating(true));
        assertEquals("Shunt compensator 'shunt': invalid value (NaN) for localTargetV (voltageRegulation is set with VOLTAGE mode and regulating true and the terminal is unset)",
            validationException.getMessage());

        shuntCompensator.setLocalTargetV(400);
        assertEquals(400, shuntCompensator.getRegulatingTargetV());
        assertEquals(400, shuntCompensator.getLocalTargetV());
        voltageRegulation.setRegulating(true);
        assertEquals(400, shuntCompensator.getRegulatingTargetV());
        assertEquals(400, shuntCompensator.getLocalTargetV());

        // targetDeadband
        try {
            voltageRegulation.setTargetDeadband(-1.0);
            fail();
        } catch (ValidationException ignored) {
            // ignore
            assertNotNull(ignored);
        }
        try {
            voltageRegulation.setRegulating(false);
            voltageRegulation.setTargetDeadband(Double.NaN);
            voltageRegulation.setRegulating(true);
            fail();
        } catch (ValidationException ignored) {
            // ignore
            assertNotNull(ignored);
        }
        voltageRegulation.setTargetDeadband(5.0);
        assertEquals(5.0, voltageRegulation.getTargetDeadband(), 0.0);
    }

    @Test
    public void invalidRegulatingTerminal() {
        Network tmp = EurostagTutorialExample1Factory.create();
        Terminal tmpTerminal = tmp.getGenerator("GEN").getTerminal();
        ValidationException e = assertThrows(ValidationException.class, () -> createLinearShunt(INVALID, INVALID, 2.0, 1.0, 0, 10, tmpTerminal, false, Double.NaN, Double.NaN));
        assertTrue(e.getMessage().contains("regulating terminal is not part of the network"));
    }

    @Test
    public void invalidTargetV() {
        ValidationException e = assertThrows(ValidationException.class, () -> createLinearShunt(INVALID, INVALID, 2.0, 1.0, 0, 10, null, true, -10, 0));
        assertEquals("Shunt compensator 'invalid': invalid value (-10.0) for localTargetV (voltageRegulation is set with VOLTAGE mode and regulating true and the terminal is unset)", e.getMessage());
    }

    @Test
    public void invalidNanTargetV() {
        ValidationException e = assertThrows(ValidationException.class, () -> createLinearShunt(INVALID, INVALID, 5.0, 1.0, 6, 10, null, true, Double.NaN, 0));
        assertEquals("Shunt compensator 'invalid': invalid value (NaN) for localTargetV (voltageRegulation is set with VOLTAGE mode and regulating true and the terminal is unset)", e.getMessage());
    }

    @Test
    public void invalidTargetDeadband() {
        ValidationException e = assertThrows(ValidationException.class, () -> createLinearShunt(INVALID, INVALID, 2.0, 1.0, 0, 10, null, true, 200, -10));
        assertEquals("Shunt compensator 'invalid': Unexpected value for target deadband of ShuntCompensator: -10.0 < 0", e.getMessage());
    }

    @Test
    public void testSetterGetterInMultiVariants() {
        VariantManager variantManager = network.getVariantManager();
        createLinearShunt(TEST_MULTI_VARIANT, TEST_MULTI_VARIANT, 2.0, 1.0, 5, 10, terminal, true, 200, 10);
        ShuntCompensator shunt = network.getShuntCompensator(TEST_MULTI_VARIANT);
        List<String> variantsToAdd = Arrays.asList("s1", "s2", "s3", "s4");
        variantManager.cloneVariant(VariantManagerConstants.INITIAL_VARIANT_ID, variantsToAdd);

        variantManager.setWorkingVariant("s4");
        // check values cloned by extend
        assertEquals(5, shunt.getSectionCount());
        assertEquals(10.0, shunt.getB(), 0.0); // 2*5
        assertEquals(5.0, shunt.getG(), 0.0); // 1*5
        // change values in s4
        VoltageRegulation voltageRegulationS4 = shunt.setSectionCount(4).getVoltageRegulation();
        voltageRegulationS4.setRegulating(false);
        shunt.setLocalTargetV(220);
        voltageRegulationS4.setTargetDeadband(5.0);

        // remove s2
        variantManager.removeVariant("s2");

        variantManager.cloneVariant("s4", "s2b");
        variantManager.setWorkingVariant("s2b");
        // check values cloned by allocate
        assertEquals(4, shunt.getSectionCount());
        assertEquals(8.0, shunt.getB(), 0.0); // 2*4
        assertEquals(4.0, shunt.getG(), 0.0); // 1*4
        assertFalse(shunt.isRegulatingWithMode(RegulationMode.VOLTAGE));
        assertFalse(shunt.isRegulating());
        assertEquals(220, shunt.getLocalTargetV(), 0.0);
        assertEquals(5.0, shunt.getVoltageRegulation().getTargetDeadband(), 0.0);

        // recheck initial variant value
        variantManager.setWorkingVariant(VariantManagerConstants.INITIAL_VARIANT_ID);
        assertEquals(5, shunt.getSectionCount());
        assertEquals(10.0, shunt.getB(), 0.0); // 2*5
        assertEquals(5.0, shunt.getG(), 0.0); // 1*5
        assertTrue(shunt.isRegulatingWithMode(RegulationMode.VOLTAGE));
        assertEquals(200, shunt.getRegulatingTargetV(), 0.0);
        assertEquals(10, shunt.getVoltageRegulation().getTargetDeadband(), 0.0);

        // remove working variant s4
        variantManager.setWorkingVariant("s4");
        variantManager.removeVariant("s4");
        assertThrows(PowsyblException.class, shunt::getSectionCount);
        assertThrows(PowsyblException.class, () -> shunt.isRegulatingWithMode(RegulationMode.VOLTAGE));
        assertThrows(PowsyblException.class, shunt::getRegulatingTargetV);
        VoltageRegulation voltageRegulation = shunt.getVoltageRegulation();
        assertThrows(PowsyblException.class, voltageRegulation::getTargetDeadband);

        // check we delete a single variant's values
        variantManager.setWorkingVariant("s3");
        assertEquals(5, shunt.getSectionCount());
    }

    @Test
    public void testSetTerminalP() {
        // For linear and non-linear shunt compensators:
        // Allow setting active power value on a shunt with valid G and
        // Allow setting active power value on a shunt created with an invalid G

        ShuntCompensator sgb = createLinearShunt("SHUNT_GB", "SHUNT", 2.0, 1.0, 5, 10, terminal, true, 200, 10);
        sgb.getTerminal().setP(10);
        assertEquals(10, sgb.getTerminal().getP(), 0.0);
        ShuntCompensator sb = createLinearShunt("SHUNT_B", "SHUNT", 2.0, Double.NaN, 5, 10, terminal, true, 200, 10);
        sb.getTerminal().setP(10);
        assertEquals(10, sb.getTerminal().getP(), 0.0);

        ShuntCompensator sgbNonLinear = createNonLinearShunt("SHUNT_GB_NL", "SHUNT", terminal, true, 200, 10, 1.0, 2.0);
        sgbNonLinear.getTerminal().setP(10);
        assertEquals(10, sgbNonLinear.getTerminal().getP(), 0.0);
        // Expect an exception when setting active power value on a shunt with invalid G
        ShuntCompensator sbNonLinear = createNonLinearShunt("SHUNT_B_NL", "SHUNT", terminal, true, 200, 10, 2.0, Double.NaN);
        sbNonLinear.getTerminal().setP(10);
        assertEquals(10, sbNonLinear.getTerminal().getP(), 0.0);
    }

    @Test
    public void testSolvedSectionCount() {
        ShuntCompensatorAdder adder = createShuntAdder(SHUNT, "shuntName", 6, terminal, true, 200, 10);
        adder.newLinearModel()
            .setBPerSection(5.0)
            .setGPerSection(4.0)
            .setMaximumSectionCount(10)
            .add();
        adder.setSolvedSectionCount(5);
        ShuntCompensator shuntCompensator = adder.add();
        assertEquals(5, network.getShuntCompensator(SHUNT).getSolvedSectionCount());
        shuntCompensator.setSolvedSectionCount(6);
        assertEquals(6, shuntCompensator.getSolvedSectionCount());
        assertEquals(OptionalInt.of(6), shuntCompensator.findSolvedSectionCount());

        // Check exception if solved section count negative or too high
        int maxSectionCount = shuntCompensator.getMaximumSectionCount();
        assertThrows(ValidationException.class, () -> shuntCompensator.setSolvedSectionCount(-1));
        assertThrows(ValidationException.class, () -> shuntCompensator.setSolvedSectionCount(maxSectionCount + 1));

        shuntCompensator.setSolvedSectionCount(0);
        assertEquals(0, shuntCompensator.getSolvedSectionCount());
        shuntCompensator.setSolvedSectionCount(maxSectionCount);
        assertEquals(shuntCompensator.getMaximumSectionCount(), shuntCompensator.getSolvedSectionCount());

        shuntCompensator.unsetSolvedSectionCount();
        assertNull(shuntCompensator.getSolvedSectionCount());
    }

    @Test
    public void testSolvedSectionCountUndefined() {
        ShuntCompensatorAdder adder = createShuntAdder(SHUNT, "shuntName", 6, terminal, true, 200, 10);
        adder.newLinearModel()
            .setBPerSection(5.0)
            .setGPerSection(4.0)
            .setMaximumSectionCount(10)
            .add();
        ShuntCompensator shuntCompensator = adder.add();
        assertTrue(shuntCompensator.findSolvedSectionCount().isEmpty());
        assertNull(shuntCompensator.getSolvedSectionCount());

    }

    @Test
    public void testEquivalent() {
        ShuntCompensator shunt = createShuntAdder(SHUNT, "shuntName", 1, terminal, true, 200, 10)
                .setEquivalent(true)
                    .newNonLinearModel()
                    .beginSection()
                    .setB(1)
                    .setG(2)
                    .endSection()
                    .add()
                .add();
        assertTrue(shunt.isEquivalent());
    }

    @Test
    public void testNewVoltageRegulationInMultiVariants() {
        // GIVEN
        VariantManager variantManager = network.getVariantManager();
        createLinearShunt(TEST_MULTI_VARIANT, "shuntName", 5.0, 4.0, 6, 10, terminal, true, 200, 10);

        ShuntCompensator shunt = network.getShuntCompensator(TEST_MULTI_VARIANT);
        shunt.newVoltageRegulation()
            .withMode(RegulationMode.VOLTAGE)
            .withTargetValue(123)
            .withRegulating(false)
            .build();
        String variant1 = "variant1";
        List<String> variantsToAdd = List.of(variant1);
        variantManager.cloneVariant(VariantManagerConstants.INITIAL_VARIANT_ID, variantsToAdd);
        variantManager.setWorkingVariant(variant1);
        // WHEN
        VoltageRegulation voltageRegulation = shunt.newVoltageRegulation().withSlope(1).withRegulating(false).build();
        // THEN
        assertNotNull(voltageRegulation);
        assertEquals(voltageRegulation, shunt.getVoltageRegulation());
        // Variant1
        assertNull(voltageRegulation.getMode());
        assertNull(voltageRegulation.getTerminal());
        assertTrue(Double.isNaN(voltageRegulation.getTargetValue()));
        assertTrue(Double.isNaN(voltageRegulation.getTargetDeadband()));
        assertEquals(1, voltageRegulation.getSlope());
        assertFalse(voltageRegulation.isRegulating());

        // INITIAL_VARIANT_ID
        variantManager.setWorkingVariant(VariantManagerConstants.INITIAL_VARIANT_ID);
        assertEquals(RegulationMode.VOLTAGE, voltageRegulation.getMode());
        assertNull(voltageRegulation.getTerminal());
        assertEquals(123, voltageRegulation.getTargetValue());
        assertTrue(Double.isNaN(voltageRegulation.getTargetDeadband()));
        assertTrue(Double.isNaN(voltageRegulation.getSlope()));
        assertFalse(voltageRegulation.isRegulating());
    }

    @Test
    public void testRemoveVoltageRegulationInMultiVariant() {
        // GIVEN
        VariantManager variantManager = network.getVariantManager();
        createLinearShunt(TEST_MULTI_VARIANT, "shuntName", 5.0, 4.0, 6, 10, terminal, true, 200, 10);

        ShuntCompensator shunt = network.getShuntCompensator(TEST_MULTI_VARIANT);
        shunt.newVoltageRegulation()
            .withMode(RegulationMode.VOLTAGE)
            .withRegulating(false)
            .build();
        String variant1 = "variant1";
        List<String> variantsToAdd = List.of(variant1);
        variantManager.cloneVariant(VariantManagerConstants.INITIAL_VARIANT_ID, variantsToAdd);
        variantManager.setWorkingVariant(variant1);
        // WHEN
        shunt.removeVoltageRegulation();
        // THEN
        // Variant1
        assertNull(shunt.getVoltageRegulation());
        // INITIAL_VARIANT_ID
        variantManager.setWorkingVariant(VariantManagerConstants.INITIAL_VARIANT_ID);
        assertNull(shunt.getVoltageRegulation());
    }

    @Test
    public void testNewVoltageRegulationInMonoVariant() {
        // GIVEN
        createLinearShunt("testMonoVariant", "shuntName", 5.0, 4.0, 6, 10, terminal, true, 200, 10);

        ShuntCompensator shunt = network.getShuntCompensator("testMonoVariant");
        shunt.newVoltageRegulation()
            .withMode(RegulationMode.VOLTAGE)
            .withRegulating(false)
            .build();
        VoltageRegulationBuilder voltageRegulationBuilder = shunt.newVoltageRegulation().withRegulating(false);
        // WHEN
        VoltageRegulation voltageRegulation = voltageRegulationBuilder.build();
        // THEN
        assertNotNull(voltageRegulation);
    }

    @Test
    void applySolvedValuesTest() {
        ShuntCompensator shuntCompensator = createLinearShunt(SHUNT, "shuntName", 5.0, 4.0, 6, 10, terminal, true,
                200, 10);
        shuntCompensator.setSolvedSectionCount(0);
        assertNotEquals(shuntCompensator.getSolvedSectionCount(), shuntCompensator.getSectionCount());

        shuntCompensator.applySolvedValues();

        assertEquals(shuntCompensator.getSolvedSectionCount(), shuntCompensator.getSectionCount());
    }

    private ShuntCompensator createLinearShunt(String id, String name, double bPerSection, double gPerSection,
                                               int sectionCount, int maxSectionCount, Terminal regulatingTerminal,
                                               boolean voltageRegulatorOn, double targetV, double targetDeadband) {
        return createShuntAdder(id, name, sectionCount, regulatingTerminal, voltageRegulatorOn, targetV, targetDeadband)
                .newLinearModel()
                .setBPerSection(bPerSection)
                .setGPerSection(gPerSection)
                .setMaximumSectionCount(maxSectionCount)
                .add()
                .add();
    }

    private ShuntCompensator createNonLinearShunt(String id, String name, Terminal regulatingTerminal,
                                                  boolean voltageRegulatorOn, double targetV, double targetDeadband, double b0, double g0) {
        return createShuntAdder(id, name, 1, regulatingTerminal, voltageRegulatorOn, targetV, targetDeadband)
                .newNonLinearModel()
                .beginSection()
                .setB(b0)
                .setG(g0)
                .endSection()
                .add()
                .add();
    }

    private ShuntCompensatorAdder createShuntAdder(String id, String name, int sectionCount, Terminal regulatingTerminal,
                                                   boolean voltageRegulatorOn, double targetV, double targetDeadband) {
        return voltageLevel.newShuntCompensator()
                .setId(id)
                .setName(name)
                .setConnectableBus("busA")
                .setSectionCount(sectionCount)
                .setLocalTargetV(targetV)
                .newVoltageRegulation()
                    .withTerminal(regulatingTerminal)
                    .withRegulating(voltageRegulatorOn)
                    .withTargetValue(regulatingTerminal != null ? targetV : Double.NaN)
                    .withMode(RegulationMode.VOLTAGE)
                    .withTargetDeadband(targetDeadband)
                    .add();
    }
}
