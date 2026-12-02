/**
 * Copyright (c) 2016, RTE (http://www.rte-france.com)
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
import com.powsybl.iidm.network.regulation.VoltageRegulationBuilder;
import com.powsybl.iidm.network.test.SvcTestCaseFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
public abstract class AbstractStaticVarCompensatorTest {

    private Network network;

    @BeforeEach
    public void setUp() {
        network = SvcTestCaseFactory.create();
    }

    @Test
    public void initialVariantTest() {
        StaticVarCompensator svc = network.getStaticVarCompensator("SVC2");
        assertNotNull(svc);
        assertEquals(1, network.getStaticVarCompensatorCount());
        assertSame(svc, network.getStaticVarCompensators().iterator().next());
        VoltageLevel vl2 = network.getVoltageLevel("VL2");
        assertEquals(1, vl2.getStaticVarCompensatorCount());
        assertSame(svc, vl2.getStaticVarCompensators().iterator().next());
        assertEquals(0.0002, svc.getBmin(), 0.0);
        assertEquals(0.0008, svc.getBmax(), 0.0);
        assertSame(RegulationMode.VOLTAGE, svc.getVoltageRegulation().getMode());
        assertEquals(390.0, svc.getRegulatingTargetV(), 0.0);
        assertEquals(390.0, svc.getLocalTargetV(), 0.0);
        assertTrue(Double.isNaN(svc.getLocalTargetQ()));
        assertTrue(Double.isNaN(svc.getVoltageRegulation().getTargetValue()));
        assertFalse(svc.isEquivalent());
        svc.setEquivalent(true);
        assertTrue(svc.isEquivalent());
    }

    @Test
    public void removeTest() {
        StaticVarCompensator svc = network.getStaticVarCompensator("SVC2");
        svc.remove();
        svc = network.getStaticVarCompensator("SVC2");
        assertNull(svc);
        assertEquals(0, network.getStaticVarCompensatorCount());
        assertFalse(network.getStaticVarCompensators().iterator().hasNext());
        VoltageLevel vl2 = network.getVoltageLevel("VL2");
        assertEquals(0, vl2.getStaticVarCompensatorCount());
        assertFalse(vl2.getStaticVarCompensators().iterator().hasNext());
    }

    @Test
    public void changeBminTest() {
        StaticVarCompensator svc = network.getStaticVarCompensator("SVC2");
        svc.setBmin(0.0003);
        assertEquals(0.0003, svc.getBmin(), 0.0);
    }

    @Test
    public void changeBmaxTest() {
        StaticVarCompensator svc = network.getStaticVarCompensator("SVC2");
        svc.setBmax(0.0007);
        assertEquals(0.0007, svc.getBmax(), 0.0);
    }

    @Test
    public void changeRegulationModeErrorTest() {
        StaticVarCompensator svc = network.getStaticVarCompensator("SVC2");
        svc.setLocalTargetQ(Double.NaN);
        svc.setLocalTargetV(390.0);
        VoltageRegulationBuilder voltageRegulationBuilder = svc.newVoltageRegulation().withMode(RegulationMode.REACTIVE_POWER);
        ValidationException validationException = assertThrows(ValidationException.class, voltageRegulationBuilder::build);
        assertEquals("Static var compensator 'SVC2': invalid value (NaN) for localTargetQ (voltageRegulation is set with REACTIVE_POWER mode and regulating true and the terminal is unset)",
            validationException.getMessage());
    }

    @Test
    public void undefinedLocalTargetQWithReactivePowerRegulationReportTest() {
        network.setMinimumAcceptableValidationLevel(ValidationLevel.EQUIPMENT);
        StaticVarCompensator svc = network.getStaticVarCompensator("SVC2");
        svc.setLocalTargetQ(Double.NaN);
        svc.setLocalTargetV(390.0);
        svc.newVoltageRegulation()
                .withMode(RegulationMode.REACTIVE_POWER)
                .withRegulating(true)
                .build();
        assertTrue(Double.isNaN(svc.getLocalTargetQ()));

        // The error should be ignored at equipment level
        assertEquals(ValidationLevel.EQUIPMENT, network.getValidationLevel());
        // It should log an error with a report node carrying the localTargetQ value (and not localTargetV)
        ReportNode reportNode = ReportNode.newRootReportNode()
                .withResourceBundles(PowsyblTestReportResourceBundle.TEST_BASE_NAME, PowsyblCoreReportResourceBundle.BASE_NAME)
                .withMessageTemplate("reportTest")
                .build();
        assertEquals(ValidationLevel.EQUIPMENT, network.runValidationChecks(false, reportNode));
        assertFalse(reportNode.getChildren().getFirst().getChildren().isEmpty());
        ReportNode child = reportNode.getChildren().getFirst().getChildren().getFirst();
        assertEquals("core.iidm.network.invalidLocalTargetQLocalVoltageRegulationReactivePowerRegulatingOn", child.getMessageKey());
        assertEquals("SVC2", child.getValue("id").orElseThrow().getValue());
        assertTrue(Double.isNaN((Double) child.getValue("localTargetQ").orElseThrow().getValue()));
        // Can throw exception
        ValidationException e = assertThrows(ValidationException.class, () -> network.runValidationChecks(true));
        assertEquals("Static var compensator 'SVC2': invalid value (NaN) for localTargetQ "
                + "(voltageRegulation is set with REACTIVE_POWER mode and regulating true and the terminal is unset)", e.getMessage());
    }

    @Test
    public void changeRegulationModeSuccessTest() {
        StaticVarCompensator svc = network.getStaticVarCompensator("SVC2");
        svc.setLocalTargetQ(200.0);
        svc.getVoltageRegulation().setRegulating(false);
        assertTrue(Double.isNaN(svc.getVoltageRegulation().getTargetValue()));
        assertEquals(200.0, svc.getRegulatingTargetQ(), 0.0);
        assertSame(RegulationMode.VOLTAGE, svc.getVoltageRegulation().getMode());
        assertFalse(svc.isRegulating());
    }

    @Test
    public void undefinedRegulatingWithEquipmentValidationLevel() {
        network.setMinimumAcceptableValidationLevel(ValidationLevel.EQUIPMENT);

        StaticVarCompensator svc = network.getVoltageLevel("VL2").newStaticVarCompensator()
                .setId("SVC3")
                .setConnectableBus("B2")
                .setBus("B2")
                .setBmin(0.0002)
                .setBmax(0.0008)
                .setLocalTargetQ(1.0)
                .add();

        assertFalse(svc.isRegulating());
        assertEquals(ValidationLevel.STEADY_STATE_HYPOTHESIS, network.getValidationLevel());
    }

    @Test
    public void changeVoltageSetpointTest() {
        StaticVarCompensator svc = network.getStaticVarCompensator("SVC2");
        svc.setLocalTargetV(391.0);
        assertEquals(391.0, svc.getRegulatingTargetV(), 0.0);
        assertEquals(391.0, svc.getLocalTargetV(), 0.0);
        assertTrue(Double.isNaN(svc.getVoltageRegulation().getTargetValue()));
    }

    @Test
    public void changeSlopeTest() {
        StaticVarCompensator svc = network.getStaticVarCompensator("SVC2");
        final VoltageRegulation voltageRegulation = svc.newVoltageRegulation()
            .withMode(RegulationMode.VOLTAGE_PER_REACTIVE_POWER)
            .withSlope(0.3)
            .build();
        assertEquals(0.3, voltageRegulation.getSlope());

        assertThrows(ValidationException.class, () -> voltageRegulation.setSlope(Double.NaN));
        assertFalse(Double.isNaN(voltageRegulation.getSlope()));

        VoltageRegulation voltageRegulationWithVoltage = svc.newVoltageRegulation()
            .withMode(RegulationMode.VOLTAGE)
            .withSlope(Double.NaN)
            .build();
        voltageRegulationWithVoltage.setSlope(Double.NaN);
        assertTrue(Double.isNaN(voltageRegulationWithVoltage.getSlope()));
        voltageRegulationWithVoltage.setSlope(0.4);
        assertEquals(0.4, voltageRegulationWithVoltage.getSlope());
    }

    @Test
    public void regulatingTerminalTest() {
        StaticVarCompensator svc = network.getStaticVarCompensator("SVC2");
        assertEquals(svc.getTerminal(), svc.getRegulatingTerminal());

        Terminal loadTerminal = network.getLoad("L2").getTerminal();
        svc.getVoltageRegulation().setTerminal(loadTerminal, 200);
        assertEquals(loadTerminal, svc.getRegulatingTerminal());

        svc.getVoltageRegulation().setTerminal(null, Double.NaN);
        assertEquals(svc.getTerminal(), svc.getRegulatingTerminal());

        StaticVarCompensator svc3 = createSvc("SVC3", null, RegulationMode.VOLTAGE);
        assertEquals(svc3.getTerminal(), svc3.getRegulatingTerminal());

        svc3.remove();
        StaticVarCompensator svc4 = createSvc("SVC4", loadTerminal, RegulationMode.VOLTAGE);
        assertEquals(loadTerminal, svc4.getRegulatingTerminal());

        network.getLoad("L2").remove();
        assertEquals(svc4.getTerminal(), svc4.getRegulatingTerminal());
        assertEquals(RegulationMode.VOLTAGE, svc4.getVoltageRegulation().getMode());

        Terminal lineTerminal = network.getLine("L1").getTerminal2();
        StaticVarCompensator svc5 = createSvc("SVC5", lineTerminal, RegulationMode.REACTIVE_POWER);
        assertEquals(lineTerminal, svc5.getRegulatingTerminal());
        assertEquals(RegulationMode.REACTIVE_POWER, svc5.getVoltageRegulation().getMode());
        lineTerminal.getConnectable().remove();
        assertEquals(svc5.getTerminal(), svc5.getRegulatingTerminal());
        assertEquals(RegulationMode.VOLTAGE, svc5.getVoltageRegulation().getMode());
    }

    @Test
    public void testSetterGetterInMultiVariants() {
        VariantManager variantManager = network.getVariantManager();
        createSvc("testMultiVariant", null, RegulationMode.VOLTAGE);
        StaticVarCompensator svc = network.getStaticVarCompensator("testMultiVariant");
        List<String> variantsToAdd = Arrays.asList("s1", "s2", "s3", "s4");
        variantManager.cloneVariant(VariantManagerConstants.INITIAL_VARIANT_ID, variantsToAdd);

        variantManager.setWorkingVariant("s4");
        // check values cloned by extend
        assertEquals(1.0, svc.getLocalTargetQ(), 0.0);
        assertEquals(RegulationMode.VOLTAGE, svc.getVoltageRegulation().getMode());
        assertEquals(390.0, svc.getRegulatingTargetV(), 0.0);
        assertEquals(390.0, svc.getLocalTargetV(), 0.0);
        // change values in s4
        svc.setLocalTargetQ(3.0);
        svc.setLocalTargetV(44.0);
        svc.getVoltageRegulation().setRegulating(false);

        // remove s2
        variantManager.removeVariant("s2");

        variantManager.cloneVariant("s4", "s2b");
        variantManager.setWorkingVariant("s2b");
        // check values cloned by allocate
        assertEquals(3.0, svc.getLocalTargetQ(), 0.0);
        assertEquals(RegulationMode.VOLTAGE, svc.getVoltageRegulation().getMode());
        assertFalse(svc.isRegulating());
        assertTrue(Double.isNaN(svc.getVoltageRegulation().getTargetValue()));
        assertEquals(3.0, svc.getRegulatingTargetQ(), 0.0);
        assertEquals(3.0, svc.getLocalTargetQ(), 0.0);
        assertEquals(44.0, svc.getLocalTargetV(), 0.0);

        // recheck initial variant value
        assertEquals(RegulationMode.VOLTAGE, svc.getVoltageRegulation().getMode());
        svc.getVoltageRegulation().setRegulating(true);
        variantManager.setWorkingVariant(VariantManagerConstants.INITIAL_VARIANT_ID);
        assertEquals(1.0, svc.getLocalTargetQ(), 0.0);
        assertEquals(RegulationMode.VOLTAGE, svc.getVoltageRegulation().getMode());
        assertTrue(svc.isRegulating());
        assertTrue(Double.isNaN(svc.getVoltageRegulation().getTargetValue()));
        assertEquals(390.0, svc.getLocalTargetV(), 0.0);

        // remove working variant s4
        variantManager.setWorkingVariant("s4");
        variantManager.removeVariant("s4");
        PowsyblException exception = assertThrows(PowsyblException.class, svc::getLocalTargetQ);
        assertEquals("Variant index not set", exception.getMessage());
    }

    /**
     * Removing a variant shrinks the per-variant arrays of the VoltageRegulation too, so that a variant cloned later
     * reads the values of its source and not those of the removed variant that occupied its slot.
     */
    @Test
    public void voltageRegulationOfARemovedVariantDoesNotLeakIntoTheNextClone() {
        StaticVarCompensator svc = network.getStaticVarCompensator("SVC2");
        VariantManager variantManager = network.getVariantManager();
        assertTrue(svc.getVoltageRegulation().isRegulating());
        variantManager.cloneVariant(VariantManagerConstants.INITIAL_VARIANT_ID, "a");
        variantManager.setWorkingVariant("a");
        svc.getVoltageRegulation().setRegulating(false);
        variantManager.setWorkingVariant(VariantManagerConstants.INITIAL_VARIANT_ID);
        variantManager.removeVariant("a");
        variantManager.cloneVariant(VariantManagerConstants.INITIAL_VARIANT_ID, "b");
        variantManager.setWorkingVariant("b");
        assertTrue(svc.getVoltageRegulation().isRegulating());
    }

    @Test
    public void testNewVoltageRegulationInMultiVariants() {
        // GIVEN
        VariantManager variantManager = network.getVariantManager();
        createSvc("testMultiVariant", null, RegulationMode.VOLTAGE);

        StaticVarCompensator svc = network.getStaticVarCompensator("testMultiVariant");
        svc.newVoltageRegulation()
            .withMode(RegulationMode.VOLTAGE)
            .withTargetValue(123)
            .withRegulating(false)
            .build();
        String variant1 = "variant1";
        List<String> variantsToAdd = List.of(variant1);
        variantManager.cloneVariant(VariantManagerConstants.INITIAL_VARIANT_ID, variantsToAdd);
        variantManager.setWorkingVariant(variant1);
        // WHEN
        VoltageRegulation voltageRegulation = svc.newVoltageRegulation().withSlope(1).withRegulating(false).build();
        // THEN
        assertNotNull(voltageRegulation);
        assertEquals(voltageRegulation, svc.getVoltageRegulation());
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
        createSvc("testMultiVariant", null, RegulationMode.VOLTAGE);

        StaticVarCompensator svc = network.getStaticVarCompensator("testMultiVariant");
        svc.newVoltageRegulation()
            .withMode(RegulationMode.VOLTAGE)
            .withRegulating(false)
            .build();
        String variant1 = "variant1";
        List<String> variantsToAdd = List.of(variant1);
        variantManager.cloneVariant(VariantManagerConstants.INITIAL_VARIANT_ID, variantsToAdd);
        variantManager.setWorkingVariant(variant1);
        // WHEN
        svc.removeVoltageRegulation();
        // THEN
        // Variant1
        assertNull(svc.getVoltageRegulation());
        // INITIAL_VARIANT_ID
        variantManager.setWorkingVariant(VariantManagerConstants.INITIAL_VARIANT_ID);
        assertNull(svc.getVoltageRegulation());
    }

    @Test
    public void testEquivalent() {
        StaticVarCompensator svc = createSvcAdder("svc", null, RegulationMode.VOLTAGE)
                .setEquivalent(true)
                .add();
        assertTrue(svc.isEquivalent());
    }

    private StaticVarCompensator createSvc(String id, Terminal regulatingTerminal, RegulationMode regulationMode) {
        return createSvcAdder(id, regulatingTerminal, regulationMode).add();
    }

    @Test
    public void testNewVoltageRegulationInMonoVariant() {
        // GIVEN
        createSvc("testMonoVariant", null, RegulationMode.VOLTAGE);

        StaticVarCompensator svc = network.getStaticVarCompensator("testMonoVariant");
        svc.newVoltageRegulation()
            .withMode(RegulationMode.VOLTAGE)
            .withRegulating(false)
            .build();
        VoltageRegulationBuilder voltageRegulationBuilder = svc.newVoltageRegulation().withRegulating(false);
        // WHEN
        VoltageRegulation voltageRegulation = voltageRegulationBuilder.build();
        // THEN
        assertNotNull(voltageRegulation);
    }

    @Test
    public void testSignOnRemoteReactiveMode() {
        Terminal remoteTerminal = network.getGenerator("G1").getTerminal();
        double localTargetQ = 40.0;
        double remoteTargetQLoadSignConvention = 10.0;
        StaticVarCompensator svc = createSvc("svc_remoteReactive", null, RegulationMode.VOLTAGE);
        svc.setLocalTargetQ(localTargetQ);
        svc.newVoltageRegulation()
            .withMode(RegulationMode.REACTIVE_POWER)
            .withTerminal(remoteTerminal)
            .withTargetValue(remoteTargetQLoadSignConvention)
            .build();

        assertEquals(localTargetQ, svc.getLocalTargetQ());
        assertEquals(remoteTargetQLoadSignConvention, svc.getVoltageRegulation().getTargetValue());
        assertEquals(remoteTargetQLoadSignConvention, svc.getRegulatingTargetQ());
    }

    @Test
    public void undefinedLocalTargetVWithVoltageRegulationShouldThrowOnSetMode() {
        StaticVarCompensator svc = network.getStaticVarCompensator("SVC2");
        svc.removeVoltageRegulation();
        assertNull(svc.getVoltageRegulation());
        // create new VoltageRegulation (REACTIVE_POWER with defined localTargetQ)
        svc.setLocalTargetQ(10.0);
        svc.setLocalTargetV(Double.NaN);
        VoltageRegulation voltageRegulation = svc.newVoltageRegulation()
                .withMode(RegulationMode.REACTIVE_POWER)
                .withRegulating(true)
                .build();
        // When localTargetV not defined and change regulation mode to VOLTAGE
        ValidationException e = assertThrows(ValidationException.class, () -> voltageRegulation.setMode(RegulationMode.VOLTAGE));
        assertEquals("Static var compensator 'SVC2': invalid value (NaN) for localTargetV " +
                "(voltageRegulation is set with VOLTAGE mode and regulating true and the terminal is unset)", e.getMessage());
        assertSame(RegulationMode.REACTIVE_POWER, voltageRegulation.getMode());
    }

    private StaticVarCompensatorAdder createSvcAdder(String id, Terminal regulatingTerminal, RegulationMode regulationMode) {
        VoltageLevel vl2 = network.getVoltageLevel("VL2");
        return vl2.newStaticVarCompensator()
                .setId(id)
                .setConnectableBus("B2")
                .setBus("B2")
                .setBmin(0.0002)
                .setBmax(0.0008)
                .newVoltageRegulation()
                    .withMode(regulationMode)
                    .withTargetValue(regulatingTerminal != null ? 123 : Double.NaN)
                    .withTerminal(regulatingTerminal)
                    .add()
                .setLocalTargetV(390.0)
                .setLocalTargetQ(1.0);
    }
}
