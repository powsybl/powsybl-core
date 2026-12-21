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
import com.powsybl.cgmes.conversion.export.SshDifferenceStatements;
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
import com.powsybl.commons.report.PowsyblCoreReportResourceBundle;
import com.powsybl.commons.report.ReportNode;
import com.powsybl.commons.test.PowsyblTestReportResourceBundle;
import com.powsybl.iidm.network.Generator;
import com.powsybl.iidm.network.Identifiable;
import com.powsybl.iidm.network.Load;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.NetworkEventRecorder;
import com.powsybl.iidm.network.NetworkListener;
import com.powsybl.iidm.network.TopologyKind;
import com.powsybl.iidm.network.TwoWindingsTransformer;
import com.powsybl.iidm.network.VoltageLevel;
import com.powsybl.iidm.network.events.UpdateNetworkEvent;
import com.powsybl.iidm.network.extensions.ActivePowerControlAdder;
import com.powsybl.iidm.network.test.EurostagTutorialExample1Factory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static com.powsybl.cgmes.conversion.export.SshExportedIdentifiables.UnsupportedChangeBehavior.FAIL;
import static com.powsybl.cgmes.conversion.export.SshExportedIdentifiables.UnsupportedChangeBehavior.IGNORE;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The plan of the import of an SSH difference model checks the difference and writes nothing to the network.
 * The apply writes the changes of the plan to the network.
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
class CgmesDifferenceImportTest {

    private static final String DIFFERENCE_ID = "urn:uuid:difference";
    private static final String P = "EnergyConsumer.p";
    private static final String Q = "EnergyConsumer.q";
    private static final String STEP = "TapChanger.step";
    private static final String TARGET_VALUE = "RegulatingControl.targetValue";
    private static final String UNSUPPORTED = "The difference model can not be imported: ";
    private static final String APPLY_FAILURE_DOC = "See the section \"Apply of a plan\" of the CGMES import documentation "
        + "(docs/grid_exchange_formats/cgmes/import.md).";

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
        CgmesDifferenceModel difference = new CgmesDifferenceModel(header(DIFFERENCE_ID, Set.of(sshModelId), CgmesNamespace.CIM_16_TP_PROFILE),
            null, null, loadDifference().reverse(), loadDifference().forward());

        assertUnsupported(difference, "the difference model has the profile " + CgmesNamespace.CIM_16_TP_PROFILE + ", but the import supports only the SSH profile "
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

    // The SSH export writes P in the CIM namespace: the same name in the eu namespace is another property
    @Test
    void propertyInAnotherNamespaceIsRefused() {
        String subject = "_" + load.getId();
        String eu = "http://iec.ch/TC57/CIM100-European#";
        List<CgmesStatement> reverse = List.of(new CgmesStatement(subject, P, value(loadObject, P), false, eu));
        List<CgmesStatement> forward = List.of(new CgmesStatement(subject, P, "610", false, eu));
        assertUnsupported(difference(reverse, forward), "the SSH export writes no property " + eu + P + " for EnergyConsumer " + subject);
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

    // The apply

    /**
     * The difference of the active power of the load, from one value to another, with the given header and no dates.
     */
    private CgmesDifferenceModel chainDifference(String id, String supersedes, String reverseP, String forwardP) {
        String subject = "_" + load.getId();
        String q = value(loadObject, Q);
        return new CgmesDifferenceModel(header(id, Set.of(supersedes), sshProfile), null, null,
            List.of(literal(subject, P, reverseP), literal(subject, Q, q)),
            List.of(literal(subject, P, forwardP), literal(subject, Q, q)));
    }

    private static void planAndApply(Network network, CgmesDifferenceModel difference) {
        CgmesDifferenceImport.apply(network, CgmesDifferenceImport.plan(network, difference, FAIL), ReportNode.NO_OP);
    }

    private CgmesMetadataModel sshModel() {
        return network.getExtension(CgmesMetadataModels.class).getModelForSubset(CgmesSubset.STEADY_STATE_HYPOTHESIS).orElseThrow();
    }

    /**
     * The subset, the id and the version of each model of the network that is not the SSH model.
     */
    private Set<String> otherModels() {
        return network.getExtension(CgmesMetadataModels.class).getModels().stream()
            .filter(m -> m.getSubset() != CgmesSubset.STEADY_STATE_HYPOTHESIS)
            .map(m -> m.getSubset() + " " + m.getId() + " " + m.getVersion())
            .collect(Collectors.toSet());
    }

    @Test
    void applyChangesTheNetwork() {
        planAndApply(network, loadDifference());

        assertEquals(610.0, load.getP0());
    }

    @Test
    void sshModelTakesTheIdTheVersionTheDescriptionAndTheSupersedesOfTheDifference() {
        CgmesMetadataModel before = sshModel();
        Set<String> profiles = Set.copyOf(before.getProfiles());
        Set<String> dependentOn = Set.copyOf(before.getDependentOn());
        String modelingAuthoritySet = before.getModelingAuthoritySet();
        Set<String> otherModels = otherModels();
        CgmesDifferenceModel difference = loadDifference();
        difference.header().setDescription("The difference").setVersion(7);

        planAndApply(network, difference);

        CgmesMetadataModel after = sshModel();
        assertEquals(DIFFERENCE_ID, after.getId());
        assertEquals(7, after.getVersion());
        assertEquals("The difference", after.getDescription());
        assertEquals(Set.of(sshModelId), after.getSupersedes());
        assertEquals(profiles, after.getProfiles());
        assertEquals(dependentOn, after.getDependentOn());
        assertEquals(modelingAuthoritySet, after.getModelingAuthoritySet());
        assertEquals(otherModels, otherModels());
    }

    @Test
    void caseDateTakesTheScenarioTimeOfTheDifferenceInUtc() {
        ZonedDateTime scenarioTime = ZonedDateTime.parse("2026-12-09T10:00:00+01:00");
        ZonedDateTime created = ZonedDateTime.parse("2026-12-09T09:00:00+01:00");
        CgmesDifferenceModel difference = loadDifference();

        planAndApply(network, new CgmesDifferenceModel(difference.header(), scenarioTime, created, difference.reverse(), difference.forward()));

        assertEquals(scenarioTime.toInstant(), network.getCaseDate().toInstant());
        assertEquals(ZoneOffset.UTC, network.getCaseDate().getOffset());
        assertEquals(60, network.getForecastDistance());
    }

    @Test
    void differenceWithoutDatesKeepsTheInstantToTheSecondAndTheForecastDistance() {
        network.setCaseDate(ZonedDateTime.parse("2026-12-09T10:00:00.123+01:00"));
        network.setForecastDistance(30);

        planAndApply(network, loadDifference());

        assertEquals(ZonedDateTime.parse("2026-12-09T09:00:00Z").toInstant(), network.getCaseDate().toInstant());
        assertEquals(ZoneOffset.UTC, network.getCaseDate().getOffset());
        assertEquals(30, network.getForecastDistance());
    }

    @Test
    void planWithoutChangesChangesOnlyTheSshModel() {
        String p = value(loadObject, P);
        CgmesDifferenceModel noChange = chainDifference(DIFFERENCE_ID, sshModelId, p, p);
        CgmesDifferencePlan plan = CgmesDifferenceImport.plan(network, noChange, FAIL);
        assertTrue(plan.changes().isEmpty());

        CgmesDifferenceImport.apply(network, plan, ReportNode.NO_OP);

        assertEquals(DIFFERENCE_ID, sshModel().getId());
        assertEquals(600.0, load.getP0());
        planAndApply(network, chainDifference("urn:uuid:second", DIFFERENCE_ID, p, "610"));
        assertEquals(610.0, load.getP0());
    }

    /**
     * The SSH update sets the state variables of all the elements again, also of the elements without a change.
     */
    @Test
    void applyResetsTheStateVariablesOfAnElementWithoutChange() {
        Generator generator = network.getGenerators().iterator().next();
        generator.getTerminal().setP(-123.0);

        planAndApply(network, loadDifference());

        assertNotEquals(-123.0, generator.getTerminal().getP());
    }

    @Test
    void applyOfAPlanWithoutIdFails() {
        CgmesDifferencePlan plan = CgmesDifferenceImport.plan(network, loadDifference(), FAIL);
        CgmesMetadataModel header = new CgmesMetadataModelImpl(CgmesSubset.UNKNOWN, "powsybl.org")
            .setVersion(2)
            .addSupersedes(sshModelId)
            .setProfile(sshProfile);
        CgmesDifferencePlan planWithoutId = new CgmesDifferencePlan(
            new CgmesDifferenceModel(header, null, null, plan.difference().reverse(), plan.difference().forward()), plan.changes());

        PowsyblException e = assertThrows(PowsyblException.class, () -> CgmesDifferenceImport.apply(network, planWithoutId, ReportNode.NO_OP));

        assertEquals("The difference model can not be imported: its header has no id", e.getMessage());
        assertEquals(600.0, load.getP0());
    }

    /**
     * A second difference that supersedes the first one applies; one that supersedes the SSH model of before fails.
     */
    @Test
    void secondDifferenceOfAChainApplies() {
        planAndApply(network, chainDifference("urn:uuid:first", sshModelId, value(loadObject, P), "610"));

        planAndApply(network, chainDifference("urn:uuid:second", "urn:uuid:first", "610", "620"));

        assertEquals(620.0, load.getP0());
        assertEquals("urn:uuid:second", sshModel().getId());
        CgmesDifferenceModel oldBase = chainDifference("urn:uuid:third", sshModelId, "620", "630");
        PowsyblException e = assertThrows(PowsyblException.class, () -> CgmesDifferenceImport.plan(network, oldBase, FAIL));
        assertEquals("The difference model urn:uuid:third supersedes [" + sshModelId + "], but the SSH model of the network is urn:uuid:second", e.getMessage());
    }

    @Test
    void samePlanDoesNotApplyTwoTimes() {
        CgmesDifferencePlan plan = CgmesDifferenceImport.plan(network, loadDifference(), FAIL);
        CgmesDifferenceImport.apply(network, plan, ReportNode.NO_OP);
        load.setP0(600.0);

        PowsyblException e = assertThrows(PowsyblException.class, () -> CgmesDifferenceImport.apply(network, plan, ReportNode.NO_OP));

        assertEquals("The difference model urn:uuid:difference supersedes [" + sshModelId + "], but the SSH model of the network is urn:uuid:difference", e.getMessage());
        assertEquals(600.0, load.getP0());
    }

    // A failed apply leaves the network unchanged

    /**
     * The active power of the load to 610, and the step of the ratio tap changer of NHV2_NLOAD.
     */
    private CgmesDifferenceModel loadAndTapStepDifference(String step) {
        String loadSubject = "_" + load.getId();
        CgmesObject tapChanger = currentObject(network, network.getTwoWindingsTransformer("NHV2_NLOAD"), "RatioTapChanger");
        return difference(
            List.of(literal(loadSubject, P, value(loadObject, P)), literal(tapChanger.subject(), STEP, value(tapChanger, STEP))),
            List.of(literal(loadSubject, P, "610"), literal(tapChanger.subject(), STEP, step)));
    }

    @Test
    void tapStepInRangeApplies() {
        planAndApply(network, loadAndTapStepDifference("2"));

        assertEquals(610.0, load.getP0());
        assertEquals(2, network.getTwoWindingsTransformer("NHV2_NLOAD").getRatioTapChanger().getTapPosition());
    }

    /**
     * The target values of the plan that the SSH export of the network does not give after the apply.
     * The comparison is that of {@link CgmesDifferenceImport#plan}.
     */
    private static List<String> mismatches(Network network, CgmesDifferencePlan plan) {
        List<CgmesStatement> forward = plan.changes().stream().flatMap(change -> change.forwardStatements().stream()).toList();
        SshDifferenceStatements currentObjects = SshDifferenceStatements.of(network, List.of(), forward);
        List<String> mismatches = new ArrayList<>();
        for (CgmesObjectChange change : plan.changes()) {
            CgmesObject target = change.forward();
            Map<String, String> values = new HashMap<>();
            Optional.ofNullable(currentObjects.current(target.subject()))
                .ifPresent(current -> current.properties().forEach(p -> values.put(p.predicate(), p.object())));
            for (CgmesProperty property : target.properties()) {
                if (!CgmesProperty.sameObject(property.object(), values.get(property.predicate()))) {
                    mismatches.add(target.type() + " " + target.subject() + " " + property.predicate() + ": target " + property.object()
                        + ", network " + values.get(property.predicate()));
                }
            }
        }
        return mismatches;
    }

    /**
     * The SSH update ignores a tap step out of range with no exception. The check of the target values after the apply finds it.
     */
    @Test
    void tapStepOutOfRangeIsIgnoredWithNoException() {
        String tapChanger = currentObject(network, network.getTwoWindingsTransformer("NHV2_NLOAD"), "RatioTapChanger").subject();
        CgmesDifferencePlan plan = CgmesDifferenceImport.plan(network, loadAndTapStepDifference("99"), FAIL);

        CgmesDifferenceImport.apply(network, plan, ReportNode.NO_OP);

        assertEquals(610.0, load.getP0());
        assertEquals(List.of("RatioTapChanger " + tapChanger + " TapChanger.step: target 99, network 1"), mismatches(network, plan));
    }

    @Test
    void failureInTheUpdateLeavesTheNetworkUnchanged() {
        String before = CgmesTestModels.xiidm(network);
        CgmesDifferencePlan plan = CgmesDifferenceImport.plan(network, loadAndTapStepDifference("2"), FAIL);
        ReportNode failingReportNode = CgmesTestModels.failingReportNode(new PowsyblException("Failure in the update"));

        PowsyblException e = assertThrows(PowsyblException.class, () -> CgmesDifferenceImport.apply(network, plan, failingReportNode));

        assertEquals("The difference model urn:uuid:difference can not be imported: the SSH update fails: Failure in the update. " + APPLY_FAILURE_DOC,
            e.getMessage());
        assertEquals("Failure in the update", e.getCause().getMessage());
        assertEquals(before, CgmesTestModels.xiidm(network));
    }

    /**
     * An exception of the update that is not a PowsyblException comes as it is.
     */
    @Test
    void otherExceptionInTheUpdateLeavesTheNetworkUnchanged() {
        String before = CgmesTestModels.xiidm(network);
        CgmesDifferencePlan plan = CgmesDifferenceImport.plan(network, loadAndTapStepDifference("2"), FAIL);
        ReportNode failingReportNode = CgmesTestModels.failingReportNode(new IllegalStateException("Failure in the update"));

        IllegalStateException e = assertThrows(IllegalStateException.class, () -> CgmesDifferenceImport.apply(network, plan, failingReportNode));

        assertEquals("Failure in the update", e.getMessage());
        assertEquals(before, CgmesTestModels.xiidm(network));
    }

    /**
     * The listeners get the events of the update, then the events of the undo.
     */
    @Test
    void failedApplyEmitsTheEventsOfTheUpdateAndOfTheUndo() {
        CgmesDifferencePlan plan = CgmesDifferenceImport.plan(network, loadAndTapStepDifference("2"), FAIL);
        ReportNode failingReportNode = CgmesTestModels.failingReportNode(new PowsyblException("Failure in the update"));
        NetworkEventRecorder recorder = new NetworkEventRecorder();
        network.addListener(recorder);

        assertThrows(PowsyblException.class, () -> CgmesDifferenceImport.apply(network, plan, failingReportNode));

        network.removeListener(recorder);
        List<Object> p0Values = recorder.getEvents().stream()
            .filter(UpdateNetworkEvent.class::isInstance)
            .map(UpdateNetworkEvent.class::cast)
            .filter(e -> e.id().equals(load.getId()) && e.attribute().equals("p0"))
            .map(UpdateNetworkEvent::newValue)
            .toList();
        assertEquals(List.of(610.0, 600.0), p0Values);
    }

    /**
     * A listener changes a rated voltage of a transformer during the update: this change has no undo.
     */
    @Test
    void failedUndoIsASuppressedException() {
        CgmesDifferencePlan plan = CgmesDifferenceImport.plan(network, loadAndTapStepDifference("2"), FAIL);
        ReportNode failingReportNode = CgmesTestModels.failingReportNode(new PowsyblException("Failure in the update"));
        TwoWindingsTransformer twt = network.getTwoWindingsTransformers().iterator().next();
        network.addListener(new NetworkListener() {
            @Override
            public void onUpdate(Identifiable<?> identifiable, String attribute, String variantId, Object oldValue, Object newValue) {
                if (identifiable == load && "p0".equals(attribute)) {
                    twt.setRatedU1(twt.getRatedU1() + 1.0);
                }
            }
        });

        PowsyblException e = assertThrows(PowsyblException.class, () -> CgmesDifferenceImport.apply(network, plan, failingReportNode));

        assertTrue(e.getMessage().contains("the SSH update fails"), e.getMessage());
        assertEquals(1, e.getSuppressed().length);
        assertTrue(e.getSuppressed()[0].getMessage().startsWith("The update can not be undone: the event UpdateNetworkEvent[id=" + twt.getId() + ", attribute=ratedU1"),
            e.getSuppressed()[0].getMessage());
    }

    private static long count(ReportNode reportNode, String messageKey) {
        return (messageKey.equals(reportNode.getMessageKey()) ? 1 : 0)
            + reportNode.getChildren().stream().mapToLong(child -> count(child, messageKey)).sum();
    }

    /**
     * The report node gets the reports of the update.
     */
    @Test
    void reportNodeGetsTheReportsOfOneUpdate() {
        ReportNode reportNode = ReportNode.newRootReportNode()
            .withResourceBundles(PowsyblTestReportResourceBundle.TEST_BASE_NAME, PowsyblCoreReportResourceBundle.BASE_NAME)
            .withMessageTemplate("test")
            .build();

        CgmesDifferenceImport.apply(network, CgmesDifferenceImport.plan(network, loadDifference(), FAIL), reportNode);

        assertEquals(610.0, load.getP0());
        assertEquals(1, count(reportNode, "core.cgmes.conversion.fixingBoundaryLinesIssues"));
    }

    /**
     * A target with the same value as the network in another form than the export is not a mismatch.
     */
    @Test
    void targetInAnotherFormThanTheExportIsApplied() {
        CgmesDifferencePlan plan = CgmesDifferenceImport.plan(network, loadAndTapStepDifference("2.0"), FAIL);

        CgmesDifferenceImport.apply(network, plan, ReportNode.NO_OP);

        assertEquals(2, network.getTwoWindingsTransformer("NHV2_NLOAD").getRatioTapChanger().getTapPosition());
        assertEquals(List.of(), mismatches(network, plan));
    }

    /**
     * A network of substations in a chain, each with a generator that regulates its voltage and a load, after a CGMES round trip.
     */
    private static Network chainNetwork(int substations) {
        Network chain = Network.create("chain", "test");
        for (int i = 0; i < substations; i++) {
            VoltageLevel vl = chain.newSubstation().setId("S" + i).add()
                .newVoltageLevel().setId("VL" + i).setNominalV(400).setTopologyKind(TopologyKind.BUS_BREAKER).add();
            String bus = "B" + i;
            vl.getBusBreakerView().newBus().setId(bus).add();
            vl.newGenerator().setId("G" + i).setBus(bus).setConnectableBus(bus)
                .setMinP(0).setMaxP(500).setTargetP(100).setTargetV(400).setVoltageRegulatorOn(true).add();
            vl.newLoad().setId("L" + i).setBus(bus).setConnectableBus(bus).setP0(90).setQ0(10).add();
            if (i > 0) {
                chain.newLine().setId("LN" + i)
                    .setVoltageLevel1("VL" + (i - 1)).setBus1("B" + (i - 1)).setConnectableBus1("B" + (i - 1))
                    .setVoltageLevel2("VL" + i).setBus2(bus).setConnectableBus2(bus)
                    .setR(1).setX(10).setG1(0).setB1(0).setG2(0).setB2(0)
                    .add();
            }
        }
        return CgmesTestModels.cgmesRoundTrip(chain);
    }

    /**
     * The active power of all the loads, then a target voltage of -5 for the last generator, that the SSH update ignores with no exception.
     */
    @Test
    void ignoredTargetOfTheLastObjectIsFoundAfterTheApply() {
        Network chain = chainNetwork(20);
        String chainSshModelId = chain.getExtension(CgmesMetadataModels.class).getModelForSubset(CgmesSubset.STEADY_STATE_HYPOTHESIS).orElseThrow().getId();
        List<CgmesStatement> reverse = new ArrayList<>();
        List<CgmesStatement> forward = new ArrayList<>();
        for (Load chainLoad : chain.getLoads()) {
            CgmesObject consumer = currentObject(chain, chainLoad, "EnergyConsumer");
            reverse.add(literal(consumer.subject(), P, value(consumer, P)));
            forward.add(literal(consumer.subject(), P, "95"));
        }
        CgmesObject control = currentObject(chain, chain.getGenerator("G19"), "RegulatingControl");
        reverse.add(literal(control.subject(), TARGET_VALUE, value(control, TARGET_VALUE)));
        forward.add(literal(control.subject(), TARGET_VALUE, "-5"));
        CgmesDifferenceModel difference = new CgmesDifferenceModel(header(DIFFERENCE_ID, Set.of(chainSshModelId), sshProfile(chain)), null, null, reverse, forward);
        CgmesDifferencePlan plan = CgmesDifferenceImport.plan(chain, difference, FAIL);
        assertEquals(21, plan.changes().size());

        CgmesDifferenceImport.apply(chain, plan, ReportNode.NO_OP);

        assertEquals(95.0, chain.getLoad("L19").getP0());
        assertEquals(List.of("RegulatingControl " + control.subject() + " RegulatingControl.targetValue: target -5, network " + value(control, TARGET_VALUE)),
            mismatches(chain, plan));
    }
}
