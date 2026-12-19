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
import com.powsybl.cgmes.conversion.export.EquipmentExport;
import com.powsybl.cgmes.extensions.CgmesMetadataModelsAdder;
import com.powsybl.cgmes.extensions.CgmesTopologyKind;
import com.powsybl.cgmes.extensions.CimCharacteristicsAdder;
import com.powsybl.cgmes.model.CgmesMetadataModel;
import com.powsybl.cgmes.model.CgmesMetadataModelImpl;
import com.powsybl.cgmes.model.CgmesNamespace;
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
import com.powsybl.iidm.network.CurrentLimits;
import com.powsybl.iidm.network.Line;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.NetworkEventRecorder;
import com.powsybl.iidm.network.TwoWindingsTransformer;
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
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static com.powsybl.cgmes.conversion.export.SshExportedIdentifiables.UnsupportedChangeBehavior.FAIL;
import static com.powsybl.cgmes.conversion.export.SshExportedIdentifiables.UnsupportedChangeBehavior.IGNORE;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The plan of the import of an EQ difference model. The difference is the EQ difference export of a copy of the network.
 * Each network is built in code, with its EQ model in the CGMES metadata.
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
class CgmesEqDifferencePlanTest {

    private static final String EQ_MODEL_ID = "urn:uuid:eq";
    private static final String LINE_1 = "NHV1_NHV2_1";
    private static final String UNSUPPORTED = "The difference model can not be imported: ";
    private static final String EQ_DOC = "See the section \"EQ difference export\"";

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
            Arguments.of("line g from zero", eurostag, (Consumer<Network>) n -> n.getLine(LINE_1).setG1(1e-5).setB2(2e-4), false),
            Arguments.of("line g to zero", lineWithG, (Consumer<Network>) n -> n.getLine(LINE_1).setG1(0.0), false),
            Arguments.of("boundary line r, x, g and b", (Supplier<Network>) BoundaryLineNetworkFactory::create,
                (Consumer<Network>) n -> n.getBoundaryLine("BL").setR(2.0).setX(20.0).setG(1e-5).setB(1e-4), false),
            Arguments.of("two windings transformer r, x, g and b", eurostag,
                (Consumer<Network>) n -> n.getTwoWindingsTransformer("NGEN_NHV1").setR(0.3).setX(12.0).setG(1e-6).setB(1e-5), false),
            Arguments.of("three windings transformer leg", threeWindings,
                (Consumer<Network>) n -> n.getThreeWindingsTransformer("3WT").getLeg2().setR(0.5).setB(1e-6), false),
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
                (Consumer<Network>) n -> n.getLine(LINE_1).getApparentPowerLimits2().orElseThrow().setTemporaryLimitValue(60, 1600.0), true),
            Arguments.of("new duration of a TATL", eurostag, (Consumer<Network>) n -> newDuration(n, 900), false),
            Arguments.of("new duration that another limit has", eurostag, (Consumer<Network>) n -> newDuration(n, 1200), false));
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

    // The plan of the EQ difference export gives the changes of the export
    @ParameterizedTest(name = "{0}, cim {3}, {4}")
    @MethodSource("supportedChanges")
    void planOfASupportedChange(String description, Supplier<Network> factory, Consumer<Network> change, int cimVersion, CgmesTopologyKind topologyKind) {
        Network receiver = network(factory, cimVersion, topologyKind);
        Network sender = network(factory, cimVersion, topologyKind);
        List<NetworkEvent> events = record(sender, change);
        List<CgmesObjectChange> exported = EquipmentExport.exportDifference(sender, new CgmesExportContext(sender).setEqDifferenceEvents(events, FAIL)).changes();
        String before = CgmesTestModels.iidmData(receiver);

        CgmesDifferencePlan plan = CgmesDifferenceImport.plan(receiver, write(sender, events), FAIL);

        assertFalse(exported.isEmpty());
        assertEquals(withoutUnderscore(exported), withoutUnderscore(plan.changes()));
        assertEquals(before, CgmesTestModels.iidmData(receiver));
    }

    // The receiver has another limit value with each duration, 600 s and 900 s: the plan neither adds nor removes a limit type
    @Test
    void newDurationWithTheLimitTypesOfTheReceiver() {
        Network receiver = network(EurostagTutorialExample1Factory::createWithFixedCurrentLimits, 100, CgmesTopologyKind.NODE_BREAKER);
        receiver.getTwoWindingsTransformer("NGEN_NHV1").getOrCreateSelectedOperationalLimitsGroup2().newCurrentLimits()
            .setPermanentLimit(800.0)
            .beginTemporaryLimit().setName("15'").setAcceptableDuration(900).setValue(900.0).endTemporaryLimit()
            .beginTemporaryLimit().setName("10'").setAcceptableDuration(600).setValue(1000.0).endTemporaryLimit()
            .add();
        Network sender = network(EurostagTutorialExample1Factory::createWithFixedCurrentLimits, 100, CgmesTopologyKind.NODE_BREAKER);
        List<NetworkEvent> events = record(sender, n -> newDuration(n, 900));
        CgmesDifferenceModel difference = write(sender, events);
        assertEquals(4, additionsAndRemovals(difference.forward()) + additionsAndRemovals(difference.reverse()));

        List<CgmesObjectChange> changes = CgmesDifferenceImport.plan(receiver, difference, FAIL).changes();

        assertEquals(2, changes.size());
        assertNull(changes.get(0).reverse());
        assertEquals("CurrentLimit", changes.get(0).forward().type());
        assertNull(changes.get(1).forward());
        assertEquals("CurrentLimit", changes.get(1).reverse().type());
    }

    private static long additionsAndRemovals(List<CgmesStatement> statements) {
        return statements.stream().filter(s -> CgmesStatement.TYPE.equals(s.predicate())).count();
    }

    @Test
    void wrongSupersedesFails() {
        Network network = network(EurostagTutorialExample1Factory::createWithFixedCurrentLimits, 100, CgmesTopologyKind.NODE_BREAKER);
        CgmesDifferenceModel difference = difference(network, Set.of("urn:uuid:other"), List.of(), List.of());

        PowsyblException e = assertThrows(PowsyblException.class, () -> CgmesDifferenceImport.plan(network, difference, IGNORE));

        assertEquals("The difference model urn:uuid:difference supersedes [urn:uuid:other], but the EQ model of the network is " + EQ_MODEL_ID,
            e.getMessage());
    }

    @Test
    void networkWithoutEqModelFails() {
        Network network = EurostagTutorialExample1Factory.createWithFixedCurrentLimits();
        CgmesDifferenceModel difference = difference(network, Set.of(EQ_MODEL_ID), List.of(), List.of());

        PowsyblException e = assertThrows(PowsyblException.class, () -> CgmesDifferenceImport.plan(network, difference, IGNORE));

        assertEquals("The difference model urn:uuid:difference can not be imported: the network sim1 has no EQ model in its CGMES metadata, "
            + "so the plan can not check the superseded model", e.getMessage());
    }

    // The receiver has another PATL than the sender before the change
    @Test
    void conflictFailsOrKeepsTheForwardWithIgnore() {
        Network receiver = network(EurostagTutorialExample1Factory::createWithFixedCurrentLimits, 100, CgmesTopologyKind.NODE_BREAKER);
        currentLimits1(receiver.getLine(LINE_1)).setPermanentLimit(550.0);
        Network sender = network(EurostagTutorialExample1Factory::createWithFixedCurrentLimits, 100, CgmesTopologyKind.NODE_BREAKER);
        CgmesDifferenceModel difference = write(sender, record(sender, n -> currentLimits1(n.getLine(LINE_1)).setPermanentLimit(600.0)));

        PowsyblException e = assertThrows(PowsyblException.class, () -> CgmesDifferenceImport.plan(receiver, difference, FAIL));
        assertTrue(e.getMessage().startsWith("Conflict in the difference model: the reverse values of CurrentLimit "), e.getMessage());
        assertTrue(e.getMessage().contains("CurrentLimit.normalValue: reverse 500, network 550"), e.getMessage());

        List<CgmesObjectChange> changes = CgmesDifferenceImport.plan(receiver, difference, IGNORE).changes();
        assertEquals(1, changes.size());
        assertEquals("550", value(changes.get(0).reverse(), "CurrentLimit.normalValue"));
        assertEquals("600", value(changes.get(0).forward(), "CurrentLimit.normalValue"));
    }

    // The sender has a gch that the receiver does not have: the reverse gch is a conflict
    @Test
    void conflictOfAnOptionalProperty() {
        Network receiver = network(EurostagTutorialExample1Factory::createWithFixedCurrentLimits, 100, CgmesTopologyKind.NODE_BREAKER);
        Network sender = network(EurostagTutorialExample1Factory::createWithFixedCurrentLimits, 100, CgmesTopologyKind.NODE_BREAKER);
        sender.getLine(LINE_1).setG1(1e-5);
        CgmesDifferenceModel difference = write(sender, record(sender, n -> n.getLine(LINE_1).setR(4.0)));

        PowsyblException e = assertThrows(PowsyblException.class, () -> CgmesDifferenceImport.plan(receiver, difference, FAIL));
        assertTrue(e.getMessage().contains("ACLineSegment.gch: reverse 0.00001, no network value"), e.getMessage());

        List<CgmesObjectChange> changes = CgmesDifferenceImport.plan(receiver, difference, IGNORE).changes();
        assertEquals(1, changes.size());
        assertNull(value(changes.get(0).reverse(), "ACLineSegment.gch"));
        assertEquals("0.00001", value(changes.get(0).forward(), "ACLineSegment.gch"));
        assertEquals("4", value(changes.get(0).forward(), "ACLineSegment.r"));
    }

    // The receiver has another limit value with the removed duration: the reverse values of the removed limit value are a conflict
    @Test
    void conflictOfARemovedLimitValue() {
        Network receiver = network(EurostagTutorialExample1Factory::createWithFixedCurrentLimits, 100, CgmesTopologyKind.NODE_BREAKER);
        currentLimits2(receiver.getLine(LINE_1)).setTemporaryLimitValue(600, 1250.0);
        Network sender = network(EurostagTutorialExample1Factory::createWithFixedCurrentLimits, 100, CgmesTopologyKind.NODE_BREAKER);
        CgmesDifferenceModel difference = write(sender, record(sender, n -> newDuration(n, 900)));

        PowsyblException e = assertThrows(PowsyblException.class, () -> CgmesDifferenceImport.plan(receiver, difference, FAIL));
        assertTrue(e.getMessage().contains("CurrentLimit.normalValue: reverse 1200, network 1250"), e.getMessage());

        assertEquals(4, CgmesDifferenceImport.plan(receiver, difference, IGNORE).changes().size());
    }

    static Stream<Arguments> unsupportedContent() {
        Consumer<Network> newDuration = n -> newDuration(n, 900);
        Consumer<Network> patl = n -> currentLimits1(n.getLine(LINE_1)).setPermanentLimit(600.0);
        Consumer<Network> lineR = n -> n.getLine(LINE_1).setR(4.0);
        String limitValue = "_" + LINE_1 + "_ACLS_T_2_DEFAULT_OLS_CurrentLimit_TATL_";
        return Stream.of(
            Arguments.of("added limit value without removal", newDuration,
                (Predicate<CgmesStatement>) s -> !(s.subject().startsWith(limitValue + "600")),
                List.<CgmesStatement>of(), List.<CgmesStatement>of(),
                "the difference does not replace each removed limit value by an added limit value of the same class and limit set"),
            Arguments.of("added limit value without its limit type", newDuration,
                (Predicate<CgmesStatement>) s -> !s.subject().startsWith("_TATL_900"),
                List.of(), List.of(),
                "the difference adds the limit value " + limitValue + "900_OLV with the limit type #_TATL_900_OLT_sim1, "
                    + "but the network does not have this limit type and the difference does not add it"),
            Arguments.of("added limit type with missing properties", lineR, (Predicate<CgmesStatement>) s -> true,
                List.of(), List.of(type("_TATL_900_OLT_sim1", "OperationalLimitType"), literal("_TATL_900_OLT_sim1", "IdentifiedObject.name", "TATL 900")),
                "the difference adds the OperationalLimitType _TATL_900_OLT_sim1 with the properties [IdentifiedObject.name]"),
            Arguments.of("added object of another class", lineR, (Predicate<CgmesStatement>) s -> true,
                List.of(), List.of(type("_NEW", "ACLineSegment"), literal("_NEW", "ACLineSegment.r", "1")),
                "the difference adds the object _NEW of class ACLineSegment"),
            Arguments.of("removed object of the network", lineR, (Predicate<CgmesStatement>) s -> true,
                List.of(type("_" + LINE_1, "ACLineSegment")), List.of(),
                "the difference removes the object _" + LINE_1 + " of class ACLineSegment"),
            Arguments.of("name of a limit value", patl, (Predicate<CgmesStatement>) s -> !s.predicate().equals("IdentifiedObject.name"),
                List.of(literal("_" + LINE_1 + "_ACLS_T_1_DEFAULT_OLS_CurrentLimit_PATL_OLV", "IdentifiedObject.name", "PATL")),
                List.of(literal("_" + LINE_1 + "_ACLS_T_1_DEFAULT_OLS_CurrentLimit_PATL_OLV", "IdentifiedObject.name", "Other")),
                "the difference changes CurrentLimit " + LINE_1 + "_ACLS_T_1_DEFAULT_OLS_CurrentLimit_PATL_OLV IdentifiedObject.name, "
                    + "but an EQ difference changes only the values of the limits, the impedances and the voltage limits"),
            Arguments.of("property outside the EQ export", lineR, (Predicate<CgmesStatement>) s -> true,
                List.of(literal("_" + LINE_1, "Conductor.length", "1")), List.of(literal("_" + LINE_1, "Conductor.length", "2")),
                "the EQ export writes no property Conductor.length for ACLineSegment _" + LINE_1),
            Arguments.of("property in another namespace", lineR, (Predicate<CgmesStatement>) s -> !s.predicate().equals("ACLineSegment.r"),
                List.of(new CgmesStatement("_" + LINE_1, "ACLineSegment.r", "3", false, CgmesNamespace.EU_NAMESPACE)),
                List.of(new CgmesStatement("_" + LINE_1, "ACLineSegment.r", "4", false, CgmesNamespace.EU_NAMESPACE)),
                "the property ACLineSegment.r of ACLineSegment _" + LINE_1 + " is in the namespace " + CgmesNamespace.EU_NAMESPACE
                    + ", but the export writes it in the namespace of CIM"));
    }

    // FAIL throws. IGNORE logs and leaves out the subject, or all the additions and removals
    @ParameterizedTest(name = "{0}")
    @MethodSource("unsupportedContent")
    void unsupportedContentFailsOrIsLeftOut(String description, Consumer<Network> change, Predicate<CgmesStatement> kept,
                                           List<CgmesStatement> otherReverse, List<CgmesStatement> otherForward, String reason) {
        Network receiver = network(EurostagTutorialExample1Factory::createWithFixedCurrentLimits, 100, CgmesTopologyKind.NODE_BREAKER);
        Network sender = network(EurostagTutorialExample1Factory::createWithFixedCurrentLimits, 100, CgmesTopologyKind.NODE_BREAKER);
        CgmesDifferenceModel exported = write(sender, record(sender, change));
        List<CgmesStatement> reverse = new ArrayList<>(exported.reverse().stream().filter(kept).toList());
        reverse.addAll(otherReverse);
        List<CgmesStatement> forward = new ArrayList<>(exported.forward().stream().filter(kept).toList());
        forward.addAll(otherForward);
        CgmesDifferenceModel difference = new CgmesDifferenceModel(exported.header(), null, null, reverse, forward);

        PowsyblException e = assertThrows(PowsyblException.class, () -> CgmesDifferenceImport.plan(receiver, difference, FAIL));
        assertTrue(e.getMessage().startsWith(UNSUPPORTED + reason), e.getMessage());
        assertTrue(e.getMessage().contains(EQ_DOC), e.getMessage());

        List<CgmesObjectChange> changes = CgmesDifferenceImport.plan(receiver, difference, IGNORE).changes();
        assertTrue(changes.stream().noneMatch(CgmesObjectChange::isAdditionOrRemoval), changes::toString);
    }

    @Test
    void sshProfileInAnEqDifferenceIsRefused() {
        Network network = network(EurostagTutorialExample1Factory::createWithFixedCurrentLimits, 100, CgmesTopologyKind.NODE_BREAKER);
        CgmesMetadataModel header = header(network, Set.of(EQ_MODEL_ID)).addProfiles(List.of(CgmesNamespace.CIM_100_SSH_PROFILE));
        CgmesDifferenceModel difference = new CgmesDifferenceModel(header, null, null, List.of(), List.of());

        PowsyblException e = assertThrows(PowsyblException.class, () -> CgmesDifferenceImport.plan(network, difference, FAIL));

        assertEquals(UNSUPPORTED + "the difference model has the profile " + CgmesNamespace.CIM_100_SSH_PROFILE + ", but the import supports only the EQ profiles ["
            + CgmesNamespace.CIM_100_EQ_PROFILE + ", " + CgmesNamespace.CIM_100_EQ_OPERATION_PROFILE + "] of the network. "
            + "The import supports only the content of the EQ difference export. See the section \"EQ difference export\" of the CGMES export documentation "
            + "(docs/grid_exchange_formats/cgmes/export.md).", e.getMessage());
    }

    @Test
    void applyOfAnEqDifferenceIsRefused() {
        Network receiver = network(EurostagTutorialExample1Factory::createWithFixedCurrentLimits, 100, CgmesTopologyKind.NODE_BREAKER);
        Network sender = network(EurostagTutorialExample1Factory::createWithFixedCurrentLimits, 100, CgmesTopologyKind.NODE_BREAKER);
        CgmesDifferenceModel difference = write(sender, record(sender, n -> n.getLine(LINE_1).setR(4.0)));
        CgmesDifferencePlan plan = CgmesDifferenceImport.plan(receiver, difference, FAIL);

        PowsyblException e = assertThrows(PowsyblException.class, () -> CgmesDifferenceImport.apply(receiver, plan, ReportNode.NO_OP));

        assertEquals("The difference model " + difference.header().getId()
            + " can not be imported: the apply supports only an SSH difference model, not an EQ difference model", e.getMessage());
        assertEquals(3.0, receiver.getLine(LINE_1).getR());
    }

    /**
     * A network of the factory, with the CIM version, the topology kind and the EQ model in its metadata, and current limits on the side 2
     * of the transformer NGEN_NHV1 if the network has it.
     */
    private static Network network(Supplier<Network> factory, int cimVersion, CgmesTopologyKind topologyKind) {
        Network network = factory.get();
        TwoWindingsTransformer twt = network.getTwoWindingsTransformer("NGEN_NHV1");
        if (twt != null && twt.getCurrentLimits2().isEmpty()) {
            twt.getOrCreateSelectedOperationalLimitsGroup2().newCurrentLimits().setPermanentLimit(800.0).add();
        }
        network.newExtension(CimCharacteristicsAdder.class).setCimVersion(cimVersion).setTopologyKind(topologyKind).add();
        network.newExtension(CgmesMetadataModelsAdder.class)
            .newModel()
            .setSubset(CgmesSubset.EQUIPMENT)
            .setId(EQ_MODEL_ID)
            .setVersion(1)
            .setModelingAuthoritySet("powsybl.org")
            .addProfile(eqProfile(network))
            .add()
            .add();
        return network;
    }

    private static String eqProfile(Network network) {
        return CgmesNamespace.getCim(new CgmesExportContext(network).getCimVersion()).getProfileUri("EQ");
    }

    private static List<NetworkEvent> record(Network network, Consumer<Network> changes) {
        NetworkEventRecorder recorder = new NetworkEventRecorder();
        network.addListener(recorder);
        changes.accept(network);
        network.removeListener(recorder);
        return List.copyOf(recorder.getEvents());
    }

    /**
     * Write the EQ difference of the events, and read it.
     */
    private static CgmesDifferenceModel write(Network network, List<NetworkEvent> events) {
        CgmesExportContext context = new CgmesExportContext(network).setEqDifferenceEvents(events, FAIL);
        CgmesMetadataModel model = CgmesExport.initializeModelForExport(network, CgmesSubset.EQUIPMENT, context, true, true);
        model.addSupersedes(EQ_MODEL_ID);
        StringWriter stringWriter = new StringWriter();
        try {
            EquipmentExport.write(network, XmlUtil.initializeWriter(true, "    ", stringWriter), context, model);
        } catch (XMLStreamException e) {
            throw new AssertionError(e);
        }
        return CgmesDifferenceXmlReader.read(new ByteArrayInputStream(stringWriter.toString().getBytes(StandardCharsets.UTF_8)));
    }

    private static CgmesMetadataModel header(Network network, Set<String> supersedes) {
        return new CgmesMetadataModelImpl(CgmesSubset.UNKNOWN, "powsybl.org")
            .setId("urn:uuid:difference")
            .setVersion(2)
            .addProfiles(List.of(eqProfile(network)))
            .addSupersedes(supersedes);
    }

    private static CgmesDifferenceModel difference(Network network, Set<String> supersedes, List<CgmesStatement> reverse, List<CgmesStatement> forward) {
        return new CgmesDifferenceModel(header(network, supersedes), null, null, reverse, forward);
    }

    private static CgmesStatement literal(String subject, String predicate, String object) {
        return new CgmesStatement(subject, predicate, object, false);
    }

    private static CgmesStatement type(String subject, String type) {
        return new CgmesStatement(subject, CgmesStatement.TYPE, type, true);
    }

    private static String value(CgmesObject cgmesObject, String predicate) {
        return cgmesObject.properties().stream().filter(p -> p.predicate().equals(predicate)).findFirst().map(CgmesProperty::object).orElse(null);
    }

    /**
     * The changes with the subjects without their first "_". An added object has the subject of the difference, and the export has the id.
     */
    private static List<CgmesObjectChange> withoutUnderscore(List<CgmesObjectChange> changes) {
        return changes.stream()
            .map(c -> new CgmesObjectChange(withoutUnderscore(c.reverse()), withoutUnderscore(c.forward())))
            .toList();
    }

    private static CgmesObject withoutUnderscore(CgmesObject cgmesObject) {
        CgmesObject withoutUnderscore = cgmesObject;
        if (cgmesObject != null && cgmesObject.subject().startsWith("_")) {
            withoutUnderscore = new CgmesObject(cgmesObject.subject().substring(1), cgmesObject.type(), cgmesObject.properties());
        }
        return withoutUnderscore;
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
    private static void newDuration(Network network, int duration) {
        network.getLine(LINE_1).getSelectedOperationalLimitsGroup2().orElseThrow().newCurrentLimits()
            .setPermanentLimit(1100)
            .beginTemporaryLimit().setName("10'").setAcceptableDuration(duration).setValue(1200.0).endTemporaryLimit()
            .beginTemporaryLimit().setName("1'").setAcceptableDuration(60).setValue(1500).endTemporaryLimit()
            .beginTemporaryLimit().setName("N/A").setAcceptableDuration(0).setValue(Double.MAX_VALUE).endTemporaryLimit()
            .add();
    }
}
