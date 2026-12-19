/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.conversion.export;

import com.powsybl.cgmes.conversion.CgmesExport;
import com.powsybl.cgmes.model.CgmesMetadataModel;
import com.powsybl.cgmes.model.CgmesSubset;
import com.powsybl.cgmes.model.statement.CgmesDifference;
import com.powsybl.cgmes.model.statement.CgmesObjectChange;
import com.powsybl.cgmes.model.statement.CgmesStatement;
import com.powsybl.commons.PowsyblException;
import com.powsybl.commons.xml.XmlUtil;
import com.powsybl.iidm.network.Identifiable;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.NetworkEventRecorder;
import com.powsybl.iidm.network.events.NetworkEvent;
import com.powsybl.iidm.network.test.EurostagTutorialExample1Factory;
import org.junit.jupiter.api.Test;

import javax.xml.stream.XMLStreamException;
import java.io.StringWriter;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import static com.powsybl.cgmes.conversion.export.SshExportedIdentifiables.UnsupportedChangeBehavior.FAIL;
import static com.powsybl.cgmes.conversion.export.SshExportedIdentifiables.UnsupportedChangeBehavior.IGNORE;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The difference of reverse and forward statements made by any tool, with the class and the other properties from the network.
 * The expected difference comes from the recorded changes of the same network.
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
class SteadyStateHypothesisDifferenceFromStatementsTest {

    private static final String DOC = ". " + SteadyStateHypothesisExport.SSH_DIFFERENCE_DOC;

    /**
     * The difference of the recorded changes of GEN and LOAD.
     */
    private static CgmesDifference recordedDifference(Network network) {
        NetworkEventRecorder recorder = new NetworkEventRecorder();
        network.addListener(recorder);
        network.getGenerator("GEN").setTargetP(network.getGenerator("GEN").getTargetP() + 10);
        network.getLoad("LOAD").setP0(network.getLoad("LOAD").getP0() + 5);
        network.removeListener(recorder);
        CgmesExportContext context = new CgmesExportContext(network).setSshDifferenceEvents(recorder.getEvents(), FAIL);
        return SteadyStateHypothesisExport.exportDifference(network, context);
    }

    // The network can be in the state before or after the changes: the properties that do not change have the same values
    @Test
    void statementsOfTheRecordedDifferenceGiveTheSameDifference() {
        Network changed = EurostagTutorialExample1Factory.create();
        CgmesDifference recorded = recordedDifference(changed);
        assertEquals(2, recorded.changes().size());

        assertEquals(recorded, differenceOf(changed, recorded.reverseStatements(), recorded.forwardStatements(), FAIL));
        assertEquals(recorded, differenceOf(EurostagTutorialExample1Factory.create(),
            recorded.reverseStatements(), recorded.forwardStatements(), FAIL));
    }

    @Test
    void statementsOfTheChangedPropertiesOnlyGiveTheSameDifference() {
        Network network = EurostagTutorialExample1Factory.create();
        CgmesDifference recorded = recordedDifference(network);
        Predicate<CgmesStatement> changed = changedIn(recorded);
        List<CgmesStatement> reverse = recorded.reverseStatements().stream().filter(changed).toList();
        List<CgmesStatement> forward = recorded.forwardStatements().stream().filter(changed).toList();
        assertTrue(reverse.size() < recorded.reverseStatements().size());
        assertEquals(List.of("RotatingMachine.p", "EnergyConsumer.p"), forward.stream().map(CgmesStatement::predicate).toList());

        assertEquals(recorded, differenceOf(network, reverse, forward, FAIL));
    }

    @Test
    void writeWritesTheSameFileAsForTheRecordedDifference() throws XMLStreamException {
        Network network = EurostagTutorialExample1Factory.create();
        CgmesDifference recorded = recordedDifference(network);
        CgmesExportContext context = new CgmesExportContext(network)
            .setSshDifferenceStatements(recorded.reverseStatements(), recorded.forwardStatements(), FAIL);
        context.setModelCreated(ZonedDateTime.parse("2026-12-15T10:00:00Z"));
        assertTrue(context.isSshDifferenceExport());
        assertEquals(recorded.forwardStatements(), context.getSshDifferenceForwardStatements());

        StringWriter stringWriter = new StringWriter();
        SteadyStateHypothesisExport.write(network, XmlUtil.initializeWriter(true, "    ", stringWriter), context, model(network, context));
        assertEquals(write(network, recorded), stringWriter.toString());
    }

    @Test
    void contextHasOnlyOneInputOfTheChanges() {
        Network network = EurostagTutorialExample1Factory.create();
        List<CgmesStatement> statements = List.of(new CgmesStatement("LOAD", "EnergyConsumer.p", "600", false));
        String message = "The context has more than one input of the SSH changes: set only one of them";

        CgmesExportContext withStatements = new CgmesExportContext(network).setSshDifferenceStatements(statements, statements, FAIL);
        List<NetworkEvent> events = List.of();
        assertEquals(message, assertThrows(PowsyblException.class, () -> withStatements.setSshDifferenceEvents(events, FAIL)).getMessage());
        assertEquals(message, assertThrows(PowsyblException.class, () -> withStatements.setSshStatements(statements)).getMessage());
        List<Identifiable<?>> load = List.of(network.getLoad("LOAD"));
        assertEquals(message, assertThrows(PowsyblException.class, () -> withStatements.setSshExportedIdentifiables(load)).getMessage());
        CgmesExportContext withEvents = new CgmesExportContext(network).setSshDifferenceEvents(events, FAIL);
        assertEquals(message, assertThrows(PowsyblException.class, () -> withEvents.setSshDifferenceStatements(statements, statements, FAIL)).getMessage());
        assertTrue(withEvents.getSshDifferenceReverseStatements().isEmpty());
        assertTrue(withEvents.getSshDifferenceForwardStatements().isEmpty());
        CgmesExportContext withIdentifiables = new CgmesExportContext(network).setSshExportedIdentifiables(load);
        assertEquals(message, assertThrows(PowsyblException.class, () -> withIdentifiables.setSshDifferenceEvents(events, FAIL)).getMessage());
    }

    @Test
    void sameValuesOnTheTwoSidesGiveAnEmptyDifference() {
        Network network = EurostagTutorialExample1Factory.create();
        List<CgmesStatement> statements = List.of(new CgmesStatement("GEN", "RotatingMachine.p", "-607", false));

        assertTrue(differenceOf(network, statements, statements, FAIL).changes().isEmpty());
        // The same number in another lexical form
        List<CgmesStatement> otherForm = List.of(new CgmesStatement("GEN", "RotatingMachine.p", "-607.0", false));
        assertTrue(differenceOf(network, statements, otherForm, FAIL).changes().isEmpty());
    }

    @Test
    void classOnTheTwoSidesIsTheClassOfTheNetwork() {
        Network network = EurostagTutorialExample1Factory.create();
        CgmesDifference recorded = recordedDifference(network);
        List<CgmesStatement> reverse = new ArrayList<>(recorded.reverseStatements());
        List<CgmesStatement> forward = new ArrayList<>(recorded.forwardStatements());
        reverse.add(new CgmesStatement("GEN", CgmesStatement.TYPE, "SynchronousMachine", true));
        forward.add(new CgmesStatement("GEN", CgmesStatement.TYPE, "SynchronousMachine", true));
        assertEquals(recorded, differenceOf(network, reverse, forward, FAIL));

        List<CgmesStatement> loadReverse = new ArrayList<>(recorded.reverseStatements().stream().filter(st -> st.subject().equals("LOAD")).toList());
        List<CgmesStatement> loadForward = new ArrayList<>(recorded.forwardStatements().stream().filter(st -> st.subject().equals("LOAD")).toList());
        loadReverse.add(new CgmesStatement("LOAD", CgmesStatement.TYPE, "ConformLoad", true));
        loadForward.add(new CgmesStatement("LOAD", CgmesStatement.TYPE, "ConformLoad", true));
        assertUnsupported(network, loadReverse, loadForward,
            "the difference gives the class [ConformLoad] to the object LOAD, but its class in the network is EnergyConsumer");
    }

    @Test
    void addedObjectIsUnsupported() {
        Network network = EurostagTutorialExample1Factory.create();
        List<CgmesStatement> forward = List.of(new CgmesStatement("GEN", CgmesStatement.TYPE, "SynchronousMachine", true),
            new CgmesStatement("GEN", "RotatingMachine.p", "-617", false));

        assertUnsupported(network, List.of(), forward, "the difference adds the object GEN of class SynchronousMachine");
    }

    @Test
    void unknownSubjectIsUnsupported() {
        Network network = EurostagTutorialExample1Factory.create();
        assertUnsupported(network, List.of(new CgmesStatement("UNKNOWN", "RotatingMachine.p", "1", false)),
            List.of(new CgmesStatement("UNKNOWN", "RotatingMachine.p", "2", false)), "the network has no object UNKNOWN");
    }

    @Test
    void propertyThatTheExportDoesNotWriteIsUnsupported() {
        Network network = EurostagTutorialExample1Factory.create();
        assertUnsupported(network, List.of(new CgmesStatement("GEN", "RotatingMachine.ratedS", "1", false)),
            List.of(new CgmesStatement("GEN", "RotatingMachine.ratedS", "2", false)),
            "the SSH export writes no property RotatingMachine.ratedS for SynchronousMachine GEN");
    }

    // The SSH export writes RotatingMachine.p in the CIM namespace: the same name in the eu namespace is another property
    @Test
    void propertyInAnotherNamespaceIsUnsupported() {
        Network network = EurostagTutorialExample1Factory.create();
        String eu = "http://iec.ch/TC57/CIM100-European#";
        assertUnsupported(network, List.of(new CgmesStatement("GEN", "RotatingMachine.p", "-607", false, eu)),
            List.of(new CgmesStatement("GEN", "RotatingMachine.p", "-617", false, eu)),
            "the SSH export writes no property " + eu + "RotatingMachine.p for SynchronousMachine GEN");
    }

    @Test
    void reverseValueWithoutForwardValueIsUnsupported() {
        Network network = EurostagTutorialExample1Factory.create();
        assertUnsupported(network, List.of(new CgmesStatement("GEN", "RotatingMachine.p", "-607", false)), List.of(),
            "the difference removes the value of SynchronousMachine GEN RotatingMachine.p and gives no new value");
    }

    @Test
    void removedObjectIsUnsupported() {
        Network network = EurostagTutorialExample1Factory.create();
        assertUnsupported(network, List.of(new CgmesStatement("GEN", CgmesStatement.TYPE, "SynchronousMachine", true)), List.of(),
            "the difference removes the object GEN of class SynchronousMachine");
    }

    @Test
    void identifiableWithoutSshObjectIsUnsupported() {
        Network network = EurostagTutorialExample1Factory.create();
        assertUnsupported(network, List.of(new CgmesStatement("P1", "IdentifiedObject.name", "a", false)),
            List.of(new CgmesStatement("P1", "IdentifiedObject.name", "b", false)), "the SSH export of the network writes no object P1");
    }

    @Test
    void twoSubjectsOfOneObjectAreUnsupported() {
        Network network = EurostagTutorialExample1Factory.create();
        assertUnsupported(network,
            List.of(new CgmesStatement("GEN", "RotatingMachine.p", "-607", false), new CgmesStatement("_GEN", "RotatingMachine.q", "-301", false)),
            List.of(new CgmesStatement("GEN", "RotatingMachine.p", "-617", false), new CgmesStatement("_GEN", "RotatingMachine.q", "-311", false)),
            "the difference gives the object GEN with more than one subject: [GEN, _GEN]");
    }

    @Test
    void twoValuesOfOnePropertyAreUnsupported() {
        Network network = EurostagTutorialExample1Factory.create();
        assertUnsupported(network, List.of(new CgmesStatement("GEN", "RotatingMachine.p", "-607", false)),
            List.of(new CgmesStatement("GEN", "RotatingMachine.p", "-617", false), new CgmesStatement("GEN", "RotatingMachine.p", "-627", false)),
            "the difference gives more than one value to SynchronousMachine GEN RotatingMachine.p");
    }

    @Test
    void resourceForALiteralIsUnsupported() {
        Network network = EurostagTutorialExample1Factory.create();
        assertUnsupported(network, List.of(new CgmesStatement("GEN", "RotatingMachine.p", "-607", false)),
            List.of(new CgmesStatement("GEN", "RotatingMachine.p", "-617", true)),
            "the value -617 of SynchronousMachine GEN RotatingMachine.p is a resource, but the export writes a literal");
    }

    // The network can be in the state before or after the changes, so it can not give the reverse value
    @Test
    void forwardValueWithoutReverseValueIsUnsupported() {
        Network network = EurostagTutorialExample1Factory.create();
        assertUnsupported(network, List.of(), List.of(new CgmesStatement("GEN", "RotatingMachine.p", "-617", false)),
            "the difference gives a new value to SynchronousMachine GEN RotatingMachine.p and gives no reverse value");
    }

    /**
     * FAIL throws for the unsupported subject. IGNORE leaves it out and keeps the recorded changes.
     */
    private static void assertUnsupported(Network network, List<CgmesStatement> reverse, List<CgmesStatement> forward, String reason) {
        PowsyblException e = assertThrows(PowsyblException.class, () -> differenceOf(network, reverse, forward, FAIL));
        assertEquals("The statements can not be exported to an SSH difference: " + reason + DOC, e.getMessage());

        CgmesDifference recorded = recordedDifference(EurostagTutorialExample1Factory.create());
        // The recorded changes of the other objects stay in the difference
        Set<String> unsupported = new HashSet<>();
        reverse.forEach(statement -> unsupported.add(statement.subject().replaceFirst("^_", "")));
        forward.forEach(statement -> unsupported.add(statement.subject().replaceFirst("^_", "")));
        List<CgmesStatement> allReverse = new ArrayList<>(recorded.reverseStatements());
        List<CgmesStatement> allForward = new ArrayList<>(recorded.forwardStatements());
        allReverse.removeIf(statement -> unsupported.contains(statement.subject()));
        allForward.removeIf(statement -> unsupported.contains(statement.subject()));
        allReverse.addAll(reverse);
        allForward.addAll(forward);
        List<CgmesObjectChange> expected = recorded.changes().stream().filter(change -> !unsupported.contains(change.subject())).toList();
        assertFalse(expected.isEmpty());
        assertEquals(expected, differenceOf(network, allReverse, allForward, IGNORE).changes());
    }

    /**
     * True for the statements of the properties that the difference changes.
     */
    private static Predicate<CgmesStatement> changedIn(CgmesDifference difference) {
        Map<String, String> reverseValues = difference.reverseStatements().stream().collect(Collectors.toMap(s -> s.subject() + " " + s.predicate(), CgmesStatement::object));
        Set<String> changed = difference.forwardStatements().stream()
            .filter(s -> !s.object().equals(reverseValues.get(s.subject() + " " + s.predicate())))
            .map(s -> s.subject() + " " + s.predicate())
            .collect(Collectors.toSet());
        return s -> changed.contains(s.subject() + " " + s.predicate());
    }

    private static CgmesDifference differenceOf(Network network, List<CgmesStatement> reverse, List<CgmesStatement> forward,
                                                SshExportedIdentifiables.UnsupportedChangeBehavior behavior) {
        return SteadyStateHypothesisExport.exportDifference(network, new CgmesExportContext(network).setSshDifferenceStatements(reverse, forward, behavior));
    }

    private static CgmesMetadataModel model(Network network, CgmesExportContext context) {
        CgmesMetadataModel model = CgmesExport.initializeModelForExport(network, CgmesSubset.STEADY_STATE_HYPOTHESIS, context, true, false);
        model.addSupersedes("previous-ssh");
        return model;
    }

    private static String write(Network network, CgmesDifference difference) throws XMLStreamException {
        CgmesExportContext context = new CgmesExportContext(network);
        context.setModelCreated(ZonedDateTime.parse("2026-12-15T10:00:00Z"));
        StringWriter stringWriter = new StringWriter();
        new SteadyStateHypothesisWriter(XmlUtil.initializeWriter(true, "    ", stringWriter), context).writeDifference(network, model(network, context), difference);
        return stringWriter.toString();
    }
}
