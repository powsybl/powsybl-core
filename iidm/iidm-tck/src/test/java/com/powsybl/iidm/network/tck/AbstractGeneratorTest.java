/**
 * Copyright (c) 2017, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.iidm.network.tck;

import com.powsybl.commons.PowsyblException;
import com.powsybl.commons.report.PowsyblCoreReportResourceBundle;
import com.powsybl.commons.report.ReportNode;
import com.powsybl.commons.test.PowsyblTestReportResourceBundle;
import com.powsybl.iidm.network.*;
import com.powsybl.iidm.network.regulation.RegulationMode;
import com.powsybl.iidm.network.regulation.VoltageRegulation;
import com.powsybl.iidm.network.regulation.VoltageRegulationAdder;
import com.powsybl.iidm.network.regulation.VoltageRegulationBuilder;
import com.powsybl.iidm.network.test.FictitiousSwitchFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

public abstract class AbstractGeneratorTest {

    private static final String GEN_ID = "gen_id";

    private static final String INVALID = "invalid";

    private static final String TO_REMOVE = "toRemove";

    private Network network;
    private VoltageLevel voltageLevel;

    @BeforeEach
    public void initNetwork() {
        network = FictitiousSwitchFactory.create();
        voltageLevel = network.getVoltageLevel("C");
    }

    @Test
    public void testSetterGetter() {
        Generator generator = network.getGenerator("CB");
        assertNotNull(generator);
        assertEquals(EnergySource.HYDRO, generator.getEnergySource());
        generator.setEnergySource(EnergySource.NUCLEAR);
        assertEquals(EnergySource.NUCLEAR, generator.getEnergySource());
        double targetP = 15.0;
        generator.setTargetP(targetP);
        assertEquals(targetP, generator.getTargetP(), 0.0);
        double minP = 10.0;
        generator.setMinP(minP);
        assertEquals(minP, generator.getMinP(), 0.0);
        double maxP = 20.0;
        generator.setMaxP(maxP);
        assertEquals(maxP, generator.getMaxP(), 0.0);

        double activePowerSetpoint = 11.0;
        double reactivePowerSetpoint = 21.0;
        double voltageSetpoint = 31.0;
        double ratedS = 41.0;
        boolean hasCondenserCapability = true;
        generator.setTargetP(activePowerSetpoint);
        generator.setLocalTargetQ(reactivePowerSetpoint);
        generator.setLocalTargetV(voltageSetpoint);
        generator.setRatedS(ratedS);
        generator.setCondenserCapability(hasCondenserCapability);
        assertEquals(activePowerSetpoint, generator.getTargetP(), 0.0);
        assertEquals(reactivePowerSetpoint, generator.getLocalTargetQ(), 0.0);
        assertEquals(voltageSetpoint, generator.getLocalTargetV(), 0.0);
        assertEquals(ratedS, generator.getRatedS(), 0.0);

        // RegulationMode
        generator.newVoltageRegulation().withMode(RegulationMode.VOLTAGE).withRegulating(false).build();
        assertFalse(generator.isRegulatingWithMode(RegulationMode.VOLTAGE));
        generator.getVoltageRegulation().setRegulating(true);
        assertTrue(generator.isRegulatingWithMode(RegulationMode.VOLTAGE));
        assertEquals(hasCondenserCapability, generator.hasCondenserCapability());
        assertFalse(generator.isEquivalent());
        generator.setEquivalent(true);
        assertTrue(generator.isEquivalent());

        // Regulating TargetV / TargetQ
        generator.getVoltageRegulation().setRegulating(true);
        assertEquals(generator.getLocalTargetV(), generator.getRegulatingTargetV());
        assertEquals(generator.getLocalTargetQ(), generator.getRegulatingTargetQ());
        generator.getVoltageRegulation().setRegulating(false);
        assertEquals(generator.getLocalTargetQ(), generator.getRegulatingTargetQ());
        assertEquals(generator.getLocalTargetV(), generator.getRegulatingTargetV());

        // Terminal
        generator.getVoltageRegulation().setTerminal(null, Double.NaN);
        assertEquals(generator.getTerminal(), generator.getRegulatingTerminal());
        Terminal remoteTerminal = network.getGenerator("CC").getTerminal();
        generator.getVoltageRegulation().setTerminal(remoteTerminal, 150);
        assertEquals(remoteTerminal, generator.getRegulatingTerminal());

        assertEquals(12, generator.getTerminal().getNodeBreakerView().getNode());
    }

    @Test
    public void undefinedVoltageRegulationMode() {
        VoltageRegulationAdder<GeneratorAdder> adder = voltageLevel.newGenerator()
                .setId("GEN")
                .setMaxP(Double.MAX_VALUE)
                .setMinP(-Double.MAX_VALUE)
                .setTargetP(30.0)
                .setNode(1)
                .newVoltageRegulation()
                    .withTargetValue(20);
        ValidationException e = assertThrows(ValidationException.class, adder::add);
        assertEquals("Generator 'GEN': Undefined value for voltageRegulation.regulationMode", e.getMessage());
    }

    @Test
    public void undefinedVoltageRegulatorOnWithEquipmentValidationLevel() {
        network.setMinimumAcceptableValidationLevel(ValidationLevel.EQUIPMENT);

        Generator generator = voltageLevel.newGenerator()
                .setId("GEN")
                .setMaxP(Double.MAX_VALUE)
                .setMinP(-Double.MAX_VALUE)
                .setTargetP(30.0)
                .setLocalTargetQ(40.0)
                .setNode(1)
                .add();

        assertFalse(generator.isRegulatingWithMode(RegulationMode.VOLTAGE));
        assertFalse(generator.isRegulating());
        assertEquals(ValidationLevel.STEADY_STATE_HYPOTHESIS, network.getValidationLevel());
    }

    @Test
    public void undefinedLocalTargetQ() {
        network.setMinimumAcceptableValidationLevel(ValidationLevel.EQUIPMENT);
        voltageLevel.newGenerator()
                .setId("GEN")
                .setMaxP(Double.MAX_VALUE)
                .setMinP(-Double.MAX_VALUE)
                .setTargetP(30.0)
                .setNode(1)
                .add();

        // Ignore when validation level is EQUIPMENT
        assertEquals(ValidationLevel.EQUIPMENT, network.getValidationLevel());
        // Log error with report node passed as argument
        ReportNode reportNode = ReportNode.newRootReportNode()
                .withResourceBundles(PowsyblTestReportResourceBundle.TEST_BASE_NAME, PowsyblCoreReportResourceBundle.BASE_NAME)
                .withMessageTemplate("reportTest")
                .build();
        assertEquals(ValidationLevel.EQUIPMENT, network.runValidationChecks(false, reportNode));
        assertFalse(reportNode.getChildren().getFirst().getChildren().isEmpty());
        assertEquals("core.iidm.network.invalidLocalTargetQVoltageRegulationUnset", reportNode.getChildren().getFirst().getChildren().getFirst().getMessageKey());
        // Test throw exception
        ValidationException e = assertThrows(ValidationException.class, () -> network.runValidationChecks(true));
        assertEquals("Generator 'GEN': invalid value (NaN) for localTargetQ (voltageRegulation is not set)", e.getMessage());
    }

    @Test
    public void undefinedLocalTargetV() {
        network.setMinimumAcceptableValidationLevel(ValidationLevel.EQUIPMENT);
        Generator generator = voltageLevel.newGenerator()
                .setId("GEN")
                .setMaxP(Double.MAX_VALUE)
                .setMinP(-Double.MAX_VALUE)
                .setTargetP(30.0)
                .setLocalTargetQ(40.0)
                .setNode(1)
                .add();
        generator.newVoltageRegulation()
                .withMode(RegulationMode.VOLTAGE)
                .withRegulating(true)
                .build();
        assertTrue(Double.isNaN(generator.getLocalTargetV()));

        // The error should be ignored at equipment level
        assertEquals(ValidationLevel.EQUIPMENT, network.getValidationLevel());
        // It should log an error with a report node
        ReportNode reportNode = ReportNode.newRootReportNode()
                .withResourceBundles(PowsyblTestReportResourceBundle.TEST_BASE_NAME, PowsyblCoreReportResourceBundle.BASE_NAME)
                .withMessageTemplate("reportTest")
                .build();
        assertEquals(ValidationLevel.EQUIPMENT, network.runValidationChecks(false, reportNode));
        assertFalse(reportNode.getChildren().getFirst().getChildren().isEmpty());
        assertEquals("core.iidm.network.invalidLocalTargetVLocalVoltageRegulationVoltageRegulatingOn", reportNode.getChildren().getFirst().getChildren().getFirst().getMessageKey());
        // Can throw exception
        ValidationException e = assertThrows(ValidationException.class, () -> network.runValidationChecks(true));
        assertEquals("Generator 'GEN': invalid value (NaN) for localTargetV (voltageRegulation is set with VOLTAGE mode and regulating true and the terminal is unset)", e.getMessage());
        assertThrows(ValidationException.class, () -> network.setMinimumAcceptableValidationLevel(ValidationLevel.STEADY_STATE_HYPOTHESIS));
    }

    @Test
    public void invalidMaxP() {
        ValidationException e = assertThrows(ValidationException.class, () -> createGenerator(INVALID, EnergySource.HYDRO, Double.NaN, 10.0, 20.0,
                30.0, 40.0, false, 20.0));
        assertTrue(e.getMessage().contains("for maximum P"));
    }

    @Test
    public void invalidMinP() {
        ValidationException e = assertThrows(ValidationException.class, () -> createGenerator(INVALID, EnergySource.HYDRO, 20.0, Double.NaN, 20.0,
                30.0, 40.0, false, 20.0));
        assertTrue(e.getMessage().contains("for minimum P"));
    }

    @Test
    public void invalidLimitsP() {
        ValidationException e = assertThrows(ValidationException.class, () -> createGenerator(INVALID, EnergySource.HYDRO, 20.0, 21., 20.0,
                30.0, 40.0, false, 20.0));
        assertTrue(e.getMessage().contains("invalid active limits"));
    }

    @Test
    public void targetPNotWithinRange() {
        // test adder
        ReportNode reportNode1 = ReportNode.newRootReportNode()
                .withResourceBundles(PowsyblTestReportResourceBundle.TEST_BASE_NAME, PowsyblCoreReportResourceBundle.BASE_NAME)
                .withMessageTemplate("reportTest")
                .build();
        network.getReportNodeContext().pushReportNode(reportNode1);
        Generator generator = createGenerator(INVALID, EnergySource.HYDRO, 20.0, 19, 20.0,
                30.0, 40.0, false, 20.0);
        assertEquals("core.iidm.network.activePowerTargetNotWithinRange", reportNode1.getChildren().getFirst().getMessageKey());
        assertEquals("'invalid': active power setpoint value 30.0 is outside authorized range [19.0; 20.0]", reportNode1.getChildren().getFirst().getMessage());
        assertEquals(30.0, generator.getTargetP());

        // test setter
        ReportNode reportNode2 = ReportNode.newRootReportNode()
                .withResourceBundles(PowsyblTestReportResourceBundle.TEST_BASE_NAME, PowsyblCoreReportResourceBundle.BASE_NAME)
                .withMessageTemplate("reportTest")
                .build();
        network.getReportNodeContext().pushReportNode(reportNode2);
        generator.setTargetP(32);
        assertEquals("core.iidm.network.activePowerTargetNotWithinRange", reportNode2.getChildren().getFirst().getMessageKey());
        assertEquals("'invalid': active power setpoint value 32.0 is outside authorized range [19.0; 20.0]", reportNode2.getChildren().getFirst().getMessage());
        assertEquals(32.0, generator.getTargetP());

        // test with targetP = 0
        ReportNode reportNode3 = ReportNode.newRootReportNode()
                .withResourceBundles(PowsyblTestReportResourceBundle.TEST_BASE_NAME, PowsyblCoreReportResourceBundle.BASE_NAME)
                .withMessageTemplate("reportTest")
                .build();
        network.getReportNodeContext().pushReportNode(reportNode3);
        generator.setTargetP(0);
        assertEquals(0, reportNode3.getChildren().size());
        assertEquals(0, generator.getTargetP());

    }

    /**
     * This test goal is to check if targetP is allowed to be freely set outside the bounds defined by minP and maxP.
     * <p>
     * For a Battery it is expected that the current power is between these bounds, but it is not mandatory for a Generator</p>
     */
    @Test
    public void invalidPowerBounds() {
        // targetP < minP
        Generator invalidMinGenerator = createGenerator("invalid_min", EnergySource.HYDRO, 20.0, 10.0, 20.0,
                0.0, 40.0, false, 20.0);
        assertEquals(0.0, invalidMinGenerator.getTargetP(), 0.0);
        invalidMinGenerator.remove();

        // targetP > maxP
        Generator invalidMaxGenerator = createGenerator("invalid_max", EnergySource.HYDRO, 20.0, 10.0, 20.0,
                30.0, 40.0, false, 20.0);
        assertEquals(30.0, invalidMaxGenerator.getTargetP(), 0.0);

    }

    @Test
    public void invalidRatedS() {
        ValidationException e = assertThrows(ValidationException.class, () -> createGenerator(INVALID, EnergySource.HYDRO, 20.0, 11., 0.0,
                15.0, 40.0, false, 20.0));
        assertTrue(e.getMessage().contains("Invalid value of rated S"));
    }

    @Test
    public void invalidRatedS2() {
        ValidationException e = assertThrows(ValidationException.class, () -> createGenerator(INVALID, EnergySource.HYDRO, 20.0, 11., -1.0,
                15.0, 40.0, false, 20.0));
        assertTrue(e.getMessage().contains("Invalid value of rated S"));
    }

    @Test
    public void invalidActiveP() {
        ValidationException e = assertThrows(ValidationException.class, () -> createGenerator(INVALID, EnergySource.HYDRO, 20.0, 11., 2.0,
                Double.NaN, 10.0, false, 10.0));
        assertTrue(e.getMessage().contains("for active power setpoint"));
    }

    @Test
    public void invalidReactiveQ() {
        ValidationException e = assertThrows(ValidationException.class, () -> createGenerator(INVALID, EnergySource.HYDRO, 20.0, 11., 2.0,
                30.0, Double.NaN, false, 10.0));
        assertEquals("Generator 'invalid': invalid value (NaN) for localTargetQ (voltageRegulation is set with regulating false)", e.getMessage());
    }

    @Test
    public void invalidVoltageSetpoint() {
        ValidationException e = assertThrows(ValidationException.class, () -> createGenerator(INVALID, EnergySource.HYDRO, 20.0, 11., 2.0,
                30.0, 40.0, true, Double.NaN));
        assertEquals("Generator 'invalid': invalid value (NaN) for localTargetV (voltageRegulation is set with VOLTAGE mode and regulating true and the terminal is unset)", e.getMessage());
    }

    @Test
    public void duplicateEquipment() {
        createGenerator("duplicate", EnergySource.HYDRO, 20.0, 11., 2.0,
                15.0, 40.0, true, 2.0);
        PowsyblException e = assertThrows(PowsyblException.class, () -> createGenerator("duplicate", EnergySource.HYDRO, 20.0, 11., 2.0,
                15.0, 40.0, true, 2.0));
        assertTrue(e.getMessage().contains("contains an object 'GeneratorImpl' with the id 'duplicate'"));
    }

    @Test
    public void duplicateId() {
        PowsyblException e = assertThrows(PowsyblException.class, () -> createGenerator("A", EnergySource.HYDRO, 20.0, 11., 2.0,
                30.0, 40.0, true, 2.0));
        assertTrue(e.getMessage().contains("with the id 'A'"));
    }

    @Test
    public void testAdder() {
        voltageLevel.newGenerator()
                .setId(GEN_ID)
                .newVoltageRegulation()
                    .withMode(RegulationMode.VOLTAGE)
                    .add()
                .setEnergySource(EnergySource.NUCLEAR)
                .setMaxP(100.0)
                .setMinP(10.0)
                .setRatedS(2.0)
                .setTargetP(30.0)
                .setLocalTargetQ(20.0)
                .setNode(1)
                .setLocalTargetV(31.0)
                .setCondenserCapability(true)
                .add();
        Generator generator = network.getGenerator(GEN_ID);
        assertNotNull(generator);
        assertEquals(GEN_ID, generator.getId());
        assertEquals(RegulationMode.VOLTAGE, generator.getVoltageRegulation().getMode());
        assertEquals(EnergySource.NUCLEAR, generator.getEnergySource());
        assertEquals(100.0, generator.getMaxP(), 0.0);
        assertEquals(10.0, generator.getMinP(), 0.0);
        assertEquals(2.0, generator.getRatedS(), 0.0);
        assertEquals(30.0, generator.getTargetP(), 0.0);
        assertEquals(20.0, generator.getLocalTargetQ(), 0.0);
        assertEquals(31.0, generator.getLocalTargetV(), 0.0);
        assertTrue(generator.hasCondenserCapability());
    }

    @Test
    public void testRemove() {
        String unmodifiableRemovedEqMessage = "Cannot modify removed equipment " + TO_REMOVE;
        createGenerator(TO_REMOVE, EnergySource.HYDRO, 20.0, 11., 2.0,
                15.0, 40.0, true, 2.0);
        int count = network.getGeneratorCount();
        Generator generator = network.getGenerator(TO_REMOVE);
        assertNotNull(generator);
        generator.remove();
        assertNotNull(generator);
        Terminal terminal = generator.getTerminal();
        assertNotNull(terminal);
        try {
            terminal.isConnected();
            fail();
        } catch (PowsyblException e) {
            assertEquals("Cannot access connectivity status of removed equipment " + TO_REMOVE, e.getMessage());
        }
        try {
            terminal.getNodeBreakerView().getNode();
            fail();
        } catch (PowsyblException e) {
            assertEquals("Cannot access node of removed equipment " + TO_REMOVE, e.getMessage());
        }
        try {
            terminal.getBusBreakerView().getBus();
            fail();
        } catch (PowsyblException e) {
            assertEquals("Cannot access bus of removed equipment " + TO_REMOVE, e.getMessage());
        }
        try {
            terminal.getBusBreakerView().getConnectableBus();
            fail();
        } catch (PowsyblException e) {
            assertEquals("Cannot access bus of removed equipment " + TO_REMOVE, e.getMessage());
        }
        try {
            terminal.getBusView().getBus();
            fail();
        } catch (PowsyblException e) {
            assertEquals("Cannot access bus of removed equipment " + TO_REMOVE, e.getMessage());
        }
        try {
            terminal.getBusView().getConnectableBus();
            fail();
        } catch (PowsyblException e) {
            assertEquals("Cannot access bus of removed equipment " + TO_REMOVE, e.getMessage());
        }
        try {
            terminal.getVoltageLevel();
            fail();
        } catch (PowsyblException e) {
            assertEquals("Cannot access voltage level of removed equipment " + TO_REMOVE, e.getMessage());
        }
        try {
            terminal.traverse(Mockito.mock(Terminal.TopologyTraverser.class));
            fail();
        } catch (PowsyblException e) {
            assertEquals("Associated equipment toRemove is removed", e.getMessage());
        }
        Terminal.BusBreakerView bbView = terminal.getBusBreakerView();
        assertNotNull(bbView);
        try {
            bbView.moveConnectable("BUS", true);
            fail();
        } catch (PowsyblException e) {
            assertEquals(unmodifiableRemovedEqMessage, e.getMessage());
        }
        Terminal.NodeBreakerView nbView = terminal.getNodeBreakerView();
        try {
            nbView.moveConnectable(0, "VL");
            fail();
        } catch (PowsyblException e) {
            assertEquals(unmodifiableRemovedEqMessage, e.getMessage());
        }
        try {
            terminal.setP(1.0);
            fail();
        } catch (PowsyblException e) {
            assertEquals(unmodifiableRemovedEqMessage, e.getMessage());
        }
        try {
            terminal.setQ(1.0);
            fail();
        } catch (PowsyblException e) {
            assertEquals(unmodifiableRemovedEqMessage, e.getMessage());
        }
        try {
            generator.getNetwork();
            fail();
        } catch (PowsyblException e) {
            assertEquals("Cannot access network of removed equipment " + TO_REMOVE, e.getMessage());
        }
        assertEquals(count - 1L, network.getGeneratorCount());
        assertNull(network.getGenerator(TO_REMOVE));
    }

    @Test
    public void testSetterGetterInMultiVariants() {
        VariantManager variantManager = network.getVariantManager();
        createGenerator("testMultiVariant", EnergySource.HYDRO, 20.0, 11., 2.0,
                15.0, 40.0, true, 2.0);
        Generator generator = network.getGenerator("testMultiVariant");
        List<String> variantsToAdd = Arrays.asList("s1", "s2", "s3", "s4");
        variantManager.cloneVariant(VariantManagerConstants.INITIAL_VARIANT_ID, variantsToAdd);

        variantManager.setWorkingVariant("s4");
        // check values cloned by extend
        assertEquals(RegulationMode.VOLTAGE, generator.getVoltageRegulation().getMode());
        assertEquals(15.0, generator.getTargetP(), 0.0);
        assertEquals(40.0, generator.getLocalTargetQ(), 0.0);
        assertEquals(2.0, generator.getLocalTargetV(), 0.0);
        // change values in s4
        generator.getVoltageRegulation().setRegulating(false);
        generator.setTargetP(12.1);
        generator.setLocalTargetQ(9.2);
        generator.getVoltageRegulation().setTargetValue(9.3);
        generator.setLocalTargetV(4.2);

        // remove s2
        variantManager.removeVariant("s2");

        variantManager.cloneVariant("s4", "s2b");
        variantManager.setWorkingVariant("s2b");
        // check values cloned by allocate
        assertEquals(RegulationMode.VOLTAGE, generator.getVoltageRegulation().getMode());
        assertEquals(12.1, generator.getTargetP(), 0.0);
        assertEquals(9.2, generator.getLocalTargetQ(), 0.0);
        assertEquals(4.2, generator.getLocalTargetV(), 0.0);
        assertEquals(4.2, generator.getRegulatingTargetV(), 0.0);
        assertEquals(9.3, generator.getVoltageRegulation().getTargetValue(), 0.0);

        // recheck initial variant value
        variantManager.setWorkingVariant(VariantManagerConstants.INITIAL_VARIANT_ID);
        assertEquals(RegulationMode.VOLTAGE, generator.getVoltageRegulation().getMode());
        assertEquals(15.0, generator.getTargetP(), 0.0);
        assertEquals(40.0, generator.getLocalTargetQ(), 0.0);
        assertEquals(2.0, generator.getLocalTargetV(), 0.0);

        // remove working variant s4
        variantManager.setWorkingVariant("s4");
        variantManager.removeVariant("s4");
        assertThrows(PowsyblException.class, generator::getTargetP);
    }

    @Test
    public void testNewVoltageRegulationInMultiVariants() {
        // GIVEN
        VariantManager variantManager = network.getVariantManager();
        createGenerator("testMultiVariant", EnergySource.HYDRO, 20.0, 11., 2.0,
            15.0, 40.0, true, 2.0);

        Generator generator = network.getGenerator("testMultiVariant");
        generator.newVoltageRegulation()
            .withMode(RegulationMode.VOLTAGE)
            .withTargetValue(123)
            .withRegulating(false)
            .build();
        String variant1 = "variant1";
        List<String> variantsToAdd = List.of(variant1);
        variantManager.cloneVariant(VariantManagerConstants.INITIAL_VARIANT_ID, variantsToAdd);
        variantManager.setWorkingVariant(variant1);
        // WHEN
        VoltageRegulation voltageRegulation = generator.newVoltageRegulation().withSlope(1).withRegulating(false).build();
        // THEN
        assertNotNull(voltageRegulation);
        assertEquals(voltageRegulation, generator.getVoltageRegulation());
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
        createGenerator("testMultiVariant", EnergySource.HYDRO, 20.0, 11., 2.0,
            15.0, 40.0, true, 2.0);

        Generator generator = network.getGenerator("testMultiVariant");
        generator.newVoltageRegulation()
            .withMode(RegulationMode.VOLTAGE)
            .withRegulating(false)
            .build();
        String variant1 = "variant1";
        List<String> variantsToAdd = List.of(variant1);
        variantManager.cloneVariant(VariantManagerConstants.INITIAL_VARIANT_ID, variantsToAdd);
        variantManager.setWorkingVariant(variant1);
        // WHEN
        generator.removeVoltageRegulation();
        // THEN
        // Variant1
        assertNull(generator.getVoltageRegulation());
        // INITIAL_VARIANT_ID
        variantManager.setWorkingVariant(VariantManagerConstants.INITIAL_VARIANT_ID);
        assertNull(generator.getVoltageRegulation());
    }

    @Test
    public void testNewVoltageRegulationInMonoVariant() {
        // GIVEN
        createGenerator("testMonoVariant", EnergySource.HYDRO, 20.0, 11., 2.0,
            15.0, 40.0, true, 2.0);

        Generator generator = network.getGenerator("testMonoVariant");
        generator.newVoltageRegulation()
            .withMode(RegulationMode.VOLTAGE)
            .withRegulating(false)
            .build();
        VoltageRegulationBuilder voltageRegulationBuilder = generator.newVoltageRegulation().withRegulating(false);
        // WHEN
        VoltageRegulation voltageRegulation = voltageRegulationBuilder.build();
        // THEN
        assertNotNull(voltageRegulation);
    }

    @Test
    public void invalidLocalTargetVAdder() {
        // GIVEN
        double targetV = -10.0;
        GeneratorAdder generatorAdder = voltageLevel.newGenerator()
            .setId("GEN1")
            .setNode(1)
            .setTargetP(15)
            .setMinP(10)
            .setMaxP(25)
            .setLocalTargetV(targetV)
            .newVoltageRegulation().withMode(RegulationMode.VOLTAGE).add();
        // WHEN
        ValidationException e = assertThrows(ValidationException.class, generatorAdder::add);
        // THEN
        assertEquals("Generator 'GEN1': invalid value (-10.0) for localTargetV (voltageRegulation is set with VOLTAGE mode and regulating true and the terminal is unset)", e.getMessage());
    }

    @Test
    public void invalidLocalTargetV() {
        // GIVEN
        Terminal remoteTerminal = network.getGenerator("CB").getTerminal();
        double targetV = -17.6;
        Generator generator = voltageLevel.newGenerator()
            .setId("GEN1")
            .setNode(1)
            .setTargetP(15)
            .setMinP(10)
            .setMaxP(25)
            .setLocalTargetQ(10)
            .add();
        // WHEN
        generator.setLocalTargetV(targetV);
        VoltageRegulationBuilder voltageRegulationBuilder = generator.newVoltageRegulation().withMode(RegulationMode.VOLTAGE);
        ValidationException e = assertThrows(ValidationException.class, voltageRegulationBuilder::build);
        // THEN
        assertEquals("Generator 'GEN1': invalid value (-17.6) for localTargetV (voltageRegulation is set with VOLTAGE mode and regulating true and the terminal is unset)", e.getMessage());

        generator.setLocalTargetV(-targetV);
        voltageRegulationBuilder.withTargetValue(targetV).withTerminal(remoteTerminal);
        // WHEN
        e = assertThrows(ValidationException.class, voltageRegulationBuilder::build);
        // THEN
        assertEquals("Generator 'GEN1': invalid value (-17.6) for voltageRegulation.targetValue (must be positive)", e.getMessage());
    }

    @Test
    public void equivalentGenerator() {
        Generator generator = createGeneratorAdder("testGenerator", EnergySource.OTHER, 20.0, 10., 2.0,
            15.0, 40.0, true, 2.0)
            .setEquivalent(true)
            .add();
        assertTrue(generator.isEquivalent());
    }

    @Test
    public void testSignOnRemoteReactiveMode() {
        Terminal remoteTerminal = network.getGenerator("CB").getTerminal();
        double localTargetQ = 40.0;
        double remoteTargetQGeneratorSignConvention = 10.0;
        Generator generator = createGenerator("generator_remoteReactive", EnergySource.OTHER, 20.0, 10., 2.0,
            15.0, localTargetQ, true, 2.0);
        generator.newVoltageRegulation()
            .withMode(RegulationMode.REACTIVE_POWER)
            .withTerminal(remoteTerminal)
            .withTargetValue(-remoteTargetQGeneratorSignConvention)
            .build();

        assertEquals(localTargetQ, generator.getLocalTargetQ());
        assertEquals(-remoteTargetQGeneratorSignConvention, generator.getVoltageRegulation().getTargetValue());
        assertEquals(remoteTargetQGeneratorSignConvention, generator.getRegulatingTargetQ());
    }

    @Test
    void applySolvedValuesTest() {
        Generator generator = network.getGenerator("CD");
        assertNotNull(generator);
        // Modify p, q and v of generator so that it is different to the targets
        generator.getTerminal().setP(-20).setQ(-10);
        generator.getTerminal().getBusView().getBus().setV(240);
        assertNotEquals(-generator.getTerminal().getP(), generator.getTargetP());
        assertNotEquals(-generator.getTerminal().getQ(), generator.getLocalTargetQ());

        generator.applySolvedValues();

        assertEquals(-generator.getTerminal().getP(), generator.getTargetP());
        assertEquals(-generator.getTerminal().getQ(), generator.getLocalTargetQ());
        assertEquals(generator.getTerminal().getBusBreakerView().getBus().getV(), generator.getLocalTargetV());
    }

    private Generator createGenerator(String id, EnergySource source, double maxP, double minP, double ratedS,
                                      double activePowerSetpoint, double reactivePowerSetpoint, boolean regulatorOn, double voltageSetpoint) {
        return createGeneratorAdder(id, source, maxP, minP, ratedS, activePowerSetpoint, reactivePowerSetpoint, regulatorOn, voltageSetpoint)
            .add();
    }

    private GeneratorAdder createGeneratorAdder(String id, EnergySource source, double maxP, double minP, double ratedS,
                                                double activePowerSetpoint, double reactivePowerSetpoint, boolean regulatorOn, double voltageSetpoint) {
        return voltageLevel.newGenerator()
            .setId(id)
            .newVoltageRegulation()
                .withMode(RegulationMode.VOLTAGE)
                .withRegulating(regulatorOn)
                .add()
            .setEnergySource(source)
            .setMaxP(maxP)
            .setMinP(minP)
            .setRatedS(ratedS)
            .setTargetP(activePowerSetpoint)
            .setLocalTargetQ(reactivePowerSetpoint)
            .setNode(1)
            .setLocalTargetV(voltageSetpoint);
    }

}
