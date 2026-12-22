/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.conversion;

import com.powsybl.cgmes.conversion.export.CgmesExportContext;
import com.powsybl.cgmes.conversion.export.CgmesTestModels;
import com.powsybl.cgmes.conversion.export.EqDifferenceApply;
import com.powsybl.cgmes.conversion.export.EqDifferenceStatements;
import com.powsybl.cgmes.conversion.export.EquipmentExport;
import com.powsybl.cgmes.conversion.export.SshExportedIdentifiables;
import com.powsybl.cgmes.extensions.CgmesMetadataModels;
import com.powsybl.cgmes.extensions.CgmesTopologyKind;
import com.powsybl.cgmes.model.CgmesMetadataModel;
import com.powsybl.cgmes.model.CgmesNames;
import com.powsybl.cgmes.model.CgmesSubset;
import com.powsybl.cgmes.model.statement.CgmesDifferenceModel;
import com.powsybl.cgmes.model.statement.CgmesDifferenceXmlReader;
import com.powsybl.cgmes.model.statement.CgmesObject;
import com.powsybl.cgmes.model.statement.CgmesObjectChange;
import com.powsybl.cgmes.model.statement.CgmesProperty;
import com.powsybl.cgmes.model.statement.CgmesStatement;
import com.powsybl.commons.PowsyblException;
import com.powsybl.commons.report.ReportNode;
import com.powsybl.commons.xml.XmlUtil;
import com.powsybl.iidm.network.*;
import com.powsybl.iidm.network.events.NetworkEvent;
import com.powsybl.iidm.network.test.BoundaryLineNetworkFactory;
import com.powsybl.iidm.network.test.EurostagTutorialExample1Factory;
import com.powsybl.iidm.network.test.ThreeWindingsTransformerNetworkFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import javax.xml.stream.XMLStreamException;
import java.io.ByteArrayInputStream;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static com.powsybl.cgmes.conversion.CgmesEqDifferencePlanTest.currentLimits1;
import static com.powsybl.cgmes.conversion.CgmesEqDifferencePlanTest.currentLimits2;
import static com.powsybl.cgmes.conversion.CgmesEqDifferencePlanTest.network;
import static com.powsybl.cgmes.conversion.CgmesEqDifferencePlanTest.record;
import static com.powsybl.cgmes.conversion.CgmesEqDifferencePlanTest.write;
import static com.powsybl.cgmes.conversion.export.SshExportedIdentifiables.UnsupportedChangeBehavior.FAIL;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The apply of an EQ difference model. The difference is the EQ difference export of a copy of the network.
 * Each network is built in code, with its EQ model in the CGMES metadata, or is a CGMES export and import of a network built in code.
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
class CgmesEqDifferenceApplyTest {

    private static final String LINE_1 = "NHV1_NHV2_1";

    static Stream<Arguments> supportedChanges() {
        Supplier<Network> eurostag = EurostagTutorialExample1Factory::createWithFixedCurrentLimits;
        Supplier<Network> threeWindings = ThreeWindingsTransformerNetworkFactory::createWithCurrentLimits;
        Supplier<Network> lineWithG = () -> {
            Network network = EurostagTutorialExample1Factory.createWithFixedCurrentLimits();
            network.getLine(LINE_1).setG1(1e-5);
            return network;
        };
        List<Arguments> cases = List.of(
            Arguments.of("line r and x", eurostag, (Consumer<Network>) n -> n.getLine(LINE_1).setR(4.0).setX(40.0), false),
            Arguments.of("line g from zero, and b", eurostag, (Consumer<Network>) n -> n.getLine(LINE_1).setG1(1e-5).setB2(2e-4), false),
            Arguments.of("line g to zero", lineWithG, (Consumer<Network>) n -> n.getLine(LINE_1).setG1(0.0), false),
            Arguments.of("boundary line r, x, g and b", (Supplier<Network>) BoundaryLineNetworkFactory::create,
                (Consumer<Network>) n -> n.getBoundaryLine("BL").setR(2.0).setX(20.0).setG(1e-5).setB(1e-4), false),
            Arguments.of("two windings transformer r, x, g and b", eurostag,
                (Consumer<Network>) n -> n.getTwoWindingsTransformer("NGEN_NHV1").setR(0.3).setX(12.0).setG(1e-6).setB(1e-5), false),
            Arguments.of("three windings transformer leg r, x, g and b", threeWindings,
                (Consumer<Network>) n -> n.getThreeWindingsTransformer("3WT").getLeg2().setR(0.5).setX(1.5).setG(1e-5).setB(1e-6), false),
            Arguments.of("voltage limits", eurostag,
                (Consumer<Network>) n -> n.getVoltageLevel("VLHV1").setLowVoltageLimit(380.0).setHighVoltageLimit(420.0), false),
            Arguments.of("PATL", eurostag, (Consumer<Network>) n -> currentLimits1(n.getLine(LINE_1)).setPermanentLimit(600.0), false),
            Arguments.of("TATL value", eurostag, (Consumer<Network>) n -> currentLimits2(n.getLine(LINE_1)).setTemporaryLimitValue(60, 1600.0), false),
            Arguments.of("limits of a two windings transformer", eurostag,
                (Consumer<Network>) n -> n.getTwoWindingsTransformer("NGEN_NHV1").getCurrentLimits2().orElseThrow().setPermanentLimit(900.0), false),
            Arguments.of("limits of a three windings transformer leg", threeWindings,
                (Consumer<Network>) n -> n.getThreeWindingsTransformer("3WT").getLeg2().getCurrentLimits().orElseThrow().setPermanentLimit(1000.0), false),
            Arguments.of("limits of a tie line", (Supplier<Network>) EurostagTutorialExample1Factory::createWithFixedCurrentLimitsOnBoundaryLines,
                (Consumer<Network>) n -> n.getTieLine(LINE_1).getBoundaryLine1().getCurrentLimits().orElseThrow().setPermanentLimit(600.0), false),
            Arguments.of("ActivePowerLimit", (Supplier<Network>) EurostagTutorialExample1Factory::createWithFixedLimits,
                (Consumer<Network>) n -> n.getLine(LINE_1).getActivePowerLimits1().orElseThrow().setPermanentLimit(600.0), true),
            Arguments.of("ApparentPowerLimit", (Supplier<Network>) EurostagTutorialExample1Factory::createWithFixedLimits,
                (Consumer<Network>) n -> n.getLine(LINE_1).getApparentPowerLimits2().orElseThrow().setTemporaryLimitValue(60, 1600.0), true));
        List<Arguments> arguments = new ArrayList<>();
        for (int cimVersion : List.of(16, 100)) {
            for (CgmesTopologyKind topologyKind : List.of(CgmesTopologyKind.BUS_BRANCH, CgmesTopologyKind.NODE_BREAKER)) {
                for (Arguments c : cases) {
                    Object[] a = c.get();
                    // A CGMES 2.4 bus-branch EQ export writes no power limits
                    if (!((boolean) a[3] && cimVersion == 16 && topologyKind == CgmesTopologyKind.BUS_BRANCH)) {
                        arguments.add(Arguments.of(a[0], a[1], a[2], cimVersion, topologyKind));
                    }
                }
            }
        }
        return arguments.stream();
    }

    // After the apply, the EQ export of the receiver gives the target values, and all its EQ objects are those of the sender
    @ParameterizedTest(name = "{0}, cim {3}, {4}")
    @MethodSource("supportedChanges")
    void applyOfASupportedChange(String description, Supplier<Network> factory, Consumer<Network> change, int cimVersion, CgmesTopologyKind topologyKind) {
        Network receiver = network(factory, cimVersion, topologyKind);
        Network sender = network(factory, cimVersion, topologyKind);
        CgmesDifferenceModel difference = write(sender, record(sender, change));
        CgmesDifferencePlan plan = CgmesDifferenceImport.plan(receiver, difference, FAIL);

        CgmesDifferenceImport.apply(receiver, plan, ReportNode.NO_OP);

        assertEquals(List.of(), mismatches(receiver, plan));
        assertEquals(eqObjects(sender), eqObjects(receiver));
        assertEquals(difference.header().getId(), eqModel(receiver).getId());
    }

    // The undo of the events of the apply gives the whole XIIDM of the receiver before the apply
    @ParameterizedTest(name = "{0}, cim {3}, {4}")
    @MethodSource("supportedChanges")
    void undoSetsBackTheApplyOfASupportedChange(String description, Supplier<Network> factory, Consumer<Network> change, int cimVersion,
                                                CgmesTopologyKind topologyKind) {
        Network receiver = network(factory, cimVersion, topologyKind);
        Network sender = network(factory, cimVersion, topologyKind);
        CgmesDifferencePlan plan = CgmesDifferenceImport.plan(receiver, write(sender, record(sender, change)), FAIL);
        assertUndoSetsBackTheApply(receiver, plan);
    }

    // The undo also sets back the import properties of a network that comes from a CGMES import
    @ParameterizedTest(name = "{0}")
    @MethodSource("supportedChangesWithRoundTrip")
    void undoSetsBackTheApplyOnAnImportedNetwork(String description, Supplier<Network> factory, Consumer<Network> change) {
        Network receiver = CgmesTestModels.cgmesRoundTrip(factory.get());
        Network sender = CgmesTestModels.cgmesRoundTrip(factory.get());
        CgmesDifferencePlan plan = CgmesDifferenceImport.plan(receiver, writeSupersedes(sender, record(sender, change), eqModel(sender).getId()), FAIL);
        assertUndoSetsBackTheApply(receiver, plan);
    }

    /**
     * The supported changes in CGMES 2.4 bus-branch, without the boundary lines, the tie lines and the limits of a transformer
     * that the CGMES export and import of the factory network do not keep with the same ids, or that the factory network does not have.
     */
    static Stream<Arguments> supportedChangesWithRoundTrip() {
        Set<String> notKept = Set.of("boundary line r, x, g and b", "limits of a tie line", "limits of a two windings transformer",
            "limits of a three windings transformer leg");
        return supportedChanges()
            .filter(a -> (int) a.get()[3] == 16 && a.get()[4] == CgmesTopologyKind.BUS_BRANCH && !notKept.contains((String) a.get()[0]))
            .map(a -> Arguments.of(a.get()[0], a.get()[1], a.get()[2]));
    }

    private static void assertUndoSetsBackTheApply(Network receiver, CgmesDifferencePlan plan) {
        String before = CgmesTestModels.xiidm(receiver);
        EqDifferenceApply eqApply = EqDifferenceApply.of(receiver, new CgmesExportContext(receiver), plan.changes());
        SshUpdateUndo undo = SshUpdateUndo.start(receiver);
        undo.keepProperties(eqApply.limitsGroups());
        eqApply.apply();
        undo.stop();
        assertNotEquals(before, CgmesTestModels.xiidm(receiver), "The apply gives no difference");

        undo.undo();

        assertEquals(before, CgmesTestModels.xiidm(receiver));
    }

    // The apply sets the import properties of the changed values: a later SSH update with the default values keeps them
    @Test
    void importPropertiesTakeTheNewValues() {
        Network receiver = CgmesTestModels.cgmesRoundTrip(EurostagTutorialExample1Factory.createWithFixedCurrentLimits());
        Network sender = CgmesTestModels.cgmesRoundTrip(EurostagTutorialExample1Factory.createWithFixedCurrentLimits());
        CgmesDifferenceModel difference = writeSupersedes(sender, record(sender, n -> {
            currentLimits1(n.getLine(LINE_1)).setPermanentLimit(600.0);
            currentLimits2(n.getLine(LINE_1)).setTemporaryLimitValue(60, 1600.0);
        }), eqModel(sender).getId());

        CgmesDifferenceImport.apply(receiver, CgmesDifferenceImport.plan(receiver, difference, FAIL), ReportNode.NO_OP);

        OperationalLimitsGroup group1 = receiver.getLine(LINE_1).getSelectedOperationalLimitsGroup1().orElseThrow();
        assertEquals("600.0", group1.getProperty(Conversion.getOperationalLimitPropertyName(CgmesNames.CURRENT_LIMIT, true, 0, CgmesNames.NORMAL_VALUE)));
        OperationalLimitsGroup group2 = receiver.getLine(LINE_1).getSelectedOperationalLimitsGroup2().orElseThrow();
        assertEquals("1600.0", group2.getProperty(Conversion.getOperationalLimitPropertyName(CgmesNames.CURRENT_LIMIT, false, 60, CgmesNames.NORMAL_VALUE)));
    }

    // A voltage level imported with no voltage limits gets the import properties of the new limits: a later SSH update keeps them
    @Test
    void importPropertiesOfNewVoltageLimits() {
        Network receiver = CgmesTestModels.cgmesRoundTrip(withoutVoltageLimits());
        Network sender = CgmesTestModels.cgmesRoundTrip(withoutVoltageLimits());
        assertFalse(receiver.getVoltageLevel("VLHV1").hasProperty(Conversion.PROPERTY_HIGH_VOLTAGE_LIMIT));
        CgmesDifferenceModel difference = writeSupersedes(sender,
            record(sender, n -> n.getVoltageLevel("VLHV1").setLowVoltageLimit(380.0).setHighVoltageLimit(420.0)), eqModel(sender).getId());

        CgmesDifferenceImport.apply(receiver, CgmesDifferenceImport.plan(receiver, difference, FAIL), ReportNode.NO_OP);

        VoltageLevel voltageLevel = receiver.getVoltageLevel("VLHV1");
        assertEquals("380.0", voltageLevel.getProperty(Conversion.PROPERTY_LOW_VOLTAGE_LIMIT));
        assertEquals("420.0", voltageLevel.getProperty(Conversion.PROPERTY_HIGH_VOLTAGE_LIMIT));
        assertFalse(voltageLevel.hasProperty(Conversion.PROPERTY_NORMAL_VALUE_HIGH_VOLTAGE_LIMIT));
    }

    // The undo removes the import properties of the new voltage limits
    @Test
    void undoRemovesTheImportPropertiesOfNewVoltageLimits() {
        Network receiver = CgmesTestModels.cgmesRoundTrip(withoutVoltageLimits());
        Network sender = CgmesTestModels.cgmesRoundTrip(withoutVoltageLimits());
        CgmesDifferenceModel difference = writeSupersedes(sender,
            record(sender, n -> n.getVoltageLevel("VLHV1").setLowVoltageLimit(380.0).setHighVoltageLimit(420.0)), eqModel(sender).getId());
        assertUndoSetsBackTheApply(receiver, CgmesDifferenceImport.plan(receiver, difference, FAIL));
    }

    private static Network withoutVoltageLimits() {
        Network network = EurostagTutorialExample1Factory.createWithFixedCurrentLimits();
        network.getVoltageLevel("VLHV1").setLowVoltageLimit(Double.NaN).setHighVoltageLimit(Double.NaN);
        return network;
    }

    // The EQ model takes the id, the version and the superseded models of the difference. The TP and SSH models depend on the new EQ model.
    // The ids of the other models and the dates do not change
    @Test
    void eqModelOfTheDifferenceAfterTheApply() {
        Network receiver = CgmesTestModels.cgmesRoundTrip(EurostagTutorialExample1Factory.createWithFixedCurrentLimits());
        Network sender = CgmesTestModels.cgmesRoundTrip(EurostagTutorialExample1Factory.createWithFixedCurrentLimits());
        CgmesMetadataModel eqModelBefore = eqModel(receiver);
        String eqModelId = eqModelBefore.getId();
        int forecastDistance = receiver.getForecastDistance();
        CgmesMetadataModel sshModel = receiver.getExtension(CgmesMetadataModels.class).getModelForSubset(CgmesSubset.STEADY_STATE_HYPOTHESIS).orElseThrow();
        var caseDate = receiver.getCaseDate();
        CgmesDifferenceModel difference = writeSupersedes(sender, record(sender, n -> n.getLine(LINE_1).setR(4.0)), eqModelId);

        CgmesDifferenceImport.apply(receiver, CgmesDifferenceImport.plan(receiver, difference, FAIL), ReportNode.NO_OP);

        CgmesMetadataModel eqModel = eqModel(receiver);
        assertEquals(difference.header().getId(), eqModel.getId());
        assertEquals(difference.header().getVersion(), eqModel.getVersion());
        assertEquals(Set.of(eqModelId), eqModel.getSupersedes());
        CgmesMetadataModels models = receiver.getExtension(CgmesMetadataModels.class);
        assertEquals(sshModel.getId(), models.getModelForSubset(CgmesSubset.STEADY_STATE_HYPOTHESIS).orElseThrow().getId());
        assertEquals(Set.of(eqModel.getId()), models.getModelForSubset(CgmesSubset.STEADY_STATE_HYPOTHESIS).orElseThrow().getDependentOn());
        assertEquals(Set.of(eqModel.getId()), models.getModelForSubset(CgmesSubset.TOPOLOGY).orElseThrow().getDependentOn());
        assertEquals(eqModelBefore.getProfiles(), eqModel.getProfiles());
        assertEquals(eqModelBefore.getDependentOn(), eqModel.getDependentOn());
        assertEquals(eqModelBefore.getModelingAuthoritySet(), eqModel.getModelingAuthoritySet());
        assertEquals(caseDate, receiver.getCaseDate());
        assertEquals(forecastDistance, receiver.getForecastDistance());
        assertEquals(4.0, receiver.getLine(LINE_1).getR());
    }

    // A chain of EQ differences: each difference supersedes the EQ model that the previous apply gives to the network
    @Test
    void chainOfEqDifferences() {
        Network receiver = CgmesTestModels.cgmesRoundTrip(EurostagTutorialExample1Factory.createWithFixedCurrentLimits());
        Network sender = CgmesTestModels.cgmesRoundTrip(EurostagTutorialExample1Factory.createWithFixedCurrentLimits());
        String baseId = eqModel(receiver).getId();
        CgmesDifferenceModel a = writeSupersedes(sender, record(sender, n -> n.getLine(LINE_1).setR(4.0)), "urn:uuid:eq-a", baseId);

        CgmesDifferenceImport.apply(receiver, CgmesDifferenceImport.plan(receiver, a, FAIL), ReportNode.NO_OP);

        assertEquals(4.0, receiver.getLine(LINE_1).getR());
        assertEquals("urn:uuid:eq-a", eqModel(receiver).getId());
        assertEquals(Set.of(baseId), eqModel(receiver).getSupersedes());

        CgmesDifferenceModel b = writeSupersedes(sender, record(sender, n -> n.getLine(LINE_1).setR(5.0)), "urn:uuid:eq-b", "urn:uuid:eq-a");
        CgmesDifferenceImport.apply(receiver, CgmesDifferenceImport.plan(receiver, b, FAIL), ReportNode.NO_OP);

        assertEquals(5.0, receiver.getLine(LINE_1).getR());
        assertEquals("urn:uuid:eq-b", eqModel(receiver).getId());
        assertEquals(Set.of("urn:uuid:eq-a"), eqModel(receiver).getSupersedes());

        // A difference that supersedes an older EQ model fails, also with IGNORE
        CgmesDifferenceModel old = writeSupersedes(sender, record(sender, n -> n.getLine(LINE_1).setR(6.0)), "urn:uuid:eq-c", baseId);
        PowsyblException e = assertThrows(PowsyblException.class,
            () -> CgmesDifferenceImport.plan(receiver, old, SshExportedIdentifiables.UnsupportedChangeBehavior.IGNORE));
        assertTrue(e.getMessage().contains("but the EQ model of the network is urn:uuid:eq-b"), e.getMessage());
        assertEquals(5.0, receiver.getLine(LINE_1).getR());
    }

    // The EQ gives only the total g and b of a line: a changed total goes half to each side, as in the import. The other values do not change
    @Test
    void changedTotalOfALineGoesHalfToEachSide() {
        Network receiver = network(EurostagTutorialExample1Factory::createWithFixedCurrentLimits, 100, CgmesTopologyKind.NODE_BREAKER);
        Network sender = network(EurostagTutorialExample1Factory::createWithFixedCurrentLimits, 100, CgmesTopologyKind.NODE_BREAKER);
        List.of(receiver, sender).forEach(n -> n.getLine(LINE_1).setG1(1e-5).setG2(0.0).setB1(1e-4).setB2(1e-4));
        CgmesDifferenceModel difference = write(sender, record(sender, n -> n.getLine(LINE_1).setR(4.0).setB1(5e-4)));

        CgmesDifferenceImport.apply(receiver, CgmesDifferenceImport.plan(receiver, difference, FAIL), ReportNode.NO_OP);

        Line line = receiver.getLine(LINE_1);
        assertEquals(4.0, line.getR());
        assertEquals(3e-4, line.getB1(), 1e-15);
        assertEquals(line.getB1(), line.getB2());
        assertEquals(1e-5, line.getG1());
        assertEquals(0.0, line.getG2());
    }

    // The apply sets only the EQ values: the state variables keep their values, and the other variants get the new EQ values
    @Test
    void applyKeepsTheStateVariablesAndChangesAllTheVariants() {
        Network receiver = network(EurostagTutorialExample1Factory::createWithFixedCurrentLimits, 100, CgmesTopologyKind.NODE_BREAKER);
        Network sender = network(EurostagTutorialExample1Factory::createWithFixedCurrentLimits, 100, CgmesTopologyKind.NODE_BREAKER);
        Line line = receiver.getLine(LINE_1);
        line.getTerminal1().setP(300.0);
        Bus bus = line.getTerminal1().getBusView().getBus();
        bus.setV(400.0).setAngle(1.0);
        receiver.getVariantManager().cloneVariant(receiver.getVariantManager().getWorkingVariantId(), "other");
        CgmesDifferenceModel difference = write(sender, record(sender, n -> n.getLine(LINE_1).setR(4.0)));

        CgmesDifferenceImport.apply(receiver, CgmesDifferenceImport.plan(receiver, difference, FAIL), ReportNode.NO_OP);

        Line lineAfter = receiver.getLine(LINE_1);
        Bus busAfter = lineAfter.getTerminal1().getBusView().getBus();
        assertEquals(300.0, lineAfter.getTerminal1().getP());
        assertEquals(400.0, busAfter.getV());
        assertEquals(1.0, busAfter.getAngle());
        receiver.getVariantManager().setWorkingVariant("other");
        assertEquals(4.0, line.getR());
    }

    // Strict mode: a changed value that the apply does not set fails before any change. The plan of a difference gives no such value
    @Test
    void valueThatTheApplyDoesNotSetFails() {
        Network receiver = network(EurostagTutorialExample1Factory::createWithFixedCurrentLimits, 100, CgmesTopologyKind.NODE_BREAKER);
        Network sender = network(EurostagTutorialExample1Factory::createWithFixedCurrentLimits, 100, CgmesTopologyKind.NODE_BREAKER);
        CgmesDifferenceModel difference = write(sender, record(sender, n -> n.getLine(LINE_1).setR(4.0)));
        CgmesObject reverse = CgmesObject.builder("ACLineSegment", LINE_1).literal("ACLineSegment.r", "3").literal("Conductor.length", "1").build();
        CgmesObject forward = CgmesObject.builder("ACLineSegment", LINE_1).literal("ACLineSegment.r", "4").literal("Conductor.length", "2").build();
        CgmesDifferencePlan plan = new CgmesDifferencePlan(difference, List.of(new CgmesObjectChange(reverse, forward)));
        String before = CgmesTestModels.xiidm(receiver);

        PowsyblException e = assertThrows(PowsyblException.class, () -> CgmesDifferenceImport.apply(receiver, plan, ReportNode.NO_OP));

        assertTrue(e.getMessage().startsWith("The difference model " + difference.header().getId()
            + " can not be imported: the apply can not set Conductor.length of the ACLineSegment " + LINE_1), e.getMessage());
        assertEquals(before, CgmesTestModels.xiidm(receiver));
    }

    // The voltage limits of the difference are not valid in IIDM: the undo sets back the line resistance that the apply set before
    @Test
    void failedApplyLeavesTheNetworkUnchanged() {
        Network receiver = network(EurostagTutorialExample1Factory::createWithFixedCurrentLimits, 100, CgmesTopologyKind.NODE_BREAKER);
        Network sender = network(EurostagTutorialExample1Factory::createWithFixedCurrentLimits, 100, CgmesTopologyKind.NODE_BREAKER);
        CgmesDifferenceModel exported = write(sender, record(sender, n -> {
            n.getLine(LINE_1).setR(4.0);
            n.getVoltageLevel("VLHV1").setLowVoltageLimit(380.0).setHighVoltageLimit(420.0);
        }));
        List<CgmesStatement> forward = exported.forward().stream()
            .map(s -> s.predicate().equals(CgmesNames.VOLTAGE_LEVEL_HIGH_VOLTAGE_LIMIT) ? new CgmesStatement(s.subject(), s.predicate(), "300", false) : s)
            .toList();
        CgmesDifferenceModel difference = new CgmesDifferenceModel(exported.header(), null, null, exported.reverse(), forward);
        CgmesDifferencePlan plan = CgmesDifferenceImport.plan(receiver, difference, FAIL);
        String before = CgmesTestModels.xiidm(receiver);
        CgmesMetadataModel eqModel = eqModel(receiver);

        PowsyblException e = assertThrows(PowsyblException.class, () -> CgmesDifferenceImport.apply(receiver, plan, ReportNode.NO_OP));

        assertTrue(e.getMessage().contains("can not be imported: the EQ apply fails"), e.getMessage());
        assertEquals(0, e.getSuppressed().length);
        assertEquals(before, CgmesTestModels.xiidm(receiver));
        assertSame(eqModel, eqModel(receiver));
    }

    private static CgmesMetadataModel eqModel(Network network) {
        return network.getExtension(CgmesMetadataModels.class).getModelForSubset(CgmesSubset.EQUIPMENT).orElseThrow();
    }

    /**
     * Write the EQ difference of the events with the given superseded EQ model, and read it.
     */
    private static CgmesDifferenceModel writeSupersedes(Network network, List<NetworkEvent> events, String eqModelId) {
        return writeSupersedes(network, events, null, eqModelId);
    }

    /**
     * Write the EQ difference of the events with the given id, or the id of the export if null, and the given superseded EQ model, and read it.
     */
    private static CgmesDifferenceModel writeSupersedes(Network network, List<NetworkEvent> events, String id, String eqModelId) {
        CgmesExportContext context = new CgmesExportContext(network).setEqDifferenceEvents(events, FAIL);
        CgmesMetadataModel model = CgmesExport.initializeModelForExport(network, CgmesSubset.EQUIPMENT, context, true, true);
        if (id != null) {
            model.setId(id);
        }
        model.clearSupersedes().addSupersedes(eqModelId);
        StringWriter stringWriter = new StringWriter();
        try {
            EquipmentExport.write(network, XmlUtil.initializeWriter(true, "    ", stringWriter), context, model);
        } catch (XMLStreamException e) {
            throw new AssertionError(e);
        }
        return CgmesDifferenceXmlReader.read(new ByteArrayInputStream(stringWriter.toString().getBytes(StandardCharsets.UTF_8)));
    }

    /**
     * All the EQ objects that an EQ difference can change, in the order of the export.
     */
    private static List<CgmesObject> eqObjects(Network network) {
        List<CgmesObject> objects = new ArrayList<>();
        List<Identifiable<?>> identifiables = new ArrayList<>();
        network.getLines().forEach(identifiables::add);
        network.getBoundaryLines(BoundaryLineFilter.ALL).forEach(identifiables::add);
        network.getTwoWindingsTransformers().forEach(identifiables::add);
        network.getThreeWindingsTransformers().forEach(identifiables::add);
        network.getVoltageLevels().forEach(identifiables::add);
        try {
            EquipmentExport.exportObjects(network, identifiables, objects::add, new CgmesExportContext(network));
        } catch (XMLStreamException e) {
            throw new AssertionError(e);
        }
        return objects;
    }

    /**
     * The target values of the plan that the EQ export of the network does not give after the apply (D2, only in the tests).
     * The comparison is that of {@link CgmesDifferenceImport#plan}.
     */
    private static List<String> mismatches(Network network, CgmesDifferencePlan plan) {
        List<CgmesStatement> forward = plan.changes().stream().flatMap(change -> change.forwardStatements().stream()).toList();
        EqDifferenceStatements currentObjects = EqDifferenceStatements.of(network, new CgmesExportContext(network), List.of(), forward);
        List<String> mismatches = new ArrayList<>();
        for (CgmesObjectChange change : plan.changes()) {
            CgmesObject target = change.forward();
            Map<String, String> values = new HashMap<>();
            currentObjects.current(target.subject()).properties().forEach(p -> values.put(p.predicate(), p.object()));
            for (CgmesProperty property : target.properties()) {
                if (!CgmesProperty.sameObject(property.object(), values.get(property.predicate()))) {
                    mismatches.add(target.type() + " " + target.subject() + " " + property.predicate() + ": target " + property.object()
                        + ", network " + values.get(property.predicate()));
                }
            }
        }
        return mismatches;
    }
}
