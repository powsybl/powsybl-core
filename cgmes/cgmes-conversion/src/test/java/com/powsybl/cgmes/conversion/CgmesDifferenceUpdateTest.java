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
import com.powsybl.cgmes.conversion.export.SteadyStateHypothesisExport;
import com.powsybl.cgmes.extensions.CgmesMetadataModels;
import com.powsybl.cgmes.model.CgmesMetadataModel;
import com.powsybl.cgmes.model.CgmesSubset;
import com.powsybl.commons.PowsyblException;
import com.powsybl.commons.datasource.MemDataSource;
import com.powsybl.commons.parameters.Parameter;
import com.powsybl.commons.report.ReportNode;
import com.powsybl.commons.xml.XmlUtil;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.NetworkEventRecorder;
import com.powsybl.iidm.network.events.UpdateNetworkEvent;
import com.powsybl.iidm.network.test.EurostagTutorialExample1Factory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Properties;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static com.powsybl.cgmes.conversion.export.SshExportedIdentifiables.UnsupportedChangeBehavior.FAIL;
import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link Network#update} with a data source that contains a CGMES difference model file reads, plans and applies the difference.
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
class CgmesDifferenceUpdateTest {

    private static final String DIFFERENCE_FILE = "difference_SSH.xml";
    private static final String EQ_DIFFERENCE_FILE = "difference_EQ.xml";
    private static final String EQ_DIFFERENCE = "urn:uuid:eq-difference";
    private static final String FIRST = "urn:uuid:first";
    private static final String SECOND = "urn:uuid:second";
    private static final String LOAD = "LOAD";
    private static final String LINE = "NHV1_NHV2_1";

    private Network sender;
    private Network receiver;

    @BeforeEach
    void setUp() {
        // The sender and the receiver load the same CGMES model
        MemDataSource model = CgmesTestModels.cgmesFiles(EurostagTutorialExample1Factory.create());
        sender = Network.read(model);
        receiver = Network.read(model);
    }

    private static String sshModelId(Network network) {
        return sshModel(network).getId();
    }

    private static CgmesMetadataModel sshModel(Network network) {
        return network.getExtension(CgmesMetadataModels.class).getModelForSubset(CgmesSubset.STEADY_STATE_HYPOTHESIS).orElseThrow();
    }

    private static CgmesMetadataModel eqModel(Network network) {
        return network.getExtension(CgmesMetadataModels.class).getModelForSubset(CgmesSubset.EQUIPMENT).orElseThrow();
    }

    /**
     * The difference file of the change of the active power of the load of the sender, with the given id and superseded model.
     */
    private byte[] differenceFile(double p0, String id, String supersedes) throws XMLStreamException {
        return differenceFile(LOAD, p0, id, supersedes);
    }

    private byte[] differenceFile(String loadId, double p0, String id, String supersedes) throws XMLStreamException {
        return differenceFile(loadId, p0, id, supersedes, header -> { });
    }

    private byte[] differenceFile(String loadId, double p0, String id, String supersedes, Consumer<CgmesMetadataModel> headerChange)
        throws XMLStreamException {
        NetworkEventRecorder recorder = new NetworkEventRecorder();
        sender.addListener(recorder);
        sender.getLoad(loadId).setP0(p0);
        sender.removeListener(recorder);
        CgmesExportContext context = new CgmesExportContext(sender).setSshDifferenceEvents(recorder.getEvents(), FAIL);
        CgmesMetadataModel header = CgmesExport.initializeModelForExport(sender, CgmesSubset.STEADY_STATE_HYPOTHESIS, context, true, true);
        header.setId(id);
        header.clearSupersedes();
        header.addSupersedes(supersedes);
        headerChange.accept(header);
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        XMLStreamWriter writer = XmlUtil.initializeWriter(true, "    ", os);
        SteadyStateHypothesisExport.write(sender, writer, context, header);
        writer.close();
        return os.toByteArray();
    }

    /**
     * The EQ difference file of the change of the resistance of the line of the sender, with the id {@link #EQ_DIFFERENCE} and the version 5.
     * It supersedes the EQ model of the receiver.
     */
    private byte[] eqDifferenceFile(String lineId, double r) throws XMLStreamException {
        NetworkEventRecorder recorder = new NetworkEventRecorder();
        sender.addListener(recorder);
        sender.getLine(lineId).setR(r);
        sender.removeListener(recorder);
        CgmesExportContext context = new CgmesExportContext(sender).setEqDifferenceEvents(recorder.getEvents(), FAIL);
        CgmesMetadataModel header = CgmesExport.initializeModelForExport(sender, CgmesSubset.EQUIPMENT, context, true, true);
        header.setId(EQ_DIFFERENCE);
        header.setVersion(5);
        header.clearSupersedes();
        header.addSupersedes(eqModel(receiver).getId());
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        XMLStreamWriter writer = XmlUtil.initializeWriter(true, "    ", os);
        EquipmentExport.write(sender, writer, context, header);
        writer.close();
        return os.toByteArray();
    }

    private static MemDataSource dataSource(byte[] file) {
        MemDataSource dataSource = new MemDataSource();
        dataSource.putData(DIFFERENCE_FILE, file);
        return dataSource;
    }

    private static Properties behavior(String behavior) {
        Properties properties = new Properties();
        properties.put(CgmesImport.DIFFERENCE_CONFLICT_BEHAVIOR, behavior);
        return properties;
    }

    /**
     * A network read with the rdf:ID of the CGMES objects as identifiers takes a difference with the same import parameters.
     */
    @Test
    void differenceAppliesToANetworkReadWithRdfIds() throws XMLStreamException {
        Properties rdfIds = new Properties();
        rdfIds.put(CgmesImport.SOURCE_FOR_IIDM_ID, CgmesImport.SOURCE_FOR_IIDM_ID_RDFID);
        MemDataSource model = CgmesTestModels.cgmesFiles(EurostagTutorialExample1Factory.create());
        sender = Network.read(model, rdfIds);
        receiver = Network.read(model, rdfIds);
        String loadId = receiver.getLoads().iterator().next().getId();
        MemDataSource difference = dataSource(differenceFile(loadId, 610.0, FIRST, sshModelId(receiver)));

        receiver.update(difference, rdfIds);

        assertEquals(610.0, receiver.getLoad(loadId).getP0());
        assertEquals(FIRST, sshModelId(receiver));
    }

    /**
     * T5. A difference that supersedes the SSH model of before the first update fails.
     */
    @Test
    void chainOfDifferenceFilesApplies() throws XMLStreamException {
        String sshModelId = sshModelId(receiver);
        MemDataSource first = dataSource(differenceFile(610.0, FIRST, sshModelId));
        MemDataSource second = dataSource(differenceFile(620.0, SECOND, FIRST));

        receiver.update(first);
        assertEquals(610.0, receiver.getLoad(LOAD).getP0());
        assertEquals(FIRST, sshModelId(receiver));
        receiver.update(second);

        assertEquals(620.0, receiver.getLoad(LOAD).getP0());
        assertEquals(SECOND, sshModelId(receiver));
        MemDataSource oldBase = dataSource(differenceFile(630.0, "urn:uuid:third", sshModelId));
        PowsyblException e = assertThrows(PowsyblException.class, () -> receiver.update(oldBase));
        assertEquals("The difference model urn:uuid:third supersedes [" + sshModelId + "], but the SSH model of the network is " + SECOND, e.getMessage());
        assertEquals(620.0, receiver.getLoad(LOAD).getP0());
    }

    @Test
    void conflictFailsByDefault() throws XMLStreamException {
        MemDataSource difference = dataSource(differenceFile(610.0, FIRST, sshModelId(receiver)));
        receiver.getLoad(LOAD).setP0(605.0);
        String before = CgmesTestModels.xiidm(receiver);

        PowsyblException e = assertThrows(PowsyblException.class, () -> receiver.update(difference));

        assertTrue(e.getMessage().startsWith("Conflict in the difference model: the reverse values of EnergyConsumer _" + LOAD), e.getMessage());
        assertEquals(before, CgmesTestModels.xiidm(receiver));
    }

    @Test
    void conflictAppliesTheForwardWithIgnore() throws XMLStreamException {
        MemDataSource difference = dataSource(differenceFile(610.0, FIRST, sshModelId(receiver)));
        receiver.getLoad(LOAD).setP0(605.0);

        receiver.update(difference, behavior("IGNORE"));

        assertEquals(610.0, receiver.getLoad(LOAD).getP0());
        assertEquals(FIRST, sshModelId(receiver));
    }

    @Test
    void conflictFailsWithFail() throws XMLStreamException {
        MemDataSource difference = dataSource(differenceFile(610.0, FIRST, sshModelId(receiver)));
        receiver.getLoad(LOAD).setP0(605.0);
        Properties fail = behavior("FAIL");

        assertThrows(PowsyblException.class, () -> receiver.update(difference, fail));

        assertEquals(605.0, receiver.getLoad(LOAD).getP0());
    }

    @Test
    void addedObjectIsRefused() throws XMLStreamException {
        String file = new String(differenceFile(610.0, FIRST, sshModelId(receiver)), StandardCharsets.UTF_8);
        String withAddedObject = file.replace("</dm:forwardDifferences>",
            "<cim:EnergyConsumer rdf:about=\"#_NEW\"><cim:EnergyConsumer.p>10</cim:EnergyConsumer.p></cim:EnergyConsumer></dm:forwardDifferences>");
        assertNotEquals(file, withAddedObject);
        MemDataSource difference = dataSource(withAddedObject.getBytes(StandardCharsets.UTF_8));
        String before = CgmesTestModels.xiidm(receiver);

        PowsyblException e = assertThrows(PowsyblException.class, () -> receiver.update(difference));

        assertTrue(e.getMessage().startsWith("The difference model can not be imported: the difference adds the object _NEW of class EnergyConsumer. "),
            e.getMessage());
        assertEquals(before, CgmesTestModels.xiidm(receiver));
    }

    @Test
    void differenceModelWithOtherCgmesFilesIsRefused() throws XMLStreamException {
        MemDataSource dataSource = CgmesTestModels.cgmesFiles(receiver);
        dataSource.putData(DIFFERENCE_FILE, differenceFile(610.0, FIRST, sshModelId(receiver)));
        String before = CgmesTestModels.xiidm(receiver);

        PowsyblException e = assertThrows(PowsyblException.class, () -> receiver.update(dataSource));

        assertTrue(e.getMessage().startsWith("An update with a difference model needs a data source with only difference model files. "
            + "The data source contains the CGMES files ["), e.getMessage());
        assertTrue(e.getMessage().endsWith("], with the difference models [" + DIFFERENCE_FILE + "]"), e.getMessage());
        assertTrue(e.getMessage().contains("_EQ.xml"), e.getMessage());
        assertEquals(before, CgmesTestModels.xiidm(receiver));
    }

    @Test
    void refusalsOfTheDataSourceAndOfTheReaderFailAlsoWithIgnore() throws XMLStreamException {
        byte[] file = differenceFile(610.0, FIRST, sshModelId(receiver));
        MemDataSource withOtherFiles = CgmesTestModels.cgmesFiles(receiver);
        withOtherFiles.putData(DIFFERENCE_FILE, file);
        String secondContainer = "<dm:forwardDifferences rdf:parseType=\"Statements\"/></dm:DifferenceModel>";
        MemDataSource notValid = dataSource(new String(file, StandardCharsets.UTF_8)
            .replace("</dm:DifferenceModel>", secondContainer).getBytes(StandardCharsets.UTF_8));
        Properties ignore = behavior("IGNORE");

        PowsyblException dataSourceRefusal = assertThrows(PowsyblException.class, () -> receiver.update(withOtherFiles, ignore));
        PowsyblException readerRefusal = assertThrows(PowsyblException.class, () -> receiver.update(notValid, ignore));

        assertTrue(dataSourceRefusal.getMessage().startsWith("An update with a difference model needs a data source with only difference model files"),
            dataSourceRefusal.getMessage());
        assertEquals("The dm:DifferenceModel contains more than one dm:forwardDifferences", readerRefusal.getMessage());
        assertEquals(600.0, receiver.getLoad(LOAD).getP0());
    }

    @Test
    void twoDifferenceModelsAreRefused() throws XMLStreamException {
        MemDataSource dataSource = dataSource(differenceFile(610.0, FIRST, sshModelId(receiver)));
        dataSource.putData("second_SSH.xml", differenceFile(620.0, SECOND, FIRST));

        PowsyblException e = assertThrows(PowsyblException.class, () -> receiver.update(dataSource));

        assertEquals("An update takes at most one EQ and one SSH difference model, but the difference models "
            + FIRST + " and " + SECOND + " are both SSH difference models", e.getMessage());
        assertEquals(600.0, receiver.getLoad(LOAD).getP0());
    }

    @Test
    void differenceModelInAZipFileIsRefused() throws XMLStreamException, IOException {
        ByteArrayOutputStream zip = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(zip)) {
            zos.putNextEntry(new ZipEntry(DIFFERENCE_FILE));
            zos.write(differenceFile(610.0, FIRST, sshModelId(receiver)));
            zos.closeEntry();
        }
        MemDataSource dataSource = new MemDataSource();
        dataSource.putData("difference.zip", zip.toByteArray());

        PowsyblException e = assertThrows(PowsyblException.class, () -> receiver.update(dataSource));

        assertEquals("The difference model file difference.zip is a zip file in the data source. "
            + "The update reads a difference model only from an XML file", e.getMessage());
        assertEquals(600.0, receiver.getLoad(LOAD).getP0());
    }

    @Test
    void sshFileWithoutDifferenceModelGivesTheSshUpdate() {
        sender.getLoad(LOAD).setP0(610.0);
        MemDataSource sshFile = new MemDataSource();
        Properties onlySsh = new Properties();
        onlySsh.put(CgmesExport.PROFILES, "SSH");
        sender.write("CGMES", onlySsh, sshFile);

        receiver.update(sshFile);

        assertEquals(610.0, receiver.getLoad(LOAD).getP0());
    }

    // EQ difference, and EQ and SSH differences in one data source

    private MemDataSource eqAndSshDataSource(Consumer<CgmesMetadataModel> sshHeaderChange) throws XMLStreamException {
        MemDataSource dataSource = dataSource(differenceFile(LOAD, 610.0, FIRST, sshModelId(receiver), sshHeaderChange));
        dataSource.putData(EQ_DIFFERENCE_FILE, eqDifferenceFile(LINE, 4.0));
        return dataSource;
    }

    /**
     * The EQ model of the network takes the id and the version of the EQ difference. The other models depend on it.
     */
    @Test
    void eqDifferenceApplies() throws XMLStreamException {
        MemDataSource dataSource = new MemDataSource();
        dataSource.putData(EQ_DIFFERENCE_FILE, eqDifferenceFile(LINE, 4.0));
        String sshModelId = sshModelId(receiver);

        receiver.update(dataSource);

        assertEquals(4.0, receiver.getLine(LINE).getR());
        assertEquals(EQ_DIFFERENCE, eqModel(receiver).getId());
        assertEquals(5, eqModel(receiver).getVersion());
        assertEquals(sshModelId, sshModelId(receiver));
        assertTrue(sshModel(receiver).getDependentOn().contains(EQ_DIFFERENCE), sshModel(receiver).getDependentOn().toString());
    }

    /**
     * The EQ apply comes first: the SSH model of the network depends on the EQ difference.
     */
    @Test
    void eqAndSshDifferencesApplyInOneUpdate() throws XMLStreamException {
        String eqModelId = eqModel(receiver).getId();
        MemDataSource dataSource = eqAndSshDataSource(header -> assertTrue(header.getDependentOn().contains(eqModelId)));

        receiver.update(dataSource);

        assertEquals(4.0, receiver.getLine(LINE).getR());
        assertEquals(610.0, receiver.getLoad(LOAD).getP0());
        assertEquals(EQ_DIFFERENCE, eqModel(receiver).getId());
        assertEquals(FIRST, sshModelId(receiver));
        assertTrue(sshModel(receiver).getDependentOn().contains(EQ_DIFFERENCE), sshModel(receiver).getDependentOn().toString());
        assertFalse(sshModel(receiver).getDependentOn().contains(eqModelId), sshModel(receiver).getDependentOn().toString());
    }

    @Test
    void sshDifferenceCanDependOnTheEqDifference() throws XMLStreamException {
        MemDataSource dataSource = eqAndSshDataSource(header -> {
            header.getDependentOn().clear();
            header.addDependentOn(EQ_DIFFERENCE);
        });

        receiver.update(dataSource);

        assertEquals(4.0, receiver.getLine(LINE).getR());
        assertEquals(610.0, receiver.getLoad(LOAD).getP0());
    }

    @Test
    void sshDifferenceWithAnotherEqDependencyIsRefused() throws XMLStreamException {
        String eqModelId = eqModel(receiver).getId();
        MemDataSource dataSource = eqAndSshDataSource(header -> {
            header.getDependentOn().clear();
            header.addDependentOn("urn:uuid:other");
        });
        String before = CgmesTestModels.xiidm(receiver);

        PowsyblException e = assertThrows(PowsyblException.class, () -> receiver.update(dataSource));

        assertEquals("The SSH difference model " + FIRST + " depends on [urn:uuid:other], but it must depend on the EQ difference model "
            + EQ_DIFFERENCE + " or on the EQ model " + eqModelId + " of the network", e.getMessage());
        assertEquals(before, CgmesTestModels.xiidm(receiver));
    }

    /**
     * The update plans both differences before it applies one.
     */
    @Test
    void conflictInTheSshDifferenceLeavesTheEqUnchanged() throws XMLStreamException {
        MemDataSource dataSource = eqAndSshDataSource(header -> { });
        receiver.getLoad(LOAD).setP0(605.0);
        String before = CgmesTestModels.xiidm(receiver);

        PowsyblException e = assertThrows(PowsyblException.class, () -> receiver.update(dataSource));

        assertTrue(e.getMessage().startsWith("Conflict in the difference model: the reverse values of EnergyConsumer _" + LOAD), e.getMessage());
        assertEquals(before, CgmesTestModels.xiidm(receiver));
    }

    /**
     * One rollback: a failure of the SSH update after the EQ apply sets back the EQ values and the EQ model.
     */
    @Test
    void failureOfTheSshUpdateUndoesTheEqApply() throws XMLStreamException {
        MemDataSource dataSource = eqAndSshDataSource(header -> { });
        String before = CgmesTestModels.xiidm(receiver);
        String eqModelId = eqModel(receiver).getId();
        Properties parameters = new Properties();
        ReportNode failingReportNode = CgmesTestModels.failingReportNode(new PowsyblException("Failure in the update"));
        double r = receiver.getLine(LINE).getR();
        NetworkEventRecorder recorder = new NetworkEventRecorder();
        receiver.addListener(recorder);

        PowsyblException e = assertThrows(PowsyblException.class, () -> receiver.update(dataSource, parameters, failingReportNode));

        assertTrue(e.getMessage().startsWith("The difference model " + FIRST + " can not be imported: the SSH update fails: Failure in the update"),
            e.getMessage());
        assertEquals(before, CgmesTestModels.xiidm(receiver));
        assertEquals(eqModelId, eqModel(receiver).getId());
        // The EQ apply ran, and the undo set back its value
        assertEquals(List.of(new UpdateNetworkEvent(LINE, "r", null, r, 4.0), new UpdateNetworkEvent(LINE, "r", null, 4.0, r)),
            recorder.getEvents().stream().filter(event -> event instanceof UpdateNetworkEvent u && u.id().equals(LINE) && u.attribute().equals("r")).toList());
    }

    @Test
    void eqAndSshDifferencesApplyToANetworkReadWithRdfIds() throws XMLStreamException {
        Properties rdfIds = new Properties();
        rdfIds.put(CgmesImport.SOURCE_FOR_IIDM_ID, CgmesImport.SOURCE_FOR_IIDM_ID_RDFID);
        MemDataSource model = CgmesTestModels.cgmesFiles(EurostagTutorialExample1Factory.create());
        sender = Network.read(model, rdfIds);
        receiver = Network.read(model, rdfIds);
        String loadId = receiver.getLoads().iterator().next().getId();
        String lineId = receiver.getLines().iterator().next().getId();
        MemDataSource dataSource = dataSource(differenceFile(loadId, 610.0, FIRST, sshModelId(receiver)));
        dataSource.putData(EQ_DIFFERENCE_FILE, eqDifferenceFile(lineId, 4.0));

        receiver.update(dataSource, rdfIds);

        assertEquals(4.0, receiver.getLine(lineId).getR());
        assertEquals(610.0, receiver.getLoad(loadId).getP0());
        assertEquals(EQ_DIFFERENCE, eqModel(receiver).getId());
        assertEquals(FIRST, sshModelId(receiver));
    }

    @Test
    void conflictBehaviorIsAnImportParameterWithFailByDefault() {
        Parameter parameter = new CgmesImport().getParameters().stream()
            .filter(p -> p.getName().equals(CgmesImport.DIFFERENCE_CONFLICT_BEHAVIOR))
            .findFirst()
            .orElseThrow();

        assertEquals("FAIL", parameter.getDefaultValue());
        assertEquals(List.of("FAIL", "IGNORE"), parameter.getPossibleValues());
    }
}
