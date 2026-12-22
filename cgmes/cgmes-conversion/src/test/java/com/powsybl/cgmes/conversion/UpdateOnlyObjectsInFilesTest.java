/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.conversion;

import com.powsybl.cgmes.conversion.export.CgmesExportContext;
import com.powsybl.cgmes.conversion.export.SteadyStateHypothesisExport;
import com.powsybl.cgmes.conversion.export.SteadyStateHypothesisWriter;
import com.powsybl.cgmes.model.CgmesSubset;
import com.powsybl.cgmes.model.statement.CgmesObject;
import com.powsybl.cgmes.model.statement.CgmesProperty;
import com.powsybl.commons.datasource.MemDataSource;
import com.powsybl.commons.report.ReportNode;
import com.powsybl.commons.xml.XmlUtil;
import com.powsybl.iidm.network.Bus;
import com.powsybl.iidm.network.Generator;
import com.powsybl.iidm.network.Identifiable;
import com.powsybl.iidm.network.Load;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.ShuntCompensator;
import com.powsybl.iidm.network.TwoWindingsTransformer;
import com.powsybl.iidm.network.regulation.RegulationMode;
import com.powsybl.iidm.network.test.FourSubstationsNodeBreakerFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.xml.stream.XMLStreamWriter;
import java.io.OutputStream;
import java.util.*;

import static com.powsybl.cgmes.conversion.export.CgmesTestModels.cgmesRoundTrip;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The SSH update with {@link CgmesImport#UPDATE_ONLY_OBJECTS_IN_FILES}: a partial SSH file changes only the SSH objects of the file.
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
class UpdateOnlyObjectsInFilesTest {

    private Network network;

    @BeforeEach
    void setUp() {
        network = cgmesRoundTrip(FourSubstationsNodeBreakerFactory.create());
    }

    @Test
    void loadOfTheFileIsTheOnlyChange() throws Exception {
        Load load = network.getLoad("LD1");
        CgmesObject loadObject = withValue(object(load, "EnergyConsumer"), "EnergyConsumer.p", "123");

        assertEquals(Set.of(loadObject.subject()), changedSubjects(List.of(loadObject)));
        assertEquals(123, load.getP0());
    }

    @Test
    void tapChangerIsFoundByTheAliasOfItsTransformer() throws Exception {
        TwoWindingsTransformer transformer = network.getTwoWindingsTransformer("TWT");
        int step = transformer.getRatioTapChanger().getTapPosition();
        CgmesObject tapChanger = withValue(object(transformer, "RatioTapChanger"), "TapChanger.step", String.valueOf(step + 1));

        assertEquals(Set.of(tapChanger.subject()), changedSubjects(List.of(tapChanger)));
        assertEquals(step + 1, transformer.getRatioTapChanger().getTapPosition());
    }

    @Test
    void regulatingControlIsFoundByThePropertyOfItsGenerator() throws Exception {
        Generator generator = network.getGenerator("GH1");
        double targetV = generator.getTargetV();
        CgmesObject control = withValue(object(generator, "RegulatingControl"), "RegulatingControl.targetValue",
            String.valueOf(targetV + 1));

        assertEquals(Set.of(control.subject()), changedSubjects(List.of(control)));
        assertEquals(targetV + 1, generator.getTargetV(), 1e-6);
    }

    @Test
    void regulatingControlIsFoundByThePropertyOfItsShunt() throws Exception {
        Network base = FourSubstationsNodeBreakerFactory.create();
        ShuntCompensator shunt = base.getShuntCompensator("SHUNT");
        shunt.newVoltageRegulation()
            .withMode(RegulationMode.VOLTAGE)
            .withTerminal(shunt.getTerminal())
            .withTargetValue(400.0)
            .withTargetDeadband(0.0)
            .withRegulating(true)
            .build();
        network = cgmesRoundTrip(base);

        assertOnlyChange(network.getShuntCompensator("SHUNT"), "RegulatingControl", "RegulatingControl.targetValue", 401.0);
    }

    @Test
    void regulatingControlIsFoundByThePropertyOfItsStaticVarCompensator() throws Exception {
        assertOnlyChange(network.getStaticVarCompensator("SVC"), "RegulatingControl", "RegulatingControl.targetValue", 401.0);
    }

    @Test
    void regulatingControlIsFoundByTheControlIdOfATapChanger() throws Exception {
        assertOnlyChange(network.getTwoWindingsTransformer("TWT"), "TapChangerControl", "RegulatingControl.targetValue", 226.0);
    }

    /**
     * The state variables after an update with a file without SV data: the element of the file has no flows,
     * the other elements keep their state variables, and all the buses have no voltage and no angle.
     */
    @Test
    void stateVariablesAfterTheUpdate() throws Exception {
        Load load = network.getLoad("LD1");
        load.getTerminal().setP(80.0).setQ(10.0);
        Bus bus = network.getGenerator("GH2").getTerminal().getBusView().getBus();
        bus.setV(400.0).setAngle(1.0);
        Generator generator = network.getGenerator("GH2");
        generator.getTerminal().setP(-123.0).setQ(-45.0);
        TwoWindingsTransformer transformer = network.getTwoWindingsTransformer("TWT");
        transformer.getRatioTapChanger().setSolvedTapPosition(transformer.getRatioTapChanger().getTapPosition());
        ShuntCompensator shunt = network.getShuntCompensator("SHUNT");
        shunt.setSolvedSectionCount(shunt.getSectionCount());
        CgmesObject loadObject = withValue(object(load, "EnergyConsumer"), "EnergyConsumer.p", "123");

        changedSubjects(List.of(loadObject));

        assertTrue(Double.isNaN(load.getTerminal().getP()));
        assertTrue(Double.isNaN(load.getTerminal().getQ()));
        assertTrue(Double.isNaN(bus.getV()));
        assertTrue(Double.isNaN(bus.getAngle()));
        assertEquals(-123.0, generator.getTerminal().getP());
        assertEquals(-45.0, generator.getTerminal().getQ());
        assertEquals(transformer.getRatioTapChanger().getTapPosition(), transformer.getRatioTapChanger().getSolvedTapPosition());
        assertEquals(shunt.getSectionCount(), shunt.getSolvedSectionCount());
    }

    /**
     * The update of a partial SSH file with only the given object of the identifiable, with a new value, changes only this object.
     */
    private void assertOnlyChange(Identifiable<?> identifiable, String type, String predicate, double value) throws Exception {
        CgmesObject changed = withValue(object(identifiable, type), predicate, String.valueOf(value));

        assertEquals(Set.of(changed.subject()), changedSubjects(List.of(changed)));
        CgmesObject updated = sshObjects(network).get(changed.subject());
        assertEquals(value, updated.properties().stream()
            .filter(p -> p.predicate().equals(predicate))
            .mapToDouble(p -> Double.parseDouble(p.object()))
            .findFirst().orElseThrow(), 1e-6);
    }

    /**
     * The subjects of the SSH objects of the network that change with the update of a partial SSH file of the given objects,
     * with the previous values.
     */
    private Set<String> changedSubjects(List<CgmesObject> objects) throws Exception {
        Map<String, CgmesObject> before = sshObjects(network);
        Properties parameters = new Properties();
        parameters.put(CgmesImport.UPDATE_ONLY_OBJECTS_IN_FILES, "true");
        parameters.put(CgmesImport.USE_PREVIOUS_VALUES_DURING_UPDATE, "true");
        new CgmesImport().update(network, partialSsh(objects), parameters, ReportNode.NO_OP);
        Map<String, CgmesObject> after = sshObjects(network);
        assertEquals(before.keySet(), after.keySet());
        Set<String> changed = new TreeSet<>();
        before.forEach((subject, object) -> {
            if (!object.equals(after.get(subject))) {
                changed.add(subject);
            }
        });
        return changed;
    }

    private static Map<String, CgmesObject> sshObjects(Network network) {
        Map<String, CgmesObject> objects = new HashMap<>();
        SteadyStateHypothesisExport.export(network, o -> objects.put(o.subject(), o), new CgmesExportContext(network));
        return objects;
    }

    private CgmesObject object(Identifiable<?> identifiable, String type) {
        List<CgmesObject> objects = new ArrayList<>();
        CgmesExportContext context = new CgmesExportContext(network).setSshExportedIdentifiables(List.of(identifiable));
        SteadyStateHypothesisExport.export(network, objects::add, context);
        return objects.stream().filter(o -> o.type().equals(type)).findFirst().orElseThrow();
    }

    private static CgmesObject withValue(CgmesObject cgmesObject, String predicate, String object) {
        List<CgmesProperty> properties = cgmesObject.properties().stream()
            .map(p -> p.predicate().equals(predicate) ? new CgmesProperty(predicate, object, p.resource()) : p)
            .toList();
        return new CgmesObject(cgmesObject.subject(), cgmesObject.type(), properties);
    }

    private MemDataSource partialSsh(List<CgmesObject> objects) throws Exception {
        MemDataSource partialSsh = new MemDataSource();
        CgmesExportContext context = new CgmesExportContext(network);
        try (OutputStream os = partialSsh.newOutputStream("partial_SSH.xml", false)) {
            XMLStreamWriter writer = XmlUtil.initializeWriter(false, null, os);
            SteadyStateHypothesisWriter sshWriter = new SteadyStateHypothesisWriter(writer, context);
            sshWriter.writeRdfRoot();
            sshWriter.writeModelDescription(network, CgmesSubset.STEADY_STATE_HYPOTHESIS,
                CgmesExport.initializeModelForExport(network, CgmesSubset.STEADY_STATE_HYPOTHESIS, context, true, false));
            for (CgmesObject object : objects) {
                sshWriter.write(object);
            }
            sshWriter.writeEndDocument();
            writer.close();
        }
        return partialSsh;
    }
}
