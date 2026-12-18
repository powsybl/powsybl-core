/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.conversion.export;

import com.powsybl.cgmes.conversion.CgmesExport;
import com.powsybl.cgmes.extensions.CgmesTopologyKind;
import com.powsybl.cgmes.model.CgmesMetadataModel;
import com.powsybl.cgmes.model.CgmesNames;
import com.powsybl.cgmes.model.CgmesSubset;
import com.powsybl.cgmes.model.statement.CgmesDifference;
import com.powsybl.cgmes.model.statement.CgmesObject;
import com.powsybl.cgmes.model.statement.CgmesObjectChange;
import com.powsybl.cgmes.model.statement.CgmesProperty;
import com.powsybl.cgmes.model.statement.DeferredCgmesObjectSink;
import com.powsybl.commons.PowsyblException;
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
import java.io.StringWriter;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static com.powsybl.cgmes.conversion.export.SshExportedIdentifiables.UnsupportedChangeBehavior.FAIL;
import static com.powsybl.cgmes.conversion.export.SshExportedIdentifiables.UnsupportedChangeBehavior.IGNORE;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The difference of the EQ data of the recorded changes: the objects before and after the changes.
 * The expected objects come from the EQ objects of two networks, built by the same factory, without and with the changes.
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
class EquipmentDifferenceExportTest {

    private static final String LINE_1 = "NHV1_NHV2_1";
    private static final String LINE_2 = "NHV1_NHV2_2";
    private static final Map<Integer, String> TATL_NAMES = Map.of(600, "10'", 60, "1'", 0, "N/A");
    private static final String TATL_600 = "TATL_600_OLT_sim1";
    private static final String TATL_900 = "TATL_900_OLT_sim1";

    @Test
    void contextWithoutDifferenceEvents() {
        CgmesExportContext context = new CgmesExportContext(EurostagTutorialExample1Factory.create());
        assertFalse(context.isEqDifferenceExport());
        assertTrue(context.getEqDifferenceEvents().isEmpty());
        assertNull(context.getEqDifferenceUnsupportedChangeBehavior());
    }

    @Test
    void contextWithDifferenceEvents() {
        Network network = EurostagTutorialExample1Factory.create();
        List<NetworkEvent> events = record(network, n -> n.getLine(LINE_1).setR(5.0));
        CgmesExportContext context = new CgmesExportContext(network).setEqDifferenceEvents(events, IGNORE);
        assertTrue(context.isEqDifferenceExport());
        assertEquals(events, context.getEqDifferenceEvents());
        assertEquals(IGNORE, context.getEqDifferenceUnsupportedChangeBehavior());
        assertFalse(context.isSshDifferenceExport());
    }

    @Test
    void exportDifferenceNeedsTheEvents() {
        Network network = EurostagTutorialExample1Factory.create();
        CgmesExportContext context = new CgmesExportContext(network);
        PowsyblException e = assertThrows(PowsyblException.class, () -> EquipmentExport.exportDifference(network, context));
        assertEquals("The context has no events of an EQ difference", e.getMessage());
    }

    static Stream<Arguments> supportedChanges() {
        Supplier<Network> eurostag = EurostagTutorialExample1Factory::createWithFixedCurrentLimits;
        Supplier<Network> threeWindings = ThreeWindingsTransformerNetworkFactory::createWithCurrentLimits;
        List<Arguments> cases = List.of(
            Arguments.of("line r and x", eurostag, (Consumer<Network>) n -> n.getLine(LINE_1).setR(4.0).setX(40.0), Set.of("ACLineSegment")),
            Arguments.of("line g1 and b2", eurostag, (Consumer<Network>) n -> n.getLine(LINE_1).setG1(1e-5).setB2(2e-4), Set.of("ACLineSegment")),
            Arguments.of("boundary line r, x, g and b", (Supplier<Network>) BoundaryLineNetworkFactory::create,
                (Consumer<Network>) n -> n.getBoundaryLine("BL").setR(2.0).setX(20.0).setG(1e-5).setB(1e-4), Set.of("ACLineSegment")),
            Arguments.of("two windings transformer r, x, g and b", eurostag,
                (Consumer<Network>) n -> n.getTwoWindingsTransformer("NGEN_NHV1").setR(0.3).setX(12.0).setG(1e-6).setB(1e-5), Set.of("PowerTransformerEnd")),
            Arguments.of("three windings transformer leg", threeWindings,
                (Consumer<Network>) n -> n.getThreeWindingsTransformer("3WT").getLeg2().setR(0.5).setB(1e-6), Set.of("PowerTransformerEnd")),
            Arguments.of("voltage limits", eurostag,
                (Consumer<Network>) n -> n.getVoltageLevel("VLHV1").setLowVoltageLimit(380.0).setHighVoltageLimit(420.0), Set.of("VoltageLevel")),
            Arguments.of("PATL", eurostag, (Consumer<Network>) n -> currentLimits1(n.getLine(LINE_1)).setPermanentLimit(600.0), Set.of("CurrentLimit")),
            Arguments.of("TATL value", eurostag, (Consumer<Network>) n -> currentLimits2(n.getLine(LINE_1)).setTemporaryLimitValue(60, 1600.0), Set.of("CurrentLimit")),
            Arguments.of("limits of a two windings transformer", eurostag,
                (Consumer<Network>) n -> n.getTwoWindingsTransformer("NGEN_NHV1").getCurrentLimits2().orElseThrow().setPermanentLimit(900.0), Set.of("CurrentLimit")),
            Arguments.of("limits of a three windings transformer leg", threeWindings,
                (Consumer<Network>) n -> n.getThreeWindingsTransformer("3WT").getLeg2().getCurrentLimits().orElseThrow().setPermanentLimit(1000.0), Set.of("CurrentLimit")),
            Arguments.of("limits of a tie line", (Supplier<Network>) EurostagTutorialExample1Factory::createWithFixedCurrentLimitsOnBoundaryLines,
                (Consumer<Network>) n -> n.getTieLine("NHV1_NHV2_1").getBoundaryLine1().getCurrentLimits().orElseThrow().setPermanentLimit(600.0), Set.of("CurrentLimit")),
            Arguments.of("ActivePowerLimit", (Supplier<Network>) EurostagTutorialExample1Factory::createWithFixedLimits,
                (Consumer<Network>) n -> n.getLine(LINE_1).getActivePowerLimits1().orElseThrow().setPermanentLimit(600.0), Set.of("ActivePowerLimit")),
            Arguments.of("ApparentPowerLimit", (Supplier<Network>) EurostagTutorialExample1Factory::createWithFixedLimits,
                (Consumer<Network>) n -> n.getLine(LINE_1).getApparentPowerLimits2().orElseThrow().setTemporaryLimitValue(60, 1600.0), Set.of("ApparentPowerLimit")));
        List<Arguments> arguments = new ArrayList<>();
        for (int cimVersion : List.of(16, 100)) {
            for (CgmesTopologyKind topologyKind : List.of(CgmesTopologyKind.BUS_BRANCH, CgmesTopologyKind.NODE_BREAKER)) {
                for (Arguments c : cases) {
                    Object[] a = c.get();
                    // A CGMES 2.4 bus-branch EQ export writes no power limits
                    boolean powerLimit = ((Set<?>) a[3]).contains("ActivePowerLimit") || ((Set<?>) a[3]).contains("ApparentPowerLimit");
                    if (!(powerLimit && cimVersion == 16 && topologyKind == CgmesTopologyKind.BUS_BRANCH)) {
                        arguments.add(Arguments.of(a[0], a[1], a[2], a[3], cimVersion, topologyKind));
                    }
                }
            }
        }
        return arguments.stream();
    }

    // Each changed object has its object before the changes as reverse and its object after the changes as forward
    @ParameterizedTest(name = "{0}, cim {4}, {5}")
    @MethodSource("supportedChanges")
    void supportedChangeHasTheObjectsBeforeAndAfterTheChange(String description, Supplier<Network> factory, Consumer<Network> change,
                                                            Set<String> changedClasses, int cimVersion, CgmesTopologyKind topologyKind) {
        Network before = withTwoWindingsTransformerLimits(factory.get());
        Network changed = withTwoWindingsTransformerLimits(factory.get());
        List<NetworkEvent> events = record(changed, change);

        CgmesDifference difference = EquipmentExport.exportDifference(changed, context(changed, cimVersion, topologyKind).setEqDifferenceEvents(events, FAIL));

        List<CgmesObjectChange> expected = changes(eqObjects(before, context(before, cimVersion, topologyKind)), eqObjects(changed, context(changed, cimVersion, topologyKind)));
        assertFalse(expected.isEmpty());
        assertEquals(changedClasses, new HashSet<>(expected.stream().map(c -> c.forward().type()).toList()));
        assertEquals(expected, difference.changes());
    }

    /**
     * Add current limits to the side 2 of the transformer NGEN_NHV1, if the network has it, before the recording of the changes.
     */
    private static Network withTwoWindingsTransformerLimits(Network network) {
        TwoWindingsTransformer twt = network.getTwoWindingsTransformer("NGEN_NHV1");
        if (twt != null && twt.getCurrentLimits2().isEmpty()) {
            twt.getOrCreateSelectedOperationalLimitsGroup2().newCurrentLimits().setPermanentLimit(800.0).add();
        }
        return network;
    }

    @Test
    void changeAndUndoGiveAnEmptyDifference() {
        Network network = EurostagTutorialExample1Factory.createWithFixedCurrentLimits();
        List<NetworkEvent> events = record(network, n -> {
            n.getLine(LINE_1).setR(n.getLine(LINE_1).getR() + 1.0);
            n.getLine(LINE_1).setR(n.getLine(LINE_1).getR() - 1.0);
            currentLimits1(n.getLine(LINE_1)).setPermanentLimit(600.0);
            currentLimits1(n.getLine(LINE_1)).setPermanentLimit(500.0);
        });

        assertTrue(exportDifference(network, events, FAIL).changes().isEmpty());
    }

    // The changes of a limits group that the export does not write are in no EQ object
    @Test
    void changeOfALimitsGroupThatTheExportDoesNotWrite() {
        Network network = EurostagTutorialExample1Factory.createWithFixedCurrentLimits();
        network.getLine(LINE_1).newOperationalLimitsGroup1("OTHER").newCurrentLimits().setPermanentLimit(400.0).add();
        List<NetworkEvent> events = record(network, n -> n.getLine(LINE_1).getOperationalLimitsGroup1("OTHER").orElseThrow()
            .getCurrentLimits().orElseThrow().setPermanentLimit(450.0));

        CgmesExportContext selectedGroups = context(network, 100, CgmesTopologyKind.NODE_BREAKER).setExportAllLimitsGroup(false).setEqDifferenceEvents(events, FAIL);
        assertTrue(EquipmentExport.exportDifference(network, selectedGroups).changes().isEmpty());

        CgmesExportContext allGroups = context(network, 100, CgmesTopologyKind.NODE_BREAKER).setExportAllLimitsGroup(true).setEqDifferenceEvents(events, FAIL);
        List<CgmesObjectChange> changes = EquipmentExport.exportDifference(network, allGroups).changes();
        assertEquals(1, changes.size());
        assertEquals("CurrentLimit", changes.get(0).forward().type());
    }

    // A new duration of a TATL removes the old limit value and adds the new one.
    // No other limit has the durations 600 and 900: the type of 600 is removed, and the type of 900 is added
    @ParameterizedTest(name = "cim {0}")
    @MethodSource("cimVersions")
    void newDurationOfATemporaryLimit(int cimVersion) {
        Network before = EurostagTutorialExample1Factory.createWithFixedCurrentLimits();
        Network changed = EurostagTutorialExample1Factory.createWithFixedCurrentLimits();
        List<NetworkEvent> events = record(changed, n -> newDuration(n, 900, 1200.0));
        CgmesExportContext context = context(changed, cimVersion, CgmesTopologyKind.NODE_BREAKER);

        CgmesDifference difference = EquipmentExport.exportDifference(changed, context.setEqDifferenceEvents(events, FAIL));

        Map<String, CgmesObject> objectsBefore = eqObjects(before, context(before, cimVersion, CgmesTopologyKind.NODE_BREAKER));
        Map<String, CgmesObject> objectsAfter = eqObjects(changed, context);
        assertEquals(List.of(
            CgmesObjectChange.addition(withMasterResourceId(objectsAfter.get(TATL_900), cimVersion)),
            CgmesObjectChange.addition(withMasterResourceId(objectsAfter.get(limitValueId(objectsAfter, 900)), cimVersion)),
            CgmesObjectChange.removal(withMasterResourceId(objectsBefore.get(TATL_600), cimVersion)),
            CgmesObjectChange.removal(withMasterResourceId(objectsBefore.get(limitValueId(objectsBefore, 600)), cimVersion))
        ), difference.changes());
        assertEquals(EquipmentWriter.limitTypeKind("tatl", context), objectsAfter.get(TATL_900).properties().stream()
            .filter(p -> context.getCim().getEuNamespace().equals(p.namespace())).findFirst().orElseThrow().object());
    }

    static Stream<Arguments> cimVersions() {
        return Stream.of(Arguments.of(16), Arguments.of(100));
    }

    // The line NHV1_NHV2_2 has a TATL of 1200 s: its type is not added
    @Test
    void newDurationThatAnotherLimitHas() {
        Network before = EurostagTutorialExample1Factory.createWithFixedCurrentLimits();
        Network changed = EurostagTutorialExample1Factory.createWithFixedCurrentLimits();
        List<NetworkEvent> events = record(changed, n -> newDuration(n, 1200, 1200.0));

        CgmesDifference difference = exportDifference(changed, events, FAIL);

        Map<String, CgmesObject> objectsBefore = eqObjects(before, context(before, 100, CgmesTopologyKind.NODE_BREAKER));
        Map<String, CgmesObject> objectsAfter = eqObjects(changed, context(changed, 100, CgmesTopologyKind.NODE_BREAKER));
        assertEquals(List.of(
            CgmesObjectChange.addition(withMasterResourceId(objectsAfter.get(limitValueId(objectsAfter, 1200)), 100)),
            CgmesObjectChange.removal(withMasterResourceId(objectsBefore.get(TATL_600), 100)),
            CgmesObjectChange.removal(withMasterResourceId(objectsBefore.get(limitValueId(objectsBefore, 600)), 100))
        ), difference.changes());
    }

    // The old values of the limits are the values of the replaced limits object, with the changes before the replacement
    @Test
    void valueChangesBeforeAndAfterANewDuration() {
        Network before = EurostagTutorialExample1Factory.createWithFixedCurrentLimits();
        Network changed = EurostagTutorialExample1Factory.createWithFixedCurrentLimits();
        List<NetworkEvent> events = record(changed, n -> {
            currentLimits2(n.getLine(LINE_1)).setTemporaryLimitValue(600, 1250.0);
            currentLimits2(n.getLine(LINE_1)).setPermanentLimit(1050.0);
            newDuration(n, 900, 1250.0);
            currentLimits2(n.getLine(LINE_1)).setTemporaryLimitValue(900, 1300.0);
            currentLimits2(n.getLine(LINE_1)).setPermanentLimit(1000.0);
        });

        CgmesDifference difference = exportDifference(changed, events, FAIL);

        Map<String, CgmesObject> objectsBefore = eqObjects(before, context(before, 100, CgmesTopologyKind.NODE_BREAKER));
        Map<String, CgmesObject> objectsAfter = eqObjects(changed, context(changed, 100, CgmesTopologyKind.NODE_BREAKER));
        String patl = limitValueId(objectsBefore, "PATL", 2);
        assertEquals(List.of(
            new CgmesObjectChange(objectsBefore.get(patl), objectsAfter.get(patl)),
            CgmesObjectChange.addition(withMasterResourceId(objectsAfter.get(TATL_900), 100)),
            CgmesObjectChange.addition(withMasterResourceId(objectsAfter.get(limitValueId(objectsAfter, 900)), 100)),
            CgmesObjectChange.removal(withMasterResourceId(objectsBefore.get(TATL_600), 100)),
            CgmesObjectChange.removal(withMasterResourceId(objectsBefore.get(limitValueId(objectsBefore, 600)), 100))
        ), difference.changes());
        assertEquals("1100", value(objectsBefore.get(patl)));
        assertEquals("1200", value(objectsBefore.get(limitValueId(objectsBefore, 600))));
        assertEquals("1300", value(objectsAfter.get(limitValueId(objectsAfter, 900))));
    }

    static Stream<Arguments> unsupportedChanges() {
        Supplier<Network> eurostag = EurostagTutorialExample1Factory::createWithFixedCurrentLimits;
        return Stream.of(
            Arguments.of("transformer rated voltage", eurostag, (Consumer<Network>) n -> n.getTwoWindingsTransformer("NGEN_NHV1").setRatedU1(25.0),
                "no EQ data of TWO_WINDINGS_TRANSFORMER in an EQ difference contains this value", 100, CgmesTopologyKind.NODE_BREAKER),
            Arguments.of("voltage level nominal voltage", eurostag, (Consumer<Network>) n -> n.getVoltageLevel("VLHV1").setNominalV(390.0),
                "no EQ data of VOLTAGE_LEVEL in an EQ difference contains this value", 100, CgmesTopologyKind.NODE_BREAKER),
            Arguments.of("load creation", eurostag, (Consumer<Network>) n -> n.getVoltageLevel("VLLOAD").newLoad().setId("NEW_LOAD").setBus("NLOAD").setP0(1.0).setQ0(0.0).add(),
                "only the changes of attributes can be exported", 100, CgmesTopologyKind.NODE_BREAKER),
            Arguments.of("ActivePowerLimit in CGMES 2.4 bus-branch", (Supplier<Network>) EurostagTutorialExample1Factory::createWithFixedLimits,
                (Consumer<Network>) n -> n.getLine(LINE_1).getActivePowerLimits1().orElseThrow().setPermanentLimit(600.0),
                "a CGMES 2.4 bus-branch EQ export writes no ActivePowerLimit and no ApparentPowerLimit", 16, CgmesTopologyKind.BUS_BRANCH),
            Arguments.of("TATL added", eurostag, (Consumer<Network>) n -> rebuildCurrentLimits2(n, List.of(600, 300, 60, 0), "10'"),
                "the changes add or remove a limit value", 100, CgmesTopologyKind.NODE_BREAKER),
            Arguments.of("TATL removed", eurostag, (Consumer<Network>) n -> rebuildCurrentLimits2(n, List.of(600, 0), "10'"),
                "the changes add or remove a limit value", 100, CgmesTopologyKind.NODE_BREAKER),
            Arguments.of("TATL renamed", eurostag, (Consumer<Network>) n -> rebuildCurrentLimits2(n, List.of(600, 60, 0), "11'"),
                "the changes change the name of the CurrentLimit", 100, CgmesTopologyKind.NODE_BREAKER),
            Arguments.of("current limits removed", eurostag, (Consumer<Network>) n -> n.getLine(LINE_1).getSelectedOperationalLimitsGroup2().orElseThrow().removeCurrentLimits(),
                "the changes add or remove a limit value", 100, CgmesTopologyKind.NODE_BREAKER),
            Arguments.of("selected limits group", eurostag, (Consumer<Network>) n -> {
                n.getLine(LINE_1).newOperationalLimitsGroup1("OTHER").newCurrentLimits().setPermanentLimit(400.0).add();
                n.getLine(LINE_1).setSelectedOperationalLimitsGroup1("OTHER");
            }, "The old value of limits1_CURRENT of " + LINE_1 + " is unknown", 100, CgmesTopologyKind.NODE_BREAKER));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("unsupportedChanges")
    void unsupportedChangeFailsOrIsIgnored(String description, Supplier<Network> factory, Consumer<Network> change, String reason,
                                           int cimVersion, CgmesTopologyKind topologyKind) {
        Network network = factory.get();
        List<NetworkEvent> events = record(network, change);

        PowsyblException e = assertThrows(PowsyblException.class,
            () -> EquipmentExport.exportDifference(network, context(network, cimVersion, topologyKind).setEqDifferenceEvents(events, FAIL)));
        assertTrue(e.getMessage().startsWith("Change can not be exported to an EQ difference: "), e.getMessage());
        assertTrue(e.getMessage().contains(reason), e.getMessage());

        CgmesExportContext ignore = context(network, cimVersion, topologyKind).setEqDifferenceEvents(events, IGNORE);
        assertTrue(EquipmentExport.exportDifference(network, ignore).changes().isEmpty());
    }

    @Test
    void ignoreKeepsTheSupportedChanges() {
        Network network = EurostagTutorialExample1Factory.createWithFixedCurrentLimits();
        List<NetworkEvent> events = record(network, n -> {
            n.getTwoWindingsTransformer("NGEN_NHV1").setRatedU1(25.0);
            n.getLine(LINE_2).setR(4.0);
            rebuildCurrentLimits2(n, List.of(600, 300, 60, 0), "10'");
        });

        List<CgmesObjectChange> changes = exportDifference(network, events, IGNORE).changes();

        assertEquals(List.of(LINE_2), changes.stream().map(CgmesObjectChange::subject).toList());
    }

    // One recorder holds SSH and EQ changes: each difference writes its own changes, and leaves the other ones
    @Test
    void sshAndEqChangesInTheSameEvents() {
        Network network = EurostagTutorialExample1Factory.createWithFixedCurrentLimits();
        List<NetworkEvent> events = record(network, n -> {
            n.getLoad("LOAD").setP0(610.0);
            n.getLine(LINE_1).setR(4.0);
            currentLimits1(n.getLine(LINE_1)).setPermanentLimit(600.0);
        });

        CgmesDifference ssh = SteadyStateHypothesisExport.exportDifference(network, new CgmesExportContext(network).setSshDifferenceEvents(events, FAIL));
        CgmesDifference eq = exportDifference(network, events, FAIL);

        assertEquals(List.of("EnergyConsumer"), ssh.changes().stream().map(c -> c.forward().type()).toList());
        assertEquals(List.of("ACLineSegment", "CurrentLimit"), eq.changes().stream().map(c -> c.forward().type()).toList());
    }

    @Test
    void changeOfAVariantDependentValueOnAnotherVariant() {
        Network network = EurostagTutorialExample1Factory.createWithFixedCurrentLimits();
        String initial = network.getVariantManager().getWorkingVariantId();
        network.getVariantManager().cloneVariant(initial, "other");
        List<NetworkEvent> events = record(network, n -> {
            n.getVariantManager().setWorkingVariant("other");
            n.getLoad("LOAD").setP0(610.0);
            n.getVariantManager().setWorkingVariant(initial);
        });

        PowsyblException e = assertThrows(PowsyblException.class, () -> exportDifference(network, events, FAIL));
        assertTrue(e.getMessage().contains("the EQ data does not depend on the variant, but the change was recorded on variant other"), e.getMessage());
    }

    @Test
    void changeOfARemovedIdentifiable() {
        Network network = EurostagTutorialExample1Factory.createWithFixedCurrentLimits();
        List<NetworkEvent> events = record(network, n -> {
            n.getLine(LINE_1).setR(4.0);
            n.getLine(LINE_1).remove();
        });

        PowsyblException e = assertThrows(PowsyblException.class, () -> exportDifference(network, events, FAIL));
        assertTrue(e.getMessage().contains("the network has no identifiable with id " + LINE_1), e.getMessage());
    }

    @Test
    void capabilities() {
        Map<String, Set<String>> capabilities = EqExportedIdentifiables.capabilities();
        assertEquals(Set.of("BoundaryLine", "Line", "ThreeWindingsTransformer", "TwoWindingsTransformer", "VoltageLevel"), capabilities.keySet());
        assertEquals(Set.of("lowVoltageLimit", "highVoltageLimit"), capabilities.get("VoltageLevel"));
        assertTrue(capabilities.get("ThreeWindingsTransformer").containsAll(Set.of("leg.r", "limits_APPARENT_POWER.temporaryLimit.value", "limits_CURRENT")));
        assertEquals("leg.r", EqExportedIdentifiables.capability("leg2.r"));
        assertEquals("limits_CURRENT.permanentLimit", EqExportedIdentifiables.capability("limits1_CURRENT.permanentLimit"));
        assertEquals("limits_ACTIVE_POWER", EqExportedIdentifiables.capability("limits_ACTIVE_POWER"));
        assertEquals("ratedU1", EqExportedIdentifiables.capability("ratedU1"));
    }

    @Test
    void writeDifferenceModel() throws XMLStreamException {
        Network network = EurostagTutorialExample1Factory.createWithFixedCurrentLimits();
        List<NetworkEvent> events = record(network, n -> n.getLine(LINE_1).setR(4.0));

        String nodeBreaker = write(network, context(network, 16, CgmesTopologyKind.NODE_BREAKER).setEqDifferenceEvents(events, FAIL), "urn:uuid:eq");
        String busBranch = write(network, context(network, 16, CgmesTopologyKind.BUS_BRANCH).setEqDifferenceEvents(events, FAIL), "urn:uuid:eq");

        assertTrue(nodeBreaker.contains("<dm:DifferenceModel"), nodeBreaker);
        assertTrue(nodeBreaker.contains("<md:Model.Supersedes rdf:resource=\"urn:uuid:eq\"/>"), nodeBreaker);
        assertTrue(nodeBreaker.contains("http://entsoe.eu/CIM/EquipmentCore/3/1"), nodeBreaker);
        assertTrue(nodeBreaker.contains("http://entsoe.eu/CIM/EquipmentOperation/3/1"), nodeBreaker);
        assertTrue(nodeBreaker.contains("<rdf:Description rdf:about=\"#_" + LINE_1 + "\">"), nodeBreaker);
        assertTrue(nodeBreaker.contains("<cim:ACLineSegment.r>4</cim:ACLineSegment.r>"), nodeBreaker);
        assertFalse(busBranch.contains("http://entsoe.eu/CIM/EquipmentOperation/3/1"), busBranch);
    }

    // An added or removed object is written with its class, its mRID and the kind of the limit type in the eu namespace
    @Test
    void writeNewDuration() throws XMLStreamException {
        Network network = EurostagTutorialExample1Factory.createWithFixedCurrentLimits();
        List<NetworkEvent> events = record(network, n -> newDuration(n, 900, 1200.0));

        String eq = write(network, context(network, 100, CgmesTopologyKind.NODE_BREAKER).setEqDifferenceEvents(events, FAIL), "urn:uuid:eq");

        String forward = eq.substring(eq.indexOf("<dm:forwardDifferences"));
        String reverse = eq.substring(eq.indexOf("<dm:reverseDifferences"), eq.indexOf("<dm:forwardDifferences"));
        assertTrue(forward.contains("<cim:OperationalLimitType rdf:about=\"#_" + TATL_900 + "\">"), forward);
        assertTrue(forward.contains("<cim:IdentifiedObject.mRID>" + TATL_900 + "</cim:IdentifiedObject.mRID>"), forward);
        assertTrue(forward.contains("<eu:OperationalLimitType.kind rdf:resource=\"http://iec.ch/TC57/CIM100-European#LimitKind.tatl\"/>"), forward);
        assertTrue(forward.contains("<cim:CurrentLimit rdf:about="), forward);
        assertTrue(reverse.contains("<cim:OperationalLimitType rdf:about=\"#_" + TATL_600 + "\">"), reverse);
        assertFalse(eq.contains("rdf:Description"), eq);
    }

    @Test
    void differenceWithoutSupersededModelIsNotWritten() {
        Network network = EurostagTutorialExample1Factory.createWithFixedCurrentLimits();
        List<NetworkEvent> events = record(network, n -> n.getLine(LINE_1).setR(4.0));
        CgmesExportContext context = context(network, 100, CgmesTopologyKind.NODE_BREAKER).setEqDifferenceEvents(events, FAIL);
        CgmesMetadataModel model = CgmesExport.initializeModelForExport(network, CgmesSubset.EQUIPMENT, context, true, true);
        StringWriter stringWriter = new StringWriter();

        PowsyblException e = assertThrows(PowsyblException.class,
            () -> EquipmentExport.write(network, XmlUtil.initializeWriter(true, "    ", stringWriter), context, model));

        assertTrue(e.getMessage().startsWith("The EQ difference can not be exported: its header has no superseded model."), e.getMessage());
        assertFalse(stringWriter.toString().contains("rdf:RDF"), stringWriter.toString());
    }

    // Without events, the EQ file is the full model of the EQ export
    @Test
    void writeFullModel() throws XMLStreamException {
        Network network = EurostagTutorialExample1Factory.createWithFixedCurrentLimits();
        CgmesExportContext context = context(network, 100, CgmesTopologyKind.NODE_BREAKER);
        StringWriter expected = new StringWriter();
        new EquipmentExport(network, new EquipmentWriter(XmlUtil.initializeWriter(true, "    ", expected), context), context)
            .write(CgmesExport.initializeModelForExport(network, CgmesSubset.EQUIPMENT, context, true, false));

        String eq = write(network, context, null);

        assertEquals(expected.toString().replaceAll("<md:Model.created>.*</md:Model.created>", ""),
            eq.replaceAll("<md:Model.created>.*</md:Model.created>", ""));
    }

    private static String write(Network network, CgmesExportContext context, String supersedes) throws XMLStreamException {
        CgmesMetadataModel model = CgmesExport.initializeModelForExport(network, CgmesSubset.EQUIPMENT, context, true, supersedes != null);
        if (supersedes != null) {
            model.addSupersedes(supersedes);
        }
        StringWriter stringWriter = new StringWriter();
        EquipmentExport.write(network, XmlUtil.initializeWriter(true, "    ", stringWriter), context, model);
        return stringWriter.toString();
    }

    private static CurrentLimits currentLimits1(Line line) {
        return line.getCurrentLimits1().orElseThrow();
    }

    private static CurrentLimits currentLimits2(Line line) {
        return line.getCurrentLimits2().orElseThrow();
    }

    /**
     * A new limits object for the side 2 of the line NHV1_NHV2_1, with a new duration instead of 600 s.
     */
    private static void newDuration(Network network, int duration, double value) {
        network.getLine(LINE_1).getSelectedOperationalLimitsGroup2().orElseThrow().newCurrentLimits()
            .setPermanentLimit(1100)
            .beginTemporaryLimit().setName("10'").setAcceptableDuration(duration).setValue(value).endTemporaryLimit()
            .beginTemporaryLimit().setName("1'").setAcceptableDuration(60).setValue(1500).endTemporaryLimit()
            .beginTemporaryLimit().setName("N/A").setAcceptableDuration(0).setValue(Double.MAX_VALUE).endTemporaryLimit()
            .add();
    }

    /**
     * A new limits object for the side 2 of the line NHV1_NHV2_1, with the given durations. The first one has the given name.
     */
    private static void rebuildCurrentLimits2(Network network, List<Integer> durations, String firstName) {
        CurrentLimitsAdder adder = network.getLine(LINE_1).getSelectedOperationalLimitsGroup2().orElseThrow().newCurrentLimits().setPermanentLimit(1100);
        double value = 1200;
        for (int duration : durations) {
            adder.beginTemporaryLimit().setName(duration == durations.get(0) ? firstName : TATL_NAMES.getOrDefault(duration, "TATL " + duration))
                .setAcceptableDuration(duration).setValue(value).endTemporaryLimit();
            value += 100;
        }
        adder.add();
    }

    private static List<NetworkEvent> record(Network network, Consumer<Network> changes) {
        NetworkEventRecorder recorder = new NetworkEventRecorder();
        network.addListener(recorder);
        changes.accept(network);
        network.removeListener(recorder);
        return List.copyOf(recorder.getEvents());
    }

    private static CgmesExportContext context(Network network, int cimVersion, CgmesTopologyKind topologyKind) {
        return new CgmesExportContext(network).setCimVersion(cimVersion).setTopologyKind(topologyKind);
    }

    private static CgmesDifference exportDifference(Network network, List<NetworkEvent> events, SshExportedIdentifiables.UnsupportedChangeBehavior behavior) {
        return EquipmentExport.exportDifference(network, context(network, 100, CgmesTopologyKind.NODE_BREAKER).setEqDifferenceEvents(events, behavior));
    }

    /**
     * The EQ objects of all the identifiables of the network that an EQ difference can change, by subject.
     */
    private static Map<String, CgmesObject> eqObjects(Network network, CgmesExportContext context) {
        List<Identifiable<?>> identifiables = new ArrayList<>();
        network.getLines().forEach(identifiables::add);
        network.getBoundaryLines(BoundaryLineFilter.ALL).forEach(identifiables::add);
        network.getTwoWindingsTransformers().forEach(identifiables::add);
        network.getThreeWindingsTransformers().forEach(identifiables::add);
        network.getVoltageLevels().forEach(identifiables::add);
        DeferredCgmesObjectSink sink = new DeferredCgmesObjectSink();
        try {
            EquipmentExport.exportObjects(network, identifiables, sink, context);
        } catch (XMLStreamException e) {
            throw new AssertionError(e);
        }
        Map<String, CgmesObject> objects = new LinkedHashMap<>();
        sink.getObjects().forEach(o -> objects.put(o.subject(), o));
        return objects;
    }

    /**
     * The changes of the objects that are in both maps and are not the same, in the order of the objects after the changes.
     */
    private static List<CgmesObjectChange> changes(Map<String, CgmesObject> before, Map<String, CgmesObject> after) {
        assertEquals(before.keySet(), after.keySet());
        return after.values().stream()
            .filter(o -> !before.get(o.subject()).sameAs(o))
            .map(o -> new CgmesObjectChange(before.get(o.subject()), o))
            .toList();
    }

    private static String limitValueId(Map<String, CgmesObject> objects, int duration) {
        return limitValueId(objects, "TATL_" + duration, 2);
    }

    /**
     * The subject of the limit value of the side of the line NHV1_NHV2_1 whose id ends with the given part.
     */
    private static String limitValueId(Map<String, CgmesObject> objects, String part, int side) {
        return objects.keySet().stream()
            .filter(subject -> subject.startsWith(LINE_1 + "_ACLS_T_" + side) && subject.endsWith("CurrentLimit_" + part + "_OLV"))
            .findFirst()
            .orElseThrow(() -> new AssertionError("No limit value " + part + " in " + objects.keySet()));
    }

    private static String value(CgmesObject limitValue) {
        return limitValue.properties().stream()
            .filter(p -> p.predicate().endsWith("alue"))
            .map(CgmesProperty::object)
            .findFirst()
            .orElse(null);
    }

    private static CgmesObject withMasterResourceId(CgmesObject cgmesObject, int cimVersion) {
        CgmesObject expected = cgmesObject;
        if (cimVersion == 100) {
            List<CgmesProperty> properties = new ArrayList<>();
            properties.add(new CgmesProperty(CgmesNames.MRID, cgmesObject.subject(), false));
            properties.addAll(cgmesObject.properties());
            expected = new CgmesObject(cgmesObject.subject(), cgmesObject.type(), properties);
        }
        return expected;
    }
}
