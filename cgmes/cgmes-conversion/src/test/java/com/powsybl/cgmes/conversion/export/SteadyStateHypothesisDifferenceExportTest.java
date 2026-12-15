/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.conversion.export;

import com.powsybl.cgmes.model.statement.CgmesDifference;
import com.powsybl.cgmes.model.statement.CgmesObject;
import com.powsybl.cgmes.model.statement.CgmesObjectChange;
import com.powsybl.commons.PowsyblException;
import com.powsybl.iidm.network.Generator;
import com.powsybl.iidm.network.Identifiable;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.NetworkEventRecorder;
import com.powsybl.iidm.network.events.NetworkEvent;
import com.powsybl.iidm.network.extensions.ActivePowerControlAdder;
import com.powsybl.iidm.network.test.EurostagTutorialExample1Factory;
import com.powsybl.iidm.network.test.FourSubstationsNodeBreakerFactory;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static com.powsybl.cgmes.conversion.export.SshExportedIdentifiables.UnsupportedChangeBehavior.FAIL;
import static com.powsybl.cgmes.conversion.export.SshExportedIdentifiables.UnsupportedChangeBehavior.IGNORE;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The difference of the SSH data of the recorded changes: the objects before and after the changes.
 * The expected objects come from the SSH export of two networks, built by the same factory, without and with the changes.
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
class SteadyStateHypothesisDifferenceExportTest {

    private static final Consumer<Network> EUROSTAG_CHANGES = n -> {
        n.getGenerator("GEN").setTargetP(n.getGenerator("GEN").getTargetP() + 10);
        n.getLoad("LOAD").setP0(n.getLoad("LOAD").getP0() + 5);
    };

    @Test
    void contextWithoutDifferenceEvents() {
        CgmesExportContext context = new CgmesExportContext(EurostagTutorialExample1Factory.create());
        assertFalse(context.isSshDifferenceExport());
        assertTrue(context.getSshDifferenceEvents().isEmpty());
        assertNull(context.getSshDifferenceUnsupportedChangeBehavior());
    }

    @Test
    void contextWithDifferenceEvents() {
        Network network = EurostagTutorialExample1Factory.create();
        List<NetworkEvent> events = record(network, EUROSTAG_CHANGES);
        CgmesExportContext context = new CgmesExportContext(network).setSshDifferenceEvents(events, IGNORE);
        assertTrue(context.isSshDifferenceExport());
        assertEquals(events, context.getSshDifferenceEvents());
        assertEquals(IGNORE, context.getSshDifferenceUnsupportedChangeBehavior());
        assertFalse(context.isPartialSshExport());
    }

    @Test
    void exportDifferenceNeedsTheEvents() {
        Network network = EurostagTutorialExample1Factory.create();
        CgmesExportContext context = new CgmesExportContext(network);
        PowsyblException e = assertThrows(PowsyblException.class, () -> SteadyStateHypothesisExport.exportDifference(network, context));
        assertEquals("The context has no events or statements of an SSH difference", e.getMessage());
    }

    // Each changed object has its object before the changes as reverse and its object after the changes as forward.
    // The objects that did not change are not in the difference: the terminals, the regulating control, ...
    @Test
    void changedObjectsBeforeAndAfterTheChanges() {
        Network before = EurostagTutorialExample1Factory.create();
        Network changed = EurostagTutorialExample1Factory.create();
        List<NetworkEvent> events = record(changed, EUROSTAG_CHANGES);

        CgmesDifference difference = exportDifference(changed, events, FAIL);

        assertEquals(List.of(
            new CgmesObjectChange(sshObject(before, "SynchronousMachine", "GEN"), sshObject(changed, "SynchronousMachine", "GEN")),
            new CgmesObjectChange(sshObject(before, "EnergyConsumer", "LOAD"), sshObject(changed, "EnergyConsumer", "LOAD"))
        ), difference.changes());
    }

    @Test
    void changeAndUndoGiveAnEmptyDifference() {
        Network network = EurostagTutorialExample1Factory.create();
        List<NetworkEvent> events = record(network, n -> {
            Generator generator = n.getGenerator("GEN");
            double targetP = generator.getTargetP();
            generator.setTargetP(targetP + 10);
            generator.setTargetP(targetP);
        });

        assertTrue(exportDifference(network, events, FAIL).changes().isEmpty());
    }

    // The undo gives 0.0 to a value that was -0.0: the same value, with the other sign of zero
    @Test
    void changeAndUndoOfANegativeZeroGiveAnEmptyDifference() {
        Network network = EurostagTutorialExample1Factory.create();
        Generator generator = network.getGenerator("GEN");
        generator.setTargetP(-0.0);
        List<NetworkEvent> events = record(network, n -> {
            generator.setTargetP(generator.getTargetP() + 10);
            generator.setTargetP(generator.getTargetP() - 10);
        });

        assertTrue(exportDifference(network, events, FAIL).changes().isEmpty());
    }

    @Test
    void exportDoesNotChangeTheNetwork() {
        Network network = EurostagTutorialExample1Factory.create();
        NetworkEventRecorder recorder = new NetworkEventRecorder();
        network.addListener(recorder);
        EUROSTAG_CHANGES.accept(network);
        List<NetworkEvent> events = List.copyOf(recorder.getEvents());
        double targetP = network.getGenerator("GEN").getTargetP();

        exportDifference(network, events, FAIL);

        assertEquals(events, recorder.getEvents());
        assertEquals(targetP, network.getGenerator("GEN").getTargetP());
    }

    // The changes create the ActivePowerControl of GEN, and GEN has no normal participation factor:
    // the GeneratingUnit did not exist before the changes, so its old value is unknown
    @Test
    void unknownOldValueFails() {
        Network network = EurostagTutorialExample1Factory.create();
        List<NetworkEvent> events = record(network, SteadyStateHypothesisDifferenceExportTest::addActivePowerControl);

        PowsyblException e = assertThrows(PowsyblException.class, () -> exportDifference(network, events, FAIL));
        assertEquals("Change can not be exported to an SSH difference: "
            + "The changes created the ActivePowerControl of GEN, so its GeneratingUnit did not exist before the changes. Identifiable: GEN", e.getMessage());
    }

    @Test
    void unknownOldValueIsLeftOutWithIgnore() {
        Network before = EurostagTutorialExample1Factory.create();
        Network changed = EurostagTutorialExample1Factory.create();
        List<NetworkEvent> events = record(changed, n -> {
            addActivePowerControl(n);
            n.getLoad("LOAD").setP0(n.getLoad("LOAD").getP0() + 5);
        });

        CgmesDifference difference = exportDifference(changed, events, IGNORE);

        assertEquals(List.of(
            new CgmesObjectChange(sshObject(before, "EnergyConsumer", "LOAD"), sshObject(changed, "EnergyConsumer", "LOAD"))
        ), difference.changes());
    }

    // With IGNORE, the change of minP is not exported, but the object before the changes uses its old value
    @Test
    void ignoredChangeUsesItsOldValue() {
        Network before = FourSubstationsNodeBreakerFactory.create();
        Network changed = FourSubstationsNodeBreakerFactory.create();
        List<NetworkEvent> events = record(changed, n -> {
            n.getGenerator("GH1").setMinP(-100);
            n.getGenerator("GH1").setTargetP(0);
        });

        CgmesDifference difference = exportDifference(changed, events, IGNORE);

        assertEquals(List.of(
            new CgmesObjectChange(sshObject(before, "SynchronousMachine", "GH1"), sshObject(changed, "SynchronousMachine", "GH1"))
        ), difference.changes());
    }

    // The change of maxP makes the condenser a generator, so the changes add its GeneratingUnit:
    // the difference cannot add an object, so the generator is left out with IGNORE
    @Test
    void addedObjectIsLeftOutWithIgnore() {
        Network network = EurostagTutorialExample1Factory.create();
        Generator condenser = network.getVoltageLevel("VLGEN").newGenerator()
            .setId("CONDENSER")
            .setBus("NGEN")
            .setMinP(0)
            .setMaxP(0)
            .setTargetP(0)
            .setTargetQ(0)
            .setVoltageRegulatorOn(false)
            .setCondenser(true)
            .add();
        condenser.newExtension(ActivePowerControlAdder.class).withParticipate(true).withDroop(4.0).withParticipationFactor(0.5).add();
        List<NetworkEvent> events = record(network, n -> {
            n.getGenerator("CONDENSER").setMaxP(100);
            n.getGenerator("CONDENSER").setTargetP(10);
        });
        CgmesDifference difference = exportDifference(network, events, IGNORE);

        assertTrue(difference.changes().isEmpty());
    }

    private static void addActivePowerControl(Network network) {
        network.getGenerator("GEN").newExtension(ActivePowerControlAdder.class)
            .withParticipate(true).withDroop(4.0).withParticipationFactor(0.8).add();
    }

    private static CgmesDifference exportDifference(Network network, List<NetworkEvent> events,
                                                    SshExportedIdentifiables.UnsupportedChangeBehavior behavior) {
        CgmesExportContext context = new CgmesExportContext(network).setSshDifferenceEvents(events, behavior);
        return SteadyStateHypothesisExport.exportDifference(network, context);
    }

    private static List<NetworkEvent> record(Network network, Consumer<Network> change) {
        NetworkEventRecorder recorder = new NetworkEventRecorder();
        network.addListener(recorder);
        change.accept(network);
        network.removeListener(recorder);
        return recorder.getEvents();
    }

    private static CgmesObject sshObject(Network network, String type, String identifiableId) {
        CgmesExportContext context = new CgmesExportContext(network);
        Identifiable<?> identifiable = network.getIdentifiable(identifiableId);
        String subject = context.getNamingStrategy().getCgmesId(identifiable);
        List<CgmesObject> objects = new ArrayList<>();
        SteadyStateHypothesisExport.export(network, objects::add, context);
        return objects.stream()
            .filter(o -> o.type().equals(type) && o.subject().equals(subject))
            .findFirst()
            .orElseThrow();
    }
}
