/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.conversion.export;

import com.powsybl.cgmes.conversion.CgmesDifferenceImport;
import com.powsybl.cgmes.conversion.CgmesDifferencePlan;
import com.powsybl.cgmes.conversion.Conversion;
import com.powsybl.cgmes.conversion.export.SteadyStateHypothesisDifferencePlanTest.Exchange;
import com.powsybl.cgmes.extensions.CgmesMetadataModels;
import com.powsybl.cgmes.model.CgmesMetadataModel;
import com.powsybl.cgmes.model.CgmesMetadataModelImpl;
import com.powsybl.cgmes.model.CgmesNamespace;
import com.powsybl.cgmes.model.CgmesSubset;
import com.powsybl.cgmes.model.statement.CgmesDifference;
import com.powsybl.cgmes.model.statement.CgmesDifferenceModel;
import com.powsybl.cgmes.model.statement.CgmesDifferenceXmlReader;
import com.powsybl.cgmes.model.statement.CgmesObject;
import com.powsybl.cgmes.model.statement.CgmesProperty;
import com.powsybl.cgmes.model.statement.CgmesStatement;
import com.powsybl.commons.PowsyblException;
import com.powsybl.commons.report.ReportNode;
import com.powsybl.commons.xml.XmlUtil;
import com.powsybl.iidm.network.Identifiable;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.NetworkEventRecorder;
import com.powsybl.iidm.network.PhaseTapChanger;
import com.powsybl.iidm.network.TwoWindingsTransformer;
import com.powsybl.iidm.network.VoltageLevel;
import com.powsybl.iidm.network.VscConverterStation;
import com.powsybl.iidm.network.regulation.RegulationMode;
import com.powsybl.iidm.network.test.EurostagTutorialExample1Factory;
import com.powsybl.iidm.serde.NetworkSerDe;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static com.powsybl.cgmes.conversion.export.SshExportedIdentifiables.UnsupportedChangeBehavior.FAIL;
import static com.powsybl.cgmes.conversion.export.SshExportedIdentifiables.UnsupportedChangeBehavior.IGNORE;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The apply of the SSH difference export of a sender, on a receiver in the same state, gives the IIDM data of the sender.
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
class SteadyStateHypothesisDifferenceApplyTest {

    private static final String DIFFERENCE_ID = "urn:uuid:difference";
    private static final String UNDO_ID = "urn:uuid:undo";
    private static final String VSC_REGULATION_MODE = "VscConverterStation.VoltageRegulation.RegulationMode";

    /**
     * The changes that the swapped difference does not undo, and the reason.
     */
    private static final Map<String, String> NO_UNDO = Map.of(VSC_REGULATION_MODE,
        "the import gives a voltage regulation with the terminal of the station and a target value, but the SSH update gives a local voltage regulation");

    /**
     * The CGMES metadata in the XIIDM: the apply gives the network the SSH model of the difference, so the tests compare it apart.
     */
    private static final Pattern METADATA = Pattern.compile("\\s*<cmm:cgmesMetadataModels>.*?</cmm:cgmesMetadataModels>", Pattern.DOTALL);

    private static String iidmDataWithoutMetadata(Network network) {
        return METADATA.matcher(CgmesTestModels.iidmData(network)).replaceAll("");
    }

    static Stream<Arguments> supportedChangesWithUndo() {
        return SteadyStateHypothesisDifferencePlanTest.supportedChangesWithDifferenceRoundTrip()
            .filter(arguments -> !NO_UNDO.containsKey((String) arguments.get()[0]));
    }

    private static String sshModelId(Network network) {
        return network.getExtension(CgmesMetadataModels.class).getModelForSubset(CgmesSubset.STEADY_STATE_HYPOTHESIS).orElseThrow().getId();
    }

    private static CgmesDifferenceModel statements(Exchange exchange) {
        return new CgmesDifferenceModel(exchange.header(), null, null,
            exchange.difference().reverseStatements(), exchange.difference().forwardStatements());
    }

    private static void planAndApply(Network network, CgmesDifferenceModel difference) {
        CgmesDifferenceImport.apply(network, CgmesDifferenceImport.plan(network, difference, FAIL), ReportNode.NO_OP);
    }

    /**
     * The difference with the reverse and the forward swapped. It supersedes the difference.
     */
    private static CgmesDifferenceModel undo(Exchange exchange) {
        CgmesMetadataModel undoHeader = new CgmesMetadataModelImpl(CgmesSubset.STEADY_STATE_HYPOTHESIS, exchange.header().getModelingAuthoritySet())
            .setId(UNDO_ID)
            .setVersion(exchange.header().getVersion() + 1)
            .addProfiles(exchange.header().getProfiles())
            .addSupersedes(Set.of(DIFFERENCE_ID));
        return new CgmesDifferenceModel(undoHeader, null, null,
            exchange.difference().forwardStatements(), exchange.difference().reverseStatements());
    }

    /**
     * The receiver applies the statements of the difference of the sender, with no XML file of the difference.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("com.powsybl.cgmes.conversion.export.SteadyStateHypothesisDifferencePlanTest#supportedChangesWithDifferenceRoundTrip")
    void applyOfTheStatementsGivesTheDataOfTheSender(String description, Supplier<Network> networkSupplier,
                                                     Function<Network, SshExportedIdentifiablesTest.Change> changeBuilder) {
        Exchange exchange = SteadyStateHypothesisDifferencePlanTest.exchange(networkSupplier, changeBuilder);
        assertNotEquals(iidmDataWithoutMetadata(exchange.sender()), iidmDataWithoutMetadata(exchange.receiver()), "The change gives no difference");

        planAndApply(exchange.receiver(), statements(exchange));

        assertEquals(iidmDataWithoutMetadata(exchange.sender()), iidmDataWithoutMetadata(exchange.receiver()));
        assertEquals(DIFFERENCE_ID, sshModelId(exchange.receiver()));
    }

    /**
     * The receiver applies the file of the difference of the sender, read by {@link CgmesDifferenceXmlReader}.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("com.powsybl.cgmes.conversion.export.SteadyStateHypothesisDifferencePlanTest#supportedChangesWithDifferenceRoundTrip")
    void applyOfTheFileGivesTheDataOfTheSender(String description, Supplier<Network> networkSupplier,
                                               Function<Network, SshExportedIdentifiablesTest.Change> changeBuilder) throws XMLStreamException {
        Exchange exchange = SteadyStateHypothesisDifferencePlanTest.exchange(networkSupplier, changeBuilder);
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        XMLStreamWriter writer = XmlUtil.initializeWriter(true, "    ", os);
        SteadyStateHypothesisExport.write(exchange.sender(), writer, exchange.context(), exchange.header());
        writer.close();
        CgmesDifferenceModel difference = CgmesDifferenceXmlReader.read(new ByteArrayInputStream(os.toByteArray()));

        planAndApply(exchange.receiver(), difference);

        assertEquals(iidmDataWithoutMetadata(exchange.sender()), iidmDataWithoutMetadata(exchange.receiver()));
        assertEquals(DIFFERENCE_ID, sshModelId(exchange.receiver()));
    }

    /**
     * The difference, then the swapped difference, give the network of before.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("supportedChangesWithUndo")
    void swappedDifferenceGivesTheNetworkOfBefore(String description, Supplier<Network> networkSupplier,
                                                  Function<Network, SshExportedIdentifiablesTest.Change> changeBuilder) {
        Exchange exchange = SteadyStateHypothesisDifferencePlanTest.exchange(networkSupplier, changeBuilder);
        String before = iidmDataWithoutMetadata(exchange.receiver());
        planAndApply(exchange.receiver(), statements(exchange));

        planAndApply(exchange.receiver(), undo(exchange));

        assertEquals(before, iidmDataWithoutMetadata(exchange.receiver()));
        assertEquals(UNDO_ID, sshModelId(exchange.receiver()));
    }

    /**
     * A failure in the middle of the update leaves the whole XIIDM of the receiver unchanged.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("com.powsybl.cgmes.conversion.export.SteadyStateHypothesisDifferencePlanTest#supportedChangesWithDifferenceRoundTrip")
    void failureInTheUpdateLeavesTheReceiverUnchanged(String description, Supplier<Network> networkSupplier,
                                                      Function<Network, SshExportedIdentifiablesTest.Change> changeBuilder) {
        Exchange exchange = SteadyStateHypothesisDifferencePlanTest.exchange(networkSupplier, changeBuilder);
        Network receiver = exchange.receiver();
        CgmesDifferencePlan plan = CgmesDifferenceImport.plan(receiver, statements(exchange), FAIL);
        String before = CgmesTestModels.xiidm(receiver);
        ReportNode failingReportNode = CgmesTestModels.failingReportNode(new PowsyblException("Failure in the update"));

        assertThrows(PowsyblException.class, () -> CgmesDifferenceImport.apply(receiver, plan, failingReportNode));

        assertEquals(before, CgmesTestModels.xiidm(receiver));
    }

    /**
     * The case of {@link #NO_UNDO}: the swapped difference gives a local voltage regulation with no terminal and no target value.
     */
    @Test
    @SuppressWarnings("unchecked")
    void swappedRegulationModeOfAVscGivesALocalVoltageRegulation() {
        Object[] arguments = SteadyStateHypothesisDifferencePlanTest.supportedChangesWithDifferenceRoundTrip()
            .map(Arguments::get)
            .filter(a -> a[0].equals(VSC_REGULATION_MODE))
            .findFirst()
            .orElseThrow();
        Exchange exchange = SteadyStateHypothesisDifferencePlanTest.exchange((Supplier<Network>) arguments[1],
            (Function<Network, SshExportedIdentifiablesTest.Change>) arguments[2]);
        VscConverterStation before = exchange.receiver().getVscConverterStations().iterator().next();
        assertSame(before.getTerminal(), before.getVoltageRegulation().getTerminal());
        assertEquals(400.0, before.getVoltageRegulation().getTargetValue());

        planAndApply(exchange.receiver(), statements(exchange));
        planAndApply(exchange.receiver(), undo(exchange));

        VscConverterStation after = exchange.receiver().getVscConverterStations().iterator().next();
        assertEquals(RegulationMode.VOLTAGE, after.getVoltageRegulation().getMode());
        assertNull(after.getVoltageRegulation().getTerminal());
        assertTrue(Double.isNaN(after.getVoltageRegulation().getTargetValue()));
        assertEquals(400.0, after.getLocalTargetV());
    }

    /**
     * A receiver that records the events of the apply exports the same difference again, with {@code IGNORE}:
     * the event of the removal of the CGMES metadata is not supported.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("com.powsybl.cgmes.conversion.export.SteadyStateHypothesisDifferencePlanTest#supportedChangesWithDifferenceRoundTrip")
    void recordedApplyGivesTheSameDifference(String description, Supplier<Network> networkSupplier,
                                             Function<Network, SshExportedIdentifiablesTest.Change> changeBuilder) {
        Exchange exchange = SteadyStateHypothesisDifferencePlanTest.exchange(networkSupplier, changeBuilder);
        Network receiver = exchange.receiver();
        NetworkEventRecorder recorder = new NetworkEventRecorder();
        receiver.addListener(recorder);

        planAndApply(receiver, statements(exchange));

        receiver.removeListener(recorder);
        CgmesExportContext failContext = new CgmesExportContext(receiver).setSshDifferenceEvents(recorder.getEvents(), FAIL);
        PowsyblException e = assertThrows(PowsyblException.class, () -> SteadyStateHypothesisExport.exportDifference(receiver, failContext));
        assertTrue(e.getMessage().contains("ExtensionRemovalNetworkEvent[id=" + receiver.getId() + ", extensionName=cgmesMetadataModels"), e.getMessage());
        CgmesExportContext ignoreContext = new CgmesExportContext(receiver).setSshDifferenceEvents(recorder.getEvents(), IGNORE);
        CgmesDifference difference = SteadyStateHypothesisExport.exportDifference(receiver, ignoreContext);
        assertEquals(exchange.difference().changes(), difference.changes());
    }

    // The guard of the strict update: the check after the apply finds a value that the update does not apply with no exception

    /**
     * The values of each numeric property of the guard: values at the limits.
     */
    private static final List<String> LIMIT_VALUES = List.of("-99999", "-1", "0", "1.5", "99999");

    private static final String NODE_BREAKER = "in a node-breaker voltage level, the update ignores the terminals of the switches and of the busbar sections";
    private static final String NO_ATTRIBUTE = "the IIDM model has no attribute for this property";
    private static final String ONE_REGULATION_FLAG = "the IIDM model has one regulating flag for RegulatingControl.enabled and the controlEnabled of the equipment";
    private static final String OPERATING_MODE = "the SSH export gives the operating mode from the sign of p: the IIDM model has no attribute for it";
    private static final String SIMPLIFIED_DC_MODEL = "the simplified DC model gives the values of the converters from the HVDC line";
    private static final String ROUNDED_STEP = "the update rounds the step to an integer";

    /**
     * The known silent cases of the guard, and their reason: an IIDM type, a CGMES class and a property, with a value if only this value is silent.
     */
    private static final Map<String, String> KNOWN_SILENT_CASES = Map.ofEntries(
        Map.entry("HVDC_CONVERTER_STATION CsConverter ACDCConverter.targetPpcc", SIMPLIFIED_DC_MODEL),
        Map.entry("HVDC_CONVERTER_STATION CsConverter ACDCConverter.targetUdc", SIMPLIFIED_DC_MODEL),
        Map.entry("HVDC_CONVERTER_STATION CsConverter ACDCConverter.p", SIMPLIFIED_DC_MODEL),
        Map.entry("HVDC_CONVERTER_STATION VsConverter ACDCConverter.targetPpcc", SIMPLIFIED_DC_MODEL),
        Map.entry("HVDC_CONVERTER_STATION VsConverter ACDCConverter.targetUdc", SIMPLIFIED_DC_MODEL),
        Map.entry("HVDC_CONVERTER_STATION VsConverter ACDCConverter.p", SIMPLIFIED_DC_MODEL),
        Map.entry("HVDC_CONVERTER_STATION CsConverter ACDCConverter.q", SIMPLIFIED_DC_MODEL),
        Map.entry("HVDC_CONVERTER_STATION CsConverter CsConverter.targetAlpha", NO_ATTRIBUTE),
        Map.entry("HVDC_CONVERTER_STATION CsConverter CsConverter.targetGamma", NO_ATTRIBUTE),
        Map.entry("HVDC_CONVERTER_STATION CsConverter CsConverter.targetIdc", NO_ATTRIBUTE),
        Map.entry("HVDC_CONVERTER_STATION VsConverter VsConverter.droop", NO_ATTRIBUTE),
        Map.entry("HVDC_CONVERTER_STATION VsConverter VsConverter.droopCompensation", NO_ATTRIBUTE),
        Map.entry("HVDC_CONVERTER_STATION VsConverter VsConverter.qShare", NO_ATTRIBUTE),
        Map.entry("HVDC_CONVERTER_STATION VsConverter VsConverter.targetQpcc", SIMPLIFIED_DC_MODEL),
        Map.entry("HVDC_CONVERTER_STATION VsConverter VsConverter.targetUpcc", SIMPLIFIED_DC_MODEL),
        Map.entry("HVDC_LINE CsConverter ACDCConverter.targetPpcc", SIMPLIFIED_DC_MODEL),
        Map.entry("HVDC_LINE CsConverter ACDCConverter.targetUdc", SIMPLIFIED_DC_MODEL),
        Map.entry("HVDC_LINE CsConverter ACDCConverter.p", SIMPLIFIED_DC_MODEL),
        Map.entry("HVDC_LINE VsConverter ACDCConverter.targetPpcc", SIMPLIFIED_DC_MODEL),
        Map.entry("HVDC_LINE VsConverter ACDCConverter.targetUdc", SIMPLIFIED_DC_MODEL),
        Map.entry("HVDC_LINE VsConverter ACDCConverter.p", SIMPLIFIED_DC_MODEL),
        Map.entry("HVDC_LINE CsConverter ACDCConverter.q", SIMPLIFIED_DC_MODEL),
        Map.entry("HVDC_LINE CsConverter CsConverter.targetAlpha", NO_ATTRIBUTE),
        Map.entry("HVDC_LINE CsConverter CsConverter.targetGamma", NO_ATTRIBUTE),
        Map.entry("HVDC_LINE CsConverter CsConverter.targetIdc", NO_ATTRIBUTE),
        Map.entry("HVDC_LINE VsConverter VsConverter.droop", NO_ATTRIBUTE),
        Map.entry("HVDC_LINE VsConverter VsConverter.droopCompensation", NO_ATTRIBUTE),
        Map.entry("HVDC_LINE VsConverter VsConverter.qShare", NO_ATTRIBUTE),
        Map.entry("HVDC_LINE VsConverter VsConverter.targetQpcc", SIMPLIFIED_DC_MODEL),
        Map.entry("HVDC_LINE VsConverter VsConverter.targetUpcc", SIMPLIFIED_DC_MODEL),
        Map.entry("HVDC_LINE DCTerminal ACDCTerminal.connected", SIMPLIFIED_DC_MODEL),
        Map.entry("SWITCH Terminal ACDCTerminal.connected", NODE_BREAKER),
        Map.entry("BUSBAR_SECTION Terminal ACDCTerminal.connected", NODE_BREAKER),
        Map.entry("TWO_WINDINGS_TRANSFORMER RatioTapChanger TapChanger.controlEnabled", ONE_REGULATION_FLAG),
        Map.entry("TWO_WINDINGS_TRANSFORMER PhaseTapChangerTabular TapChanger.controlEnabled", ONE_REGULATION_FLAG),
        Map.entry("THREE_WINDINGS_TRANSFORMER RatioTapChanger TapChanger.controlEnabled", ONE_REGULATION_FLAG),
        Map.entry("THREE_WINDINGS_TRANSFORMER PhaseTapChangerTabular TapChanger.controlEnabled", ONE_REGULATION_FLAG),
        Map.entry("TWO_WINDINGS_TRANSFORMER TapChangerControl RegulatingControl.discrete", NO_ATTRIBUTE),
        Map.entry("THREE_WINDINGS_TRANSFORMER TapChangerControl RegulatingControl.discrete", NO_ATTRIBUTE),
        Map.entry("STATIC_VAR_COMPENSATOR RegulatingControl RegulatingControl.discrete", NO_ATTRIBUTE),
        Map.entry("GENERATOR RegulatingControl RegulatingControl.discrete", NO_ATTRIBUTE),
        Map.entry("SHUNT_COMPENSATOR RegulatingControl RegulatingControl.discrete", NO_ATTRIBUTE),
        Map.entry("STATIC_VAR_COMPENSATOR RegulatingControl RegulatingControl.targetDeadband", NO_ATTRIBUTE),
        Map.entry("GENERATOR RegulatingControl RegulatingControl.targetDeadband", NO_ATTRIBUTE),
        Map.entry("GENERATOR SynchronousMachine RotatingMachine.p 1.5", OPERATING_MODE),
        Map.entry("GENERATOR SynchronousMachine RotatingMachine.p 99999", OPERATING_MODE),
        Map.entry("TWO_WINDINGS_TRANSFORMER RatioTapChanger TapChanger.step 1.5", ROUNDED_STEP),
        Map.entry("TWO_WINDINGS_TRANSFORMER PhaseTapChangerTabular TapChanger.step 1.5", ROUNDED_STEP),
        Map.entry("THREE_WINDINGS_TRANSFORMER RatioTapChanger TapChanger.step 1.5", ROUNDED_STEP)
    );

    /**
     * For each case of the guard, the apply fails, or the network has the target values after the apply.
     * Thus the update has no silent case, except the known ones. A known case that is no longer silent fails too.
     */
    @Test
    void valueAtTheLimitsFailsOrIsApplied() {
        List<String> silent = new ArrayList<>();
        Set<String> knownFound = new HashSet<>();
        forEachGuardCase(guardCase -> {
            CgmesDifferencePlan plan = appliedPlan(guardCase.network(), guardCase.difference().get());
            if (plan != null) {
                CgmesTestModels.mismatches(guardCase.network(), plan).stream()
                    .forEach(mismatch -> {
                        String knownKey = KNOWN_SILENT_CASES.containsKey(guardCase.key()) ? guardCase.key() : guardCase.key() + " " + guardCase.value();
                        if (KNOWN_SILENT_CASES.containsKey(knownKey)) {
                            knownFound.add(knownKey);
                        } else {
                            silent.add(guardCase.key() + " " + guardCase.value() + " (" + guardCase.identifiable().getId() + "): " + mismatch);
                        }
                    });
            }
        });

        assertAll(() -> assertEquals(List.of(), silent),
            () -> assertEquals(new TreeSet<>(KNOWN_SILENT_CASES.keySet()), new TreeSet<>(knownFound)));
    }

    /**
     * For each case of the guard, a failure at the end of the update leaves the whole XIIDM unchanged.
     * Thus the undo covers each attribute that the update changes in these cases.
     */
    @Test
    void valueAtTheLimitsIsUndoneAfterAFailure() {
        List<String> notUndone = new ArrayList<>();
        forEachGuardCase(guardCase -> {
            Network network = guardCase.network();
            CgmesDifferencePlan plan = plan(network, guardCase.difference().get());
            String before = xiidmOrFailure(network);
            if (plan != null && !plan.changes().isEmpty() && !before.startsWith(XIIDM_FAILURE)) {
                assertThrows(RuntimeException.class, () -> CgmesDifferenceImport.apply(network, plan,
                    CgmesTestModels.failingReportNode(new PowsyblException("Failure in the update"))));
                String after = xiidmOrFailure(network);
                if (!before.equals(after)) {
                    notUndone.add(guardCase.key() + " " + guardCase.value() + " (" + guardCase.identifiable().getId() + ")"
                        + (after.startsWith(XIIDM_FAILURE) ? ": " + after : ""));
                }
            }
        });

        assertEquals(List.of(), notUndone);
    }

    private static final String XIIDM_FAILURE = "the XIIDM export fails: ";

    /**
     * The whole XIIDM of the network, or the message of the failure of its export.
     */
    @SuppressWarnings("checkstyle:IllegalCatchError") // A network that the undo leaves broken is a case of the test
    private static String xiidmOrFailure(Network network) {
        String xiidm;
        try {
            xiidm = CgmesTestModels.xiidm(network);
        } catch (RuntimeException e) {
            xiidm = XIIDM_FAILURE + e.getMessage();
        }
        return xiidm;
    }

    /**
     * A case of the guard: a difference for an identifiable of the network.
     */
    private record GuardCase(Network network, Identifiable<?> identifiable, String key, String value,
                             Supplier<CgmesDifferenceModel> difference) {
    }

    private static final String ALL_REGULATION_FLAGS_ON = "all regulation flags on";

    /**
     * The cases of the guard, each on a copy of its network, on the first object of each IIDM type and CGMES class:
     * each literal property of the SSH export at each value at the limits,
     * and all the regulation flags of an identifiable on together, for example two tap changers of a transformer.
     */
    private static void forEachGuardCase(Consumer<GuardCase> consumer) {
        Set<String> tested = new HashSet<>();
        guardNetworks().forEach(network -> {
            for (Identifiable<?> identifiable : List.copyOf(network.getIdentifiables())) {
                for (CgmesObject cgmesObject : sshObjects(network, identifiable)) {
                    cgmesObject.properties().stream()
                        .filter(property -> !property.resource() && tested.add(key(identifiable, cgmesObject, property.predicate())))
                        .forEach(property -> limitValues(property.object()).forEach(value -> {
                            Network copy = NetworkSerDe.copy(network);
                            Identifiable<?> copied = copy.getIdentifiable(identifiable.getId());
                            consumer.accept(new GuardCase(copy, copied, key(identifiable, cgmesObject, property.predicate()), value,
                                () -> limitDifference(copy, copied, cgmesObject.subject(), property.predicate(), value)));
                        }));
                }
                if (!regulationFlags(network, identifiable, "false").isEmpty() && tested.add(identifiable.getType() + " " + ALL_REGULATION_FLAGS_ON)) {
                    Network copy = NetworkSerDe.copy(network);
                    Identifiable<?> copied = copy.getIdentifiable(identifiable.getId());
                    consumer.accept(new GuardCase(copy, copied, identifiable.getType() + " " + ALL_REGULATION_FLAGS_ON, "true",
                        () -> flagsOnDifference(copy, copied)));
                }
            }
        });
    }

    /**
     * The networks of the guard: a network with regulating equipment, a network with an equivalent injection,
     * then the networks of the supported changes.
     */
    @SuppressWarnings("unchecked")
    private static Stream<Network> guardNetworks() {
        Stream<Network> supportedChanges = SshExportedIdentifiablesTest.supportedChangesWithRoundTrip().map(arguments -> {
            Network base = ((Supplier<Network>) arguments.get()[1]).get();
            ((Function<Network, SshExportedIdentifiablesTest.Change>) arguments.get()[2]).apply(base);
            return CgmesTestModels.cgmesRoundTrip(base);
        });
        return Stream.concat(Stream.of(regulatingNetwork(), equivalentInjectionNetwork()), supportedChanges);
    }

    /**
     * Eurostag with a regulating shunt compensator and a regulating static var compensator at the generator bus,
     * and a regulating phase tap changer on NHV2_NLOAD, whose ratio tap changer does not regulate.
     */
    private static Network regulatingNetwork() {
        Network base = EurostagTutorialExample1Factory.create();
        VoltageLevel vlgen = base.getVoltageLevel(EurostagTutorialExample1Factory.VLGEN);
        vlgen.newShuntCompensator()
            .setId("SHUNT")
            .setBus(EurostagTutorialExample1Factory.NGEN)
            .setConnectableBus(EurostagTutorialExample1Factory.NGEN)
            .setSectionCount(1)
            .newVoltageRegulation()
                .withMode(RegulationMode.VOLTAGE)
                .withRegulating(true)
                .withTargetDeadband(0.5)
                .add()
            .setLocalTargetV(24.5)
            .newLinearModel()
                .setMaximumSectionCount(2)
                .setBPerSection(1e-5)
                .add()
            .add();
        vlgen.newStaticVarCompensator()
            .setId("SVC")
            .setBus(EurostagTutorialExample1Factory.NGEN)
            .setConnectableBus(EurostagTutorialExample1Factory.NGEN)
            .setBmin(-5e-2)
            .setBmax(5e-2)
            .newVoltageRegulation()
                .withMode(RegulationMode.VOLTAGE)
                .withRegulating(true)
                .add()
            .setLocalTargetV(24.5)
            .add();
        TwoWindingsTransformer transformer = base.getTwoWindingsTransformer("NHV2_NLOAD");
        transformer.getRatioTapChanger().getVoltageRegulation().setRegulating(false);
        transformer.newPhaseTapChanger()
            .setTapPosition(1)
            .setLowTapPosition(0)
            .setRegulating(true)
            .setRegulationMode(PhaseTapChanger.RegulationMode.ACTIVE_POWER_CONTROL)
            .setRegulationTerminal(transformer.getTerminal2())
            .setRegulationValue(100)
            .setTargetDeadband(0)
            .beginStep().setR(0).setX(0).setG(0).setB(0).setAlpha(-5).setRho(1).endStep()
            .beginStep().setR(0).setX(0).setG(0).setB(0).setAlpha(0).setRho(1).endStep()
            .beginStep().setR(0).setX(0).setG(0).setB(0).setAlpha(5).setRho(1).endStep()
            .add();
        return CgmesTestModels.cgmesRoundTrip(base);
    }

    /**
     * Eurostag with the generator exported as an equivalent injection.
     */
    private static Network equivalentInjectionNetwork() {
        Network base = EurostagTutorialExample1Factory.create();
        base.getGenerator(EurostagTutorialExample1Factory.GENERATOR_ID).setProperty(Conversion.PROPERTY_CGMES_ORIGINAL_CLASS, "EquivalentInjection");
        return CgmesTestModels.cgmesRoundTrip(base);
    }

    /**
     * The regulation flags of the SSH export of the identifiable with the given value: subject and predicate.
     */
    private static List<CgmesStatement> regulationFlags(Network network, Identifiable<?> identifiable, String value) {
        return sshObjects(network, identifiable).stream()
            .flatMap(o -> o.properties().stream()
                .filter(p -> (p.predicate().endsWith(".controlEnabled") || p.predicate().equals("RegulatingControl.enabled")) && value.equals(p.object()))
                .map(p -> new CgmesStatement(o.subject(), p.predicate(), p.object(), false)))
            .toList();
    }

    /**
     * The difference that turns on all the regulation flags of the identifiable that are off.
     */
    private static CgmesDifferenceModel flagsOnDifference(Network network, Identifiable<?> identifiable) {
        List<CgmesStatement> reverse = regulationFlags(network, identifiable, "false");
        return difference(network, reverse, reverse.stream().map(s -> new CgmesStatement(s.subject(), s.predicate(), "true", false)).toList());
    }

    /**
     * The IIDM type, the CGMES class and the property.
     */
    private static String key(Identifiable<?> identifiable, CgmesObject cgmesObject, String predicate) {
        return identifiable.getType() + " " + cgmesObject.type() + " " + predicate;
    }

    private static List<CgmesObject> sshObjects(Network network, Identifiable<?> identifiable) {
        List<CgmesObject> objects = new ArrayList<>();
        SteadyStateHypothesisExport.export(network, objects::add, new CgmesExportContext(network).setSshExportedIdentifiables(List.of(identifiable)));
        return objects;
    }

    private static List<String> limitValues(String current) {
        return "true".equals(current) || "false".equals(current) ? List.of("true", "false") : LIMIT_VALUES;
    }

    /**
     * The difference that changes the property from its current value to the given value, or null if the SSH export has no current value.
     */
    private static CgmesDifferenceModel limitDifference(Network network, Identifiable<?> identifiable, String subject, String predicate, String value) {
        String current = currentValue(network, identifiable, subject, predicate);
        CgmesDifferenceModel difference = null;
        if (current != null) {
            difference = difference(network, List.of(new CgmesStatement(subject, predicate, current, false)),
                List.of(new CgmesStatement(subject, predicate, value, false)));
        }
        return difference;
    }

    private static CgmesDifferenceModel difference(Network network, List<CgmesStatement> reverse, List<CgmesStatement> forward) {
        CgmesMetadataModel header = new CgmesMetadataModelImpl(CgmesSubset.STEADY_STATE_HYPOTHESIS, "powsybl.org")
            .setId("urn:uuid:limit-" + UUID.randomUUID())
            .setVersion(1)
            .addProfiles(Set.of(CgmesNamespace.getCim(new CgmesExportContext(network).getCimVersion()).getProfileUri("SSH")))
            .addSupersedes(Set.of(sshModelId(network)));
        return new CgmesDifferenceModel(header, null, null, reverse, forward);
    }

    /**
     * The plan of the difference, or null if the plan throws.
     */
    @SuppressWarnings("checkstyle:IllegalCatchError") // Each exception of the plan is a failure, not a case of the test
    private static CgmesDifferencePlan plan(Network network, CgmesDifferenceModel difference) {
        CgmesDifferencePlan plan = null;
        try {
            plan = difference == null ? null : CgmesDifferenceImport.plan(network, difference, FAIL);
        } catch (RuntimeException e) {
            plan = null;
        }
        return plan;
    }

    private static String currentValue(Network network, Identifiable<?> identifiable, String subject, String predicate) {
        return sshObjects(network, identifiable).stream()
            .filter(o -> o.subject().equals(subject))
            .flatMap(o -> o.properties().stream())
            .filter(p -> p.predicate().equals(predicate))
            .map(CgmesProperty::object)
            .findFirst().orElse(null);
    }

    /**
     * The plan of the difference after its apply, or null if the plan or the apply throws, or if the plan has no change.
     */
    @SuppressWarnings("checkstyle:IllegalCatchError") // Each exception of the plan or the apply is a failure, not a silent case
    private static CgmesDifferencePlan appliedPlan(Network network, CgmesDifferenceModel difference) {
        CgmesDifferencePlan applied = null;
        try {
            CgmesDifferencePlan plan = difference == null ? null : CgmesDifferenceImport.plan(network, difference, FAIL);
            if (plan != null && !plan.changes().isEmpty()) {
                CgmesDifferenceImport.apply(network, plan, ReportNode.NO_OP);
                applied = plan;
            }
        } catch (RuntimeException e) {
            applied = null;
        }
        return applied;
    }
}
