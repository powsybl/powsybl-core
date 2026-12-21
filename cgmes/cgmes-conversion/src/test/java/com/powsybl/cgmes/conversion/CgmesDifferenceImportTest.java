/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.conversion;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.powsybl.cgmes.conversion.export.CgmesExportContext;
import com.powsybl.cgmes.conversion.export.CgmesExportUtil;
import com.powsybl.cgmes.conversion.export.CgmesTestModels;
import com.powsybl.cgmes.conversion.export.SteadyStateHypothesisExport;
import com.powsybl.cgmes.extensions.CgmesMetadataModels;
import com.powsybl.cgmes.extensions.CgmesMetadataModelsAdder;
import com.powsybl.cgmes.model.CgmesMetadataModel;
import com.powsybl.cgmes.model.CgmesMetadataModelImpl;
import com.powsybl.cgmes.model.CgmesNamespace;
import com.powsybl.cgmes.model.CgmesSubset;
import com.powsybl.cgmes.model.statement.CgmesDifferenceModel;
import com.powsybl.cgmes.model.statement.CgmesObject;
import com.powsybl.cgmes.model.statement.CgmesObjectChange;
import com.powsybl.cgmes.model.statement.CgmesProperty;
import com.powsybl.cgmes.model.statement.CgmesStatement;
import com.powsybl.commons.PowsyblException;
import com.powsybl.iidm.network.Generator;
import com.powsybl.iidm.network.Identifiable;
import com.powsybl.iidm.network.Load;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.extensions.ActivePowerControlAdder;
import com.powsybl.iidm.network.test.EurostagTutorialExample1Factory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static com.powsybl.cgmes.conversion.export.SshExportedIdentifiables.UnsupportedChangeBehavior.FAIL;
import static com.powsybl.cgmes.conversion.export.SshExportedIdentifiables.UnsupportedChangeBehavior.IGNORE;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The plan of the import of an SSH difference model checks the difference and writes nothing to the network.
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
class CgmesDifferenceImportTest {

    private static final String DIFFERENCE_ID = "urn:uuid:difference";
    private static final String P = "EnergyConsumer.p";
    private static final String Q = "EnergyConsumer.q";
    private static final String DISCRETE = "RegulatingControl.discrete";
    private static final String DEADBAND = "RegulatingControl.targetDeadband";
    private static final String UNSUPPORTED = "The difference model can not be imported: ";

    private Network network;
    private String sshModelId;
    private String sshProfile;
    private Load load;
    private CgmesObject loadObject;
    private ListAppender<ILoggingEvent> logs;
    private Level level;

    @BeforeEach
    void setUp() {
        // A network imported from CGMES has the SSH model in its metadata, and the CGMES aliases and properties
        network = CgmesTestModels.cgmesRoundTrip(EurostagTutorialExample1Factory.create());
        sshModelId = network.getExtension(CgmesMetadataModels.class).getModelForSubset(CgmesSubset.STEADY_STATE_HYPOTHESIS).orElseThrow().getId();
        sshProfile = sshProfile(network);
        load = network.getLoads().iterator().next();
        loadObject = currentObject(network, load, "EnergyConsumer");
        logs = new ListAppender<>();
        logs.start();
        Logger logger = (Logger) LoggerFactory.getLogger(CgmesDifferenceImport.class);
        level = logger.getLevel();
        logger.setLevel(Level.WARN);
        logger.addAppender(logs);
    }

    @AfterEach
    void tearDown() {
        Logger logger = (Logger) LoggerFactory.getLogger(CgmesDifferenceImport.class);
        logger.detachAppender(logs);
        logger.setLevel(level);
    }

    /**
     * The SSH profile of the CIM version of the network.
     */
    private static String sshProfile(Network network) {
        return CgmesNamespace.getCim(new CgmesExportContext(network).getCimVersion()).getProfileUri("SSH");
    }

    /**
     * The object of the SSH export of the identifiable with the given class.
     */
    private static CgmesObject currentObject(Network network, Identifiable<?> identifiable, String type) {
        List<CgmesObject> objects = new ArrayList<>();
        SteadyStateHypothesisExport.export(network, objects::add, new CgmesExportContext(network).setSshExportedIdentifiables(List.of(identifiable)));
        return objects.stream().filter(o -> o.type().equals(type)).findFirst().orElseThrow();
    }

    private static String value(CgmesObject cgmesObject, String predicate) {
        return cgmesObject.properties().stream().filter(p -> p.predicate().equals(predicate)).findFirst().orElseThrow().object();
    }

    private static CgmesStatement literal(String subject, String predicate, String object) {
        return new CgmesStatement(subject, predicate, object, false);
    }

    private static CgmesStatement type(String subject, String type) {
        return new CgmesStatement(subject, CgmesStatement.TYPE, type, true);
    }

    private static CgmesMetadataModel header(String id, Set<String> supersedes, String profile) {
        CgmesMetadataModel header = new CgmesMetadataModelImpl(CgmesSubset.UNKNOWN, "powsybl.org")
            .setId(id)
            .setVersion(2)
            .addSupersedes(supersedes);
        if (profile != null) {
            header.setProfile(profile);
        }
        return header;
    }

    private CgmesDifferenceModel difference(List<CgmesStatement> reverse, List<CgmesStatement> forward) {
        return new CgmesDifferenceModel(header(DIFFERENCE_ID, Set.of(sshModelId), sshProfile), null, null, reverse, forward);
    }

    /**
     * The difference of the active power of the load, from its current value to 610, with the subject as a file gives it.
     */
    private CgmesDifferenceModel loadDifference() {
        String subject = "_" + load.getId();
        return difference(
            List.of(literal(subject, P, value(loadObject, P)), literal(subject, Q, value(loadObject, Q))),
            List.of(literal(subject, P, "610"), literal(subject, Q, value(loadObject, Q))));
    }

    private static CgmesObject withValue(CgmesObject cgmesObject, String predicate, String object) {
        List<CgmesProperty> properties = cgmesObject.properties().stream()
            .map(p -> p.predicate().equals(predicate) ? new CgmesProperty(predicate, object, p.resource()) : p)
            .toList();
        return new CgmesObject(cgmesObject.subject(), cgmesObject.type(), properties);
    }

    private List<String> warnings() {
        return logs.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
    }

    @Test
    void planGivesTheCurrentAndTheTargetObjects() {
        String before = CgmesTestModels.iidmData(network);

        CgmesDifferencePlan plan = CgmesDifferenceImport.plan(network, loadDifference(), FAIL);

        assertEquals(List.of(new CgmesObjectChange(loadObject, withValue(loadObject, P, "610"))), plan.changes());
        assertEquals(DIFFERENCE_ID, plan.difference().header().getId());
        assertEquals(before, CgmesTestModels.iidmData(network));
        assertEquals(600.0, load.getP0());
    }

    @Test
    void subjectWithoutUnderscoreIsFound() {
        String subject = load.getId().startsWith("_") ? load.getId().substring(1) : load.getId();
        CgmesDifferenceModel difference = difference(List.of(literal(subject, P, value(loadObject, P))), List.of(literal(subject, P, "610")));

        assertEquals(List.of(new CgmesObjectChange(loadObject, withValue(loadObject, P, "610"))), CgmesDifferenceImport.plan(network, difference, FAIL).changes());
    }

    @Test
    void typedObjectWithItsClassIsAccepted() {
        String subject = "_" + load.getId();
        CgmesDifferenceModel difference = difference(
            List.of(type(subject, "EnergyConsumer"), literal(subject, P, value(loadObject, P))),
            List.of(type(subject, "EnergyConsumer"), literal(subject, P, "610")));

        assertEquals(List.of(new CgmesObjectChange(loadObject, withValue(loadObject, P, "610"))), CgmesDifferenceImport.plan(network, difference, FAIL).changes());
    }

    // A conflict is caught

    @Test
    void conflictFails() {
        CgmesDifferenceModel difference = loadDifference();
        load.setP0(605.0);
        String networkP = value(currentObject(network, load, "EnergyConsumer"), P);
        String before = CgmesTestModels.iidmData(network);

        PowsyblException e = assertThrows(PowsyblException.class, () -> CgmesDifferenceImport.plan(network, difference, FAIL));

        assertEquals("Conflict in the difference model: the reverse values of EnergyConsumer _" + load.getId()
            + " are not the values of the network: [EnergyConsumer.p: reverse " + value(loadObject, P) + ", network " + networkP + "]", e.getMessage());
        assertEquals(before, CgmesTestModels.iidmData(network));
    }

    @Test
    void conflictKeepsTheForwardWithIgnore() {
        CgmesDifferenceModel difference = loadDifference();
        load.setP0(605.0);
        CgmesObject current = currentObject(network, load, "EnergyConsumer");

        CgmesDifferencePlan plan = CgmesDifferenceImport.plan(network, difference, IGNORE);

        assertEquals(List.of(new CgmesObjectChange(current, withValue(current, P, "610"))), plan.changes());
        assertEquals(List.of("Conflict in the difference model: the reverse values of EnergyConsumer _" + load.getId()
            + " are not the values of the network: [EnergyConsumer.p: reverse " + value(loadObject, P) + ", network " + value(current, P)
            + "]. The plan keeps the forward values"), warnings());
    }

    @Test
    void forwardWithoutReverseIsAConflict() {
        String subject = "_" + load.getId();
        CgmesDifferenceModel difference = difference(List.of(), List.of(literal(subject, P, "610")));

        PowsyblException e = assertThrows(PowsyblException.class, () -> CgmesDifferenceImport.plan(network, difference, FAIL));

        assertTrue(e.getMessage().endsWith("[EnergyConsumer.p: no reverse value, network " + value(loadObject, P) + "]"), e.getMessage());
    }

    // The superseded model and the id of the difference

    @Test
    void wrongSupersedesFails() {
        CgmesDifferenceModel difference = new CgmesDifferenceModel(header(DIFFERENCE_ID, Set.of("urn:uuid:other"), sshProfile),
            null, null, List.of(), List.of());

        PowsyblException e = assertThrows(PowsyblException.class, () -> CgmesDifferenceImport.plan(network, difference, IGNORE));

        assertEquals("The difference model urn:uuid:difference supersedes [urn:uuid:other], but the SSH model of the network is " + sshModelId, e.getMessage());
    }

    @Test
    void missingSupersedesFailsAlsoWithIgnore() {
        CgmesDifferenceModel difference = new CgmesDifferenceModel(header(DIFFERENCE_ID, Set.of(), sshProfile),
            null, null, List.of(), List.of());

        PowsyblException e = assertThrows(PowsyblException.class, () -> CgmesDifferenceImport.plan(network, difference, IGNORE));

        assertEquals("The difference model urn:uuid:difference has no superseded model. It must supersede the SSH model " + sshModelId + " of the network",
            e.getMessage());
    }

    @Test
    void idOfTheSshModelFails() {
        CgmesDifferenceModel difference = new CgmesDifferenceModel(header(sshModelId, Set.of(sshModelId), sshProfile),
            null, null, List.of(), List.of());

        PowsyblException e = assertThrows(PowsyblException.class, () -> CgmesDifferenceImport.plan(network, difference, IGNORE));

        assertEquals("The difference model has the id " + sshModelId + " of the SSH model of the network. A difference must have a new id", e.getMessage());
    }

    @Test
    void headerWithoutIdFails() {
        CgmesMetadataModel header = new CgmesMetadataModelImpl(CgmesSubset.UNKNOWN, "powsybl.org")
            .setVersion(2)
            .addSupersedes(sshModelId)
            .setProfile(sshProfile);
        CgmesDifferenceModel difference = new CgmesDifferenceModel(header, null, null, List.of(), List.of());

        PowsyblException e = assertThrows(PowsyblException.class, () -> CgmesDifferenceImport.plan(network, difference, IGNORE));

        assertEquals("The difference model can not be imported: its header has no id", e.getMessage());
    }

    @Test
    void networkWithoutSshModelFails() {
        Network withoutMetadata = EurostagTutorialExample1Factory.create();
        CgmesDifferenceModel difference = difference(List.of(), List.of());

        PowsyblException e = assertThrows(PowsyblException.class, () -> CgmesDifferenceImport.plan(withoutMetadata, difference, IGNORE));

        assertEquals("The difference model urn:uuid:difference can not be imported: the network sim1 has no SSH model in its CGMES metadata, "
            + "so the plan can not check the superseded model", e.getMessage());
    }

    // Unsupported content is refused before any write

    private void assertUnsupported(CgmesDifferenceModel difference, String reason) {
        String before = CgmesTestModels.iidmData(network);

        PowsyblException e = assertThrows(PowsyblException.class, () -> CgmesDifferenceImport.plan(network, difference, FAIL));

        assertTrue(e.getMessage().startsWith(UNSUPPORTED + reason + ". "), e.getMessage());
        assertTrue(e.getMessage().contains("See the section \"SSH difference export\""), e.getMessage());
        assertEquals(before, CgmesTestModels.iidmData(network));
    }

    /**
     * With IGNORE, the plan logs the unsupported content of the first subject, leaves out this subject, and keeps the change of the load.
     */
    private void assertIgnored(List<CgmesStatement> reverse, List<CgmesStatement> forward, String reason) {
        List<CgmesStatement> allReverse = new ArrayList<>(reverse);
        allReverse.addAll(loadDifference().reverse());
        List<CgmesStatement> allForward = new ArrayList<>(forward);
        allForward.addAll(loadDifference().forward());

        CgmesDifferencePlan plan = CgmesDifferenceImport.plan(network, difference(allReverse, allForward), IGNORE);

        assertEquals(List.of(new CgmesObjectChange(loadObject, withValue(loadObject, P, "610"))), plan.changes());
        assertEquals(1, warnings().size());
        assertTrue(warnings().get(0).startsWith(UNSUPPORTED + reason + ". "), warnings().get(0));
    }

    @Test
    void addedObjectIsRefused() {
        List<CgmesStatement> forward = List.of(type("_NEW", "EnergyConsumer"), literal("_NEW", P, "10"));
        String reason = "the difference adds the object _NEW of class EnergyConsumer";
        assertUnsupported(difference(List.of(), forward), reason);
        assertIgnored(List.of(), forward, reason);
    }

    @Test
    void removedObjectIsRefused() {
        String subject = "_" + load.getId();
        List<CgmesStatement> reverse = List.of(type(subject, "EnergyConsumer"), literal(subject, P, value(loadObject, P)));
        assertUnsupported(difference(reverse, List.of()), "the difference removes the object " + subject + " of class EnergyConsumer");
    }

    @Test
    void unknownSubjectIsRefused() {
        List<CgmesStatement> reverse = List.of(literal("_UNKNOWN", P, "1"));
        List<CgmesStatement> forward = List.of(literal("_UNKNOWN", P, "2"));
        String reason = "the network has no object _UNKNOWN";
        assertUnsupported(difference(reverse, forward), reason);
        assertIgnored(reverse, forward, reason);
    }

    @Test
    void nonSshProfileIsRefused() {
        CgmesDifferenceModel difference = new CgmesDifferenceModel(header(DIFFERENCE_ID, Set.of(sshModelId), CgmesNamespace.CIM_16_EQ_PROFILE),
            null, null, loadDifference().reverse(), loadDifference().forward());

        assertUnsupported(difference, "the difference model has the profile " + CgmesNamespace.CIM_16_EQ_PROFILE + ", but the import supports only the SSH profile "
            + sshProfile + " of the network");

        // With IGNORE, the plan logs the profile and checks the statements
        CgmesDifferencePlan plan = CgmesDifferenceImport.plan(network, difference, IGNORE);
        assertEquals(1, plan.changes().size());
        assertEquals(1, warnings().size());
    }

    @Test
    void headerWithoutProfileIsRefused() {
        CgmesDifferenceModel difference = new CgmesDifferenceModel(header(DIFFERENCE_ID, Set.of(sshModelId), null),
            null, null, List.of(), List.of());

        assertUnsupported(difference, "the header of the difference model has no profile");
    }

    @Test
    void subjectWithoutSshObjectIsRefused() {
        // The SSH export of a line writes only its terminals
        String line = network.getLines().iterator().next().getId();
        List<CgmesStatement> reverse = List.of(literal(line, "IdentifiedObject.name", "a"));
        List<CgmesStatement> forward = List.of(literal(line, "IdentifiedObject.name", "b"));
        String reason = "the SSH export of the network writes no object " + line;
        assertUnsupported(difference(reverse, forward), reason);
        assertIgnored(reverse, forward, reason);
    }

    @Test
    void otherClassIsRefused() {
        String subject = "_" + load.getId();
        List<CgmesStatement> reverse = List.of(type(subject, "ConformLoad"), literal(subject, P, value(loadObject, P)));
        List<CgmesStatement> forward = List.of(type(subject, "ConformLoad"), literal(subject, P, "610"));
        assertUnsupported(difference(reverse, forward),
            "the difference gives the class [ConformLoad] to the object " + subject + ", but its class in the network is EnergyConsumer");
    }

    @Test
    void propertyOutsideTheExportIsRefused() {
        String subject = "_" + load.getId();
        List<CgmesStatement> reverse = List.of(literal(subject, "IdentifiedObject.name", "a"));
        List<CgmesStatement> forward = List.of(literal(subject, "IdentifiedObject.name", "b"));
        assertUnsupported(difference(reverse, forward), "the SSH export writes no property IdentifiedObject.name for EnergyConsumer " + subject);
    }

    @Test
    void secondValueIsRefused() {
        String subject = "_" + load.getId();
        List<CgmesStatement> reverse = List.of(literal(subject, P, value(loadObject, P)));
        List<CgmesStatement> forward = List.of(literal(subject, P, "610"), literal(subject, P, "620"));
        assertUnsupported(difference(reverse, forward), "the difference gives more than one value to EnergyConsumer " + subject + " " + P);
    }

    @Test
    void removedValueIsRefused() {
        String subject = "_" + load.getId();
        List<CgmesStatement> reverse = List.of(literal(subject, P, value(loadObject, P)), literal(subject, Q, value(loadObject, Q)));
        List<CgmesStatement> forward = List.of(literal(subject, P, "610"));
        assertUnsupported(difference(reverse, forward),
            "the difference removes the value of EnergyConsumer " + subject + " " + Q + " and gives no new value");
    }

    @Test
    void resourceInsteadOfLiteralIsRefused() {
        String subject = "_" + load.getId();
        List<CgmesStatement> reverse = List.of(literal(subject, P, value(loadObject, P)));
        List<CgmesStatement> forward = List.of(new CgmesStatement(subject, P, "#_610", true));
        assertUnsupported(difference(reverse, forward),
            "the value #_610 of EnergyConsumer " + subject + " " + P + " is a resource, but the export writes a literal");
    }

    @Test
    void sshProfileOfAnotherCimVersionIsRefused() {
        String otherProfile = sshProfile.equals(CgmesNamespace.CIM_16_SSH_PROFILE) ? CgmesNamespace.CIM_100_SSH_PROFILE : CgmesNamespace.CIM_16_SSH_PROFILE;
        CgmesDifferenceModel difference = new CgmesDifferenceModel(header(DIFFERENCE_ID, Set.of(sshModelId), otherProfile),
            null, null, loadDifference().reverse(), loadDifference().forward());

        assertUnsupported(difference, "the difference model has the profile " + otherProfile + ", but the import supports only the SSH profile "
            + sshProfile + " of the network");
    }

    @Test
    void encodedSubjectIsFound() {
        // A network built in code, with a load id that the export encodes, and the SSH model in its CGMES metadata
        Network encoded = EurostagTutorialExample1Factory.create();
        Load encodedLoad = encoded.getVoltageLevel("VLLOAD").newLoad().setId("LOAD 2").setBus("NLOAD").setP0(10.0).setQ0(5.0).add();
        encoded.newExtension(CgmesMetadataModelsAdder.class)
            .newModel()
            .setSubset(CgmesSubset.STEADY_STATE_HYPOTHESIS)
            .setId("urn:uuid:ssh")
            .setVersion(1)
            .setModelingAuthoritySet("powsybl.org")
            .addProfile(sshProfile(encoded))
            .add()
            .add();
        CgmesObject current = currentObject(encoded, encodedLoad, "EnergyConsumer");
        String subject = CgmesExportUtil.toRdfAbout(encodedLoad.getId(), new CgmesExportContext(encoded)).substring(1);
        assertEquals("_LOAD+2", subject);
        CgmesDifferenceModel difference = new CgmesDifferenceModel(header(DIFFERENCE_ID, Set.of("urn:uuid:ssh"), sshProfile(encoded)), null, null,
            List.of(literal(subject, P, value(current, P))), List.of(literal(subject, P, "11")));

        assertEquals(List.of(new CgmesObjectChange(current, withValue(current, P, "11"))), CgmesDifferenceImport.plan(encoded, difference, FAIL).changes());
    }

    @Test
    void generatingUnitIsFoundByItsProperty() {
        Network base = EurostagTutorialExample1Factory.create();
        base.getGenerator("GEN").newExtension(ActivePowerControlAdder.class).withParticipate(true).withDroop(4.0).withParticipationFactor(0.8).add();
        Network withGeneratingUnit = CgmesTestModels.cgmesRoundTrip(base);
        String sshId = withGeneratingUnit.getExtension(CgmesMetadataModels.class).getModelForSubset(CgmesSubset.STEADY_STATE_HYPOTHESIS).orElseThrow().getId();
        Generator generator = withGeneratingUnit.getGenerator("GEN");
        String generatingUnit = generator.getProperty(Conversion.PROPERTY_GENERATING_UNIT);
        List<CgmesObject> objects = new ArrayList<>();
        SteadyStateHypothesisExport.export(withGeneratingUnit, objects::add,
            new CgmesExportContext(withGeneratingUnit).setSshExportedIdentifiables(List.of(generator)));
        CgmesObject current = objects.stream().filter(o -> o.subject().equals(generatingUnit)).findFirst().orElseThrow();
        String normalPf = current.properties().get(0).predicate();
        assertEquals("GeneratingUnit.normalPF", normalPf);
        String subject = "_" + generatingUnit;
        CgmesDifferenceModel difference = new CgmesDifferenceModel(header(DIFFERENCE_ID, Set.of(sshId), sshProfile(withGeneratingUnit)), null, null,
            List.of(literal(subject, normalPf, value(current, normalPf))), List.of(literal(subject, normalPf, "0.5")));

        assertEquals(List.of(new CgmesObjectChange(current, withValue(current, normalPf, "0.5"))),
            CgmesDifferenceImport.plan(withGeneratingUnit, difference, FAIL).changes());
    }

    @Test
    void twoFormsOfOneSubjectAreRefused() {
        String withUnderscore = "_" + load.getId();
        String withoutUnderscore = load.getId();
        List<CgmesStatement> reverse = List.of(literal(withUnderscore, P, value(loadObject, P)));
        List<CgmesStatement> forward = List.of(literal(withoutUnderscore, P, "610"));
        String reason = "the difference gives the object " + loadObject.subject() + " with more than one subject: ["
            + withoutUnderscore + ", " + withUnderscore + "]";
        assertUnsupported(difference(reverse, forward), reason);

        // With IGNORE, both forms are left out
        assertTrue(CgmesDifferenceImport.plan(network, difference(reverse, forward), IGNORE).changes().isEmpty());
        assertEquals(2, warnings().size());
    }

    @Test
    void resourceInTheReverseIsRefused() {
        String subject = "_" + load.getId();
        List<CgmesStatement> reverse = List.of(new CgmesStatement(subject, P, value(loadObject, P), true));
        List<CgmesStatement> forward = List.of(literal(subject, P, "610"));
        assertUnsupported(difference(reverse, forward),
            "the value " + value(loadObject, P) + " of EnergyConsumer " + subject + " " + P + " is a resource, but the export writes a literal");
    }

    @Test
    void propertyThatTheUpdateDoesNotReadIsLeftOut() {
        CgmesObject control = currentObject(network, network.getGenerator("GEN"), "RegulatingControl");
        String subject = control.subject();
        // The reverse values are not the values of the network, but the update does not read these properties: no conflict
        CgmesDifferenceModel notRead = difference(
            List.of(literal(subject, DISCRETE, "true"), literal(subject, DEADBAND, "0.5")),
            List.of(literal(subject, DISCRETE, "true"), literal(subject, DEADBAND, "1")));

        assertTrue(CgmesDifferenceImport.plan(network, notRead, FAIL).changes().isEmpty());
    }

    @Test
    void deadbandOfADiscreteControlIsKept() {
        CgmesObject control = currentObject(network, network.getTwoWindingsTransformer("NHV2_NLOAD"), "TapChangerControl");
        String subject = control.subject();
        CgmesDifferenceModel deadband = difference(
            List.of(literal(subject, DEADBAND, value(control, DEADBAND))),
            List.of(literal(subject, DEADBAND, "0.5")));

        List<CgmesObjectChange> changes = CgmesDifferenceImport.plan(network, deadband, FAIL).changes();

        assertEquals(1, changes.size());
        assertEquals("0.5", value(changes.get(0).forward(), DEADBAND));
    }

    @Test
    void subjectWithoutChangeGivesNoChange() {
        String subject = "_" + load.getId();
        CgmesDifferenceModel onlyClass = difference(List.of(type(subject, "EnergyConsumer")), List.of(type(subject, "EnergyConsumer")));
        CgmesDifferenceModel sameValue = difference(List.of(literal(subject, P, value(loadObject, P))), List.of(literal(subject, P, value(loadObject, P))));

        assertTrue(CgmesDifferenceImport.plan(network, onlyClass, FAIL).changes().isEmpty());
        assertTrue(CgmesDifferenceImport.plan(network, sameValue, FAIL).changes().isEmpty());
    }

    @Test
    void secondValueInTheReverseIsRefused() {
        String subject = "_" + load.getId();
        List<CgmesStatement> reverse = List.of(literal(subject, P, value(loadObject, P)), literal(subject, P, "620"));
        List<CgmesStatement> forward = List.of(literal(subject, P, "610"));
        assertUnsupported(difference(reverse, forward), "the difference gives more than one value to EnergyConsumer " + subject + " " + P);
    }

    @Test
    void otherClassOnEachSideIsRefused() {
        String subject = "_" + load.getId();
        List<CgmesStatement> reverse = List.of(type(subject, "EnergyConsumer"), literal(subject, P, value(loadObject, P)));
        List<CgmesStatement> forward = List.of(type(subject, "ConformLoad"), literal(subject, P, "610"));
        assertUnsupported(difference(reverse, forward),
            "the difference gives the class [EnergyConsumer, ConformLoad] to the object " + subject + ", but its class in the network is EnergyConsumer");
    }
}
