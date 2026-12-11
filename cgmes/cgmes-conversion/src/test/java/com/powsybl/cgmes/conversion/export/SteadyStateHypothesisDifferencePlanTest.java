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
import com.powsybl.cgmes.conversion.CgmesExport;
import com.powsybl.cgmes.extensions.CgmesMetadataModels;
import com.powsybl.cgmes.model.CgmesMetadataModel;
import com.powsybl.cgmes.model.CgmesSubset;
import com.powsybl.cgmes.model.statement.CgmesDifference;
import com.powsybl.cgmes.model.statement.CgmesDifferenceModel;
import com.powsybl.cgmes.model.statement.CgmesDifferenceXmlReader;
import com.powsybl.cgmes.model.statement.CgmesObject;
import com.powsybl.cgmes.model.statement.CgmesObjectChange;
import com.powsybl.cgmes.model.statement.CgmesProperty;
import com.powsybl.cgmes.model.statement.CgmesStatement;
import com.powsybl.commons.datasource.MemDataSource;
import com.powsybl.commons.xml.XmlUtil;
import com.powsybl.iidm.network.Generator;
import com.powsybl.iidm.network.Load;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.NetworkEventRecorder;
import com.powsybl.iidm.network.test.EurostagTutorialExample1Factory;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.powsybl.cgmes.conversion.export.SshExportedIdentifiables.UnsupportedChangeBehavior.FAIL;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * The plan of the SSH difference export of a sender, on a receiver in the same state, gives the objects of the sender after the changes.
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
class SteadyStateHypothesisDifferencePlanTest {

    /**
     * A sender and a receiver that load the same CGMES model, the difference of the change of the sender, and its header for the receiver.
     */
    private record Exchange(Network sender, Network receiver, CgmesExportContext context, CgmesDifference difference, CgmesMetadataModel header) {
    }

    /**
     * The cases of {@link SshExportedIdentifiablesTest#supportedChangesWithRoundTrip()}
     * that are also in {@link SteadyStateHypothesisReverseTest#supportedChangesWithReverse()}.
     */
    static Stream<Arguments> supportedChangesWithDifferenceRoundTrip() {
        Set<String> withReverse = SteadyStateHypothesisReverseTest.supportedChangesWithReverse()
            .map(arguments -> (String) arguments.get()[0])
            .collect(Collectors.toSet());
        return SshExportedIdentifiablesTest.supportedChangesWithRoundTrip().filter(arguments -> withReverse.contains((String) arguments.get()[0]));
    }

    private static Exchange exchange(Supplier<Network> networkSupplier, Function<Network, SshExportedIdentifiablesTest.Change> changeBuilder) {
        // The preparation of the change is part of the CGMES model
        Network base = networkSupplier.get();
        changeBuilder.apply(base);
        MemDataSource model = CgmesTestModels.cgmesFiles(base);
        Network sender = Network.read(model);
        Network receiver = Network.read(model);
        SshExportedIdentifiablesTest.Change change = changeBuilder.apply(sender);
        changeBuilder.apply(receiver);
        NetworkEventRecorder recorder = new NetworkEventRecorder();
        sender.addListener(recorder);
        change.action().run();
        sender.removeListener(recorder);
        CgmesExportContext context = new CgmesExportContext(sender).setSshDifferenceEvents(recorder.getEvents(), FAIL);
        CgmesDifference difference = SteadyStateHypothesisExport.exportDifference(sender, context);
        assertFalse(difference.changes().isEmpty(), "The change gives an empty difference");

        CgmesMetadataModel header = CgmesExport.initializeModelForExport(sender, CgmesSubset.STEADY_STATE_HYPOTHESIS, context, true, true);
        header.setId("urn:uuid:difference");
        header.clearSupersedes();
        header.addSupersedes(receiver.getExtension(CgmesMetadataModels.class).getModelForSubset(CgmesSubset.STEADY_STATE_HYPOTHESIS).orElseThrow().getId());
        return new Exchange(sender, receiver, context, difference, header);
    }

    /**
     * A zero with the sign of the network and a zero with the other sign, for the property of the change.
     */
    static Stream<Arguments> zeroWithTheOtherSign() {
        return Stream.of(
            Arguments.of("Load.p0", (Function<Network, SshExportedIdentifiablesTest.Change>) n -> {
                Load load = n.getLoad("LOAD");
                load.setP0(0.0);
                return new SshExportedIdentifiablesTest.Change(load, () -> load.setP0(load.getP0() + 1.0));
            }, (BiConsumer<Network, Double>) (n, zero) -> n.getLoad("LOAD").setP0(zero)),
            Arguments.of("Generator.targetP", (Function<Network, SshExportedIdentifiablesTest.Change>) n -> {
                Generator generator = n.getGenerator("GEN");
                generator.setTargetP(0.0);
                return new SshExportedIdentifiablesTest.Change(generator, () -> generator.setTargetP(generator.getTargetP() + 1.0));
            }, (BiConsumer<Network, Double>) (n, zero) -> n.getGenerator("GEN").setTargetP(zero)));
    }

    private static List<CgmesObject> forwardObjects(CgmesDifference difference) {
        return difference.changes().stream().map(CgmesObjectChange::forward).toList();
    }

    private static List<CgmesObject> targets(CgmesDifferencePlan plan) {
        return plan.changes().stream().map(CgmesObjectChange::forward).toList();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("supportedChangesWithDifferenceRoundTrip")
    void planOfTheStatementsGivesTheForwardOfTheSender(String description, Supplier<Network> networkSupplier,
                                                       Function<Network, SshExportedIdentifiablesTest.Change> changeBuilder) {
        Exchange exchange = exchange(networkSupplier, changeBuilder);
        CgmesDifferenceModel difference = new CgmesDifferenceModel(exchange.header(), null, null,
            exchange.difference().reverseStatements(), exchange.difference().forwardStatements());
        String receiverBefore = CgmesTestModels.iidmData(exchange.receiver());

        CgmesDifferencePlan plan = CgmesDifferenceImport.plan(exchange.receiver(), difference, FAIL);

        assertEquals(forwardObjects(exchange.difference()), targets(plan));
        assertEquals(receiverBefore, CgmesTestModels.iidmData(exchange.receiver()));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("supportedChangesWithDifferenceRoundTrip")
    void planOfTheFileGivesTheForwardOfTheSender(String description, Supplier<Network> networkSupplier,
                                                 Function<Network, SshExportedIdentifiablesTest.Change> changeBuilder) throws XMLStreamException {
        Exchange exchange = exchange(networkSupplier, changeBuilder);
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        XMLStreamWriter writer = XmlUtil.initializeWriter(true, "    ", os);
        SteadyStateHypothesisExport.write(exchange.sender(), writer, exchange.context(), exchange.header());
        writer.close();
        CgmesDifferenceModel difference = CgmesDifferenceXmlReader.read(new ByteArrayInputStream(os.toByteArray()));

        CgmesDifferencePlan plan = CgmesDifferenceImport.plan(exchange.receiver(), difference, FAIL);

        assertEquals(forwardObjects(exchange.difference()), targets(plan));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("supportedChangesWithDifferenceRoundTrip")
    void changedPropertiesGiveTheSamePlanAsTheWholeObjects(String description, Supplier<Network> networkSupplier,
                                                           Function<Network, SshExportedIdentifiablesTest.Change> changeBuilder) {
        Exchange exchange = exchange(networkSupplier, changeBuilder);
        List<CgmesStatement> reverse = new ArrayList<>();
        List<CgmesStatement> forward = new ArrayList<>();
        for (CgmesObjectChange change : exchange.difference().changes()) {
            for (CgmesProperty forwardProperty : change.forward().properties()) {
                CgmesProperty reverseProperty = change.reverse().properties().stream()
                    .filter(p -> p.predicate().equals(forwardProperty.predicate()))
                    .findFirst()
                    .orElseThrow();
                if (!reverseProperty.equals(forwardProperty)) {
                    String subject = change.subject();
                    reverse.add(new CgmesStatement(subject, reverseProperty.predicate(), reverseProperty.object(), reverseProperty.resource()));
                    forward.add(new CgmesStatement(subject, forwardProperty.predicate(), forwardProperty.object(), forwardProperty.resource()));
                }
            }
        }
        CgmesDifferenceModel changedProperties = new CgmesDifferenceModel(exchange.header(), null, null, reverse, forward);
        CgmesDifferenceModel wholeObjects = new CgmesDifferenceModel(exchange.header(), null, null,
            exchange.difference().reverseStatements(), exchange.difference().forwardStatements());

        assertEquals(CgmesDifferenceImport.plan(exchange.receiver(), wholeObjects, FAIL).changes(),
            CgmesDifferenceImport.plan(exchange.receiver(), changedProperties, FAIL).changes());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("zeroWithTheOtherSign")
    void zeroWithTheOtherSignIsNotAConflict(String description, Function<Network, SshExportedIdentifiablesTest.Change> changeBuilder,
                                            BiConsumer<Network, Double> setZero) {
        Exchange exchange = exchange(EurostagTutorialExample1Factory::create, changeBuilder);
        // The receiver has the same value as the sender before the change, with the other sign of zero, as after a change and its undo
        setZero.accept(exchange.receiver(), -0.0);
        CgmesDifferenceModel difference = new CgmesDifferenceModel(exchange.header(), null, null,
            exchange.difference().reverseStatements(), exchange.difference().forwardStatements());

        CgmesDifferencePlan plan = CgmesDifferenceImport.plan(exchange.receiver(), difference, FAIL);

        assertEquals(forwardObjects(exchange.difference()), targets(plan));
    }
}
