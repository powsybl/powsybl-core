/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.conversion.export;

import com.powsybl.cgmes.extensions.CgmesTopologyKind;
import com.powsybl.cgmes.model.statement.CgmesObject;
import com.powsybl.cgmes.model.statement.CgmesProperty;
import com.powsybl.commons.xml.XmlUtil;
import com.powsybl.iidm.network.*;
import com.powsybl.iidm.network.test.BoundaryLineNetworkFactory;
import com.powsybl.iidm.network.test.EurostagTutorialExample1Factory;
import com.powsybl.iidm.network.test.ThreeWindingsTransformerNetworkFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.stream.XMLStreamException;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.*;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static com.powsybl.cgmes.model.CgmesNamespace.RDF_NAMESPACE;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The EQ objects that an EQ difference can change have the values of the EQ export.
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
class EquipmentObjectsExportTest {

    // The EQ classes of the objects, and the predicates that an object of each class has, when the EQ export writes them
    private static final Map<String, Set<String>> PREDICATES = Map.of(
        "ACLineSegment", Set.of("ACLineSegment.r", "ACLineSegment.x", "ACLineSegment.gch", "ACLineSegment.bch"),
        "PowerTransformerEnd", Set.of("PowerTransformerEnd.r", "PowerTransformerEnd.x", "PowerTransformerEnd.g", "PowerTransformerEnd.b"),
        "VoltageLevel", Set.of("VoltageLevel.lowVoltageLimit", "VoltageLevel.highVoltageLimit"));
    // The EQ classes of the objects that have all their properties of the CIM and eu namespaces, except the mRID, that repeats the subject
    private static final Set<String> ALL_PREDICATES = Set.of("CurrentLimit", "ActivePowerLimit", "ApparentPowerLimit", "OperationalLimitType");

    static Stream<Arguments> exports() {
        Map<String, Supplier<Network>> networks = new LinkedHashMap<>();
        networks.put("lines and two windings transformers", EquipmentObjectsExportTest::linesAndTransformers);
        networks.put("tie lines", EurostagTutorialExample1Factory::createWithFixedLimitsOnBoundaryLines);
        networks.put("boundary line", BoundaryLineNetworkFactory::create);
        networks.put("three windings transformer", ThreeWindingsTransformerNetworkFactory::createWithCurrentLimits);
        networks.put("three windings transformer, unsorted ends", ThreeWindingsTransformerNetworkFactory::createWithUnsortedEndsAndCurrentLimits);
        networks.put("multiple selected limits groups", EurostagTutorialExample1Factory::createWithMultipleSelectedFixedCurrentLimits);
        List<Arguments> arguments = new ArrayList<>();
        for (int cimVersion : List.of(16, 100)) {
            for (CgmesTopologyKind topologyKind : List.of(CgmesTopologyKind.BUS_BRANCH, CgmesTopologyKind.NODE_BREAKER)) {
                // All the limits groups and the end numbers of IIDM, then the selected limits groups and the highest voltage at end 1
                for (boolean variant : List.of(false, true)) {
                    networks.forEach((description, network) -> arguments.add(Arguments.of(description, network, cimVersion, topologyKind, variant)));
                }
            }
        }
        return arguments.stream();
    }

    @ParameterizedTest(name = "{0}, cim {2}, {3}, selected groups and highest voltage at end 1: {4}")
    @MethodSource("exports")
    void objectsHaveTheValuesOfTheEqExport(String description, Supplier<Network> networkSupplier, int cimVersion, CgmesTopologyKind topologyKind,
                                           boolean variant) throws Exception {
        Network network = networkSupplier.get();
        CgmesExportContext context = new CgmesExportContext(network)
            .setCimVersion(cimVersion)
            .setTopologyKind(topologyKind)
            .setExportEquipment(true)
            .setExportAllLimitsGroup(!variant)
            .setExportTransformersWithHighestVoltageAtEnd1(variant);
        Map<String, EqObject> eqObjects = parseEq(writeEq(network, context), context);

        List<CgmesObject> objects = exportObjects(network, supportedIdentifiables(network), context);

        // The EQ export also writes a fictitious VoltageLevel for each boundary line, that is not a voltage level of the network
        Set<String> fictitiousVoltageLevels = new HashSet<>(eqObjects.keySet());
        network.getVoltageLevels().forEach(vl -> fictitiousVoltageLevels.remove(CgmesExportUtil.toRdfAbout(context.getNamingStrategy().getCgmesId(vl), context)));
        Map<String, EqObject> expected = new LinkedHashMap<>();
        eqObjects.forEach((subject, eqObject) -> {
            boolean fictitiousVoltageLevel = "VoltageLevel".equals(eqObject.type()) && fictitiousVoltageLevels.contains(subject);
            if (!fictitiousVoltageLevel && (PREDICATES.containsKey(eqObject.type()) || ALL_PREDICATES.contains(eqObject.type()))) {
                expected.put(subject, eqObject.withPredicates(PREDICATES.get(eqObject.type())));
            }
        });
        Map<String, EqObject> actual = new LinkedHashMap<>();
        for (CgmesObject object : objects) {
            assertNull(actual.put(CgmesExportUtil.toRdfAbout(object.subject(), context), EqObject.of(object)), "Object sent twice: " + object.subject());
        }
        assertFalse(actual.isEmpty());
        assertEquals(expected, actual);
    }

    @Test
    void identifiablesWithNoSupportedChangeGiveNoObject() throws XMLStreamException {
        Network network = EurostagTutorialExample1Factory.createWithFixedLimits();
        CgmesExportContext context = new CgmesExportContext(network);
        List<Identifiable<?>> identifiables = List.of(network.getGenerator("GEN"), network.getLoad("LOAD"), network.getSubstation("P1"));
        assertTrue(exportObjects(network, identifiables, context).isEmpty());
    }

    @Test
    void calculationsFromValues() {
        CgmesRecords.ACLineSegmentEq line = EquipmentExport.acLineSegment("L", "line", 1.0, 2.0, 0.25, 0.5, 1.5, 3.0, "BV");
        assertEquals(1.0, line.r());
        assertEquals(2.0, line.x());
        assertEquals(0.75, line.g());
        assertEquals(4.5, line.b());

        EquipmentExport.PowerTransformerEndsParameters atEnd1 = new EquipmentExport.PowerTransformerEndsParameters(1, 400.0, 200.0, 1.0, 2.0, 8.0, 16.0);
        assertEquals(4.0, atEnd1.getEnd1R());
        assertEquals(8.0, atEnd1.getEnd1X());
        assertEquals(2.0, atEnd1.getEnd1G());
        assertEquals(4.0, atEnd1.getEnd1B());
        assertEquals(0.0, atEnd1.getEnd2R());
        assertEquals(0.0, atEnd1.getEnd2B());
        EquipmentExport.PowerTransformerEndsParameters atEnd2 = new EquipmentExport.PowerTransformerEndsParameters(2, 400.0, 200.0, 1.0, 2.0, 8.0, 16.0);
        assertEquals(0.0, atEnd2.getEnd1R());
        assertEquals(1.0, atEnd2.getEnd2R());
        assertEquals(2.0, atEnd2.getEnd2X());
        assertEquals(8.0, atEnd2.getEnd2G());
        assertEquals(16.0, atEnd2.getEnd2B());

        CgmesRecords.PowerTransformerEndEq leg = EquipmentExport.powerTransformerEnd("E", "end", 2, 400.0, 1.0, 2.0, 8.0, 16.0, 100.0, 200.0, "T", "BV", "TE");
        assertEquals(0.25, leg.r());
        assertEquals(0.5, leg.x());
        assertEquals(32.0, leg.g());
        assertEquals(64.0, leg.b());
    }

    @Test
    void limitsFromValues() {
        Network network = EurostagTutorialExample1Factory.createWithFixedLimits();
        CgmesExportContext context = new CgmesExportContext(network);
        LoadingLimits limits = network.getLine("NHV1_NHV2_1").getActivePowerLimits2().orElseThrow();

        List<EquipmentExport.OperationalLimitWithType> operationalLimits = EquipmentExport.operationalLimits("ActivePowerLimit", 999.0,
            limits.getTemporaryLimits(), "SET", network, context);

        assertEquals(1 + limits.getTemporaryLimits().size(), operationalLimits.size());
        assertEquals("PATL", operationalLimits.get(0).limit().name());
        assertEquals(999.0, operationalLimits.get(0).limit().value());
        assertTrue(operationalLimits.get(0).type().isInfiniteDuration());
        List<LoadingLimits.TemporaryLimit> temporaryLimits = new ArrayList<>(limits.getTemporaryLimits());
        for (int i = 0; i < temporaryLimits.size(); i++) {
            EquipmentExport.OperationalLimitWithType operationalLimit = operationalLimits.get(i + 1);
            assertEquals(temporaryLimits.get(i).getValue(), operationalLimit.limit().value());
            assertEquals(temporaryLimits.get(i).getAcceptableDuration(), operationalLimit.type().acceptableDuration());
            assertEquals("SET", operationalLimit.limit().operationalLimitSet());
            assertEquals(operationalLimit.type().rdfId(), operationalLimit.limit().operationalLimitType());
        }
    }

    // Lines with and without a conductance, a two windings transformer with active, apparent and current limits,
    // and voltage levels with and without voltage limits
    private static Network linesAndTransformers() {
        Network network = EurostagTutorialExample1Factory.createWithFixedLimits();
        network.getLine("NHV1_NHV2_2").setG1(1e-5).setG2(2e-5);
        network.getVoltageLevel("VLHV1").setLowVoltageLimit(380.0).setHighVoltageLimit(420.0);
        network.getVoltageLevel("VLHV2").setHighVoltageLimit(410.0);
        TwoWindingsTransformer twt = network.getTwoWindingsTransformer("NHV2_NLOAD");
        twt.getOrCreateSelectedOperationalLimitsGroup1().newActivePowerLimits()
            .setPermanentLimit(500.0)
            .beginTemporaryLimit().setName("AP20").setAcceptableDuration(20 * 60).setValue(600.0).endTemporaryLimit()
            .add();
        twt.getOrCreateSelectedOperationalLimitsGroup2().newApparentPowerLimits()
            .setPermanentLimit(700.0)
            .add();
        twt.getOrCreateSelectedOperationalLimitsGroup2().newCurrentLimits()
            .setPermanentLimit(1000.0)
            .beginTemporaryLimit().setName("").setAcceptableDuration(60).setValue(1200.0).endTemporaryLimit()
            .add();
        return network;
    }

    // Each transformer end, limit value and limit type of the export is in the index, and the identifiables of the index give it
    @ParameterizedTest(name = "{0}, cim {2}, {3}, selected groups and highest voltage at end 1: {4}")
    @MethodSource("exports")
    void identifiablesByEqObjectIdGiveTheObjects(String description, Supplier<Network> networkSupplier, int cimVersion, CgmesTopologyKind topologyKind,
                                                boolean variant) throws Exception {
        Network network = networkSupplier.get();
        CgmesExportContext context = new CgmesExportContext(network)
            .setCimVersion(cimVersion)
            .setTopologyKind(topologyKind)
            .setExportAllLimitsGroup(!variant)
            .setExportTransformersWithHighestVoltageAtEnd1(variant);
        Map<String, CgmesObject> indexedObjects = new LinkedHashMap<>();
        for (CgmesObject object : exportObjects(network, supportedIdentifiables(network), context)) {
            if (!Set.of("ACLineSegment", "VoltageLevel").contains(object.type())) {
                indexedObjects.put(object.subject(), object);
            }
        }

        Map<String, Set<Identifiable<?>>> index = EquipmentExport.identifiablesByEqObjectId(network, context);

        assertFalse(indexedObjects.isEmpty());
        assertEquals(indexedObjects.keySet(), index.keySet());
        for (CgmesObject object : indexedObjects.values()) {
            List<CgmesObject> objects = exportObjects(network, index.get(object.subject()), context);
            assertTrue(objects.contains(object), object.subject());
        }
    }

    private static List<Identifiable<?>> supportedIdentifiables(Network network) {
        List<Identifiable<?>> identifiables = new ArrayList<>();
        network.getLines().forEach(identifiables::add);
        network.getTieLines().forEach(identifiables::add);
        network.getBoundaryLines(BoundaryLineFilter.UNPAIRED).forEach(identifiables::add);
        network.getTwoWindingsTransformers().forEach(identifiables::add);
        network.getThreeWindingsTransformers().forEach(identifiables::add);
        network.getVoltageLevels().forEach(identifiables::add);
        return identifiables;
    }

    private static List<CgmesObject> exportObjects(Network network, Collection<? extends Identifiable<?>> identifiables, CgmesExportContext context) throws XMLStreamException {
        List<CgmesObject> objects = new ArrayList<>();
        EquipmentExport.exportObjects(network, identifiables, objects::add, context);
        return objects;
    }

    private static String writeEq(Network network, CgmesExportContext context) throws XMLStreamException {
        StringWriter stringWriter = new StringWriter();
        new EquipmentExport(network, new EquipmentWriter(XmlUtil.initializeWriter(true, "    ", stringWriter), context), context).write();
        return stringWriter.toString();
    }

    /**
     * The objects of an EQ file by their rdf:about reference, with their properties of the CIM and eu namespaces.
     */
    private static Map<String, EqObject> parseEq(String eq, CgmesExportContext context) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        Element root = factory.newDocumentBuilder().parse(new org.xml.sax.InputSource(new StringReader(eq))).getDocumentElement();
        String cimNamespace = context.getCim().getNamespace();
        Set<String> propertyNamespaces = Set.of(cimNamespace, context.getCim().getEuNamespace());
        Map<String, EqObject> objects = new LinkedHashMap<>();
        for (Element element : children(root)) {
            if (cimNamespace.equals(element.getNamespaceURI())) {
                Map<String, String> properties = new HashMap<>();
                for (Element property : children(element)) {
                    if (propertyNamespaces.contains(property.getNamespaceURI())) {
                        String resource = property.getAttributeNS(RDF_NAMESPACE, "resource");
                        properties.put(property.getLocalName(), resource.isEmpty() ? property.getTextContent() : "resource " + resource);
                    }
                }
                objects.put("#" + element.getAttributeNS(RDF_NAMESPACE, "ID"), new EqObject(element.getLocalName(), properties));
            }
        }
        return objects;
    }

    private static List<Element> children(Element element) {
        List<Element> children = new ArrayList<>();
        NodeList nodes = element.getChildNodes();
        for (int i = 0; i < nodes.getLength(); i++) {
            if (nodes.item(i).getNodeType() == Node.ELEMENT_NODE) {
                children.add((Element) nodes.item(i));
            }
        }
        return children;
    }

    private record EqObject(String type, Map<String, String> properties) {

        static EqObject of(CgmesObject object) {
            Map<String, String> properties = new HashMap<>();
            for (CgmesProperty property : object.properties()) {
                properties.put(property.predicate(), property.resource() ? "resource " + property.object() : property.object());
            }
            return new EqObject(object.type(), properties);
        }

        EqObject withPredicates(Set<String> predicates) {
            Map<String, String> selected = new HashMap<>(properties);
            if (predicates != null) {
                selected.keySet().retainAll(predicates);
            } else {
                selected.remove("IdentifiedObject.mRID");
            }
            return new EqObject(type, selected);
        }
    }
}
