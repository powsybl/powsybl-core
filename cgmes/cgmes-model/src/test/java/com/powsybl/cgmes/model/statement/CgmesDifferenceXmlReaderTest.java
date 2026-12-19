/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.model.statement;

import com.powsybl.cgmes.model.CgmesModelException;
import com.powsybl.cgmes.model.CgmesSubset;
import com.powsybl.commons.exceptions.UncheckedXmlStreamException;
import org.junit.jupiter.api.Test;

import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;
import java.io.ByteArrayInputStream;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;

import static com.powsybl.cgmes.model.CgmesNamespace.DM_NAMESPACE;
import static com.powsybl.cgmes.model.CgmesNamespace.ENTSOE_NAMESPACE;
import static com.powsybl.cgmes.model.CgmesNamespace.EU_NAMESPACE;
import static com.powsybl.cgmes.model.CgmesNamespace.MD_NAMESPACE;
import static com.powsybl.cgmes.model.CgmesNamespace.RDF_NAMESPACE;
import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
class CgmesDifferenceXmlReaderTest {

    private static final String CIM = "http://iec.ch/TC57/CIM100#";
    private static final String START = """
        <?xml version="1.0" encoding="UTF-8"?>
        <rdf:RDF xmlns:cim="http://iec.ch/TC57/CIM100#" xmlns:eu="http://iec.ch/TC57/CIM100-European#"
                 xmlns:dm="http://iec.ch/TC57/61970-552/DifferenceModel/1#" xmlns:md="http://iec.ch/TC57/61970-552/ModelDescription/1#"
                 xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
        """;
    private static final String HEADER = """
            <dm:DifferenceModel rdf:about="urn:uuid:diff">
                <md:Model.version>1</md:Model.version>
        """;
    private static final String END = """
            </dm:DifferenceModel>
        </rdf:RDF>
        """;

    private static CgmesDifferenceModel read(String xml) {
        return CgmesDifferenceXmlReader.read(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }

    private static CgmesModelException refused(String xml) {
        return assertThrows(CgmesModelException.class, () -> read(xml));
    }

    private static String withContainers(String reverse, String forward) {
        return START + HEADER
            + "<dm:reverseDifferences rdf:parseType=\"Statements\">" + reverse + "</dm:reverseDifferences>"
            + "<dm:forwardDifferences rdf:parseType=\"Statements\">" + forward + "</dm:forwardDifferences>"
            + END;
    }

    private static String withHeader(String properties) {
        return START + "<dm:DifferenceModel rdf:about=\"urn:uuid:diff\">" + properties + END;
    }

    private static CgmesObject synchronousMachine(String p) {
        return CgmesObject.builder("SynchronousMachine", "_gen1")
            .literal("RotatingMachine.p", p)
            .resource("SynchronousMachine.operatingMode", CIM + "SynchronousMachineOperatingMode.generator")
            .resource("RegulatingCondEq.RegulatingControl", "#_rc1")
            .build();
    }

    private static CgmesObject limitType(String subject) {
        return CgmesObject.builder("OperationalLimitType", subject)
            .literal("IdentifiedObject.name", "TATL")
            .resource(EU_NAMESPACE, "OperationalLimitType.kind", EU_NAMESPACE + "LimitKind.tatl")
            .build();
    }

    private static CgmesObject terminal(boolean connected) {
        return CgmesObject.builder("Terminal", "_t1")
            .literal("ACDCTerminal.connected", String.valueOf(connected))
            .build();
    }

    @Test
    void writtenContainersAreReadBack() throws XMLStreamException {
        CgmesDifference difference = new CgmesDifference(List.of(
            new CgmesObjectChange(synchronousMachine("-90"), synchronousMachine("-100.50")),
            new CgmesObjectChange(terminal(true), terminal(false)),
            CgmesObjectChange.addition(limitType("_tatl900")),
            CgmesObjectChange.removal(limitType("_tatl600"))));
        StringWriter out = new StringWriter();
        XMLStreamWriter writer = XMLOutputFactory.newInstance().createXMLStreamWriter(out);
        writer.setPrefix("rdf", RDF_NAMESPACE);
        writer.setPrefix("cim", CIM);
        writer.setPrefix("eu", EU_NAMESPACE);
        writer.setPrefix("md", MD_NAMESPACE);
        writer.setPrefix("dm", DM_NAMESPACE);
        writer.writeStartDocument();
        writer.writeStartElement(RDF_NAMESPACE, "RDF");
        writer.writeNamespace("rdf", RDF_NAMESPACE);
        writer.writeNamespace("cim", CIM);
        writer.writeNamespace("eu", EU_NAMESPACE);
        writer.writeNamespace("md", MD_NAMESPACE);
        writer.writeNamespace("dm", DM_NAMESPACE);
        writer.writeStartElement(DM_NAMESPACE, "DifferenceModel");
        writer.writeAttribute(RDF_NAMESPACE, "about", "urn:uuid:diff");
        writer.writeStartElement(MD_NAMESPACE, "Model.version");
        writer.writeCharacters("3");
        writer.writeEndElement();
        new CgmesDifferenceXmlWriter(writer, CIM, subject -> "#" + subject).write(difference);
        writer.writeEndElement();
        writer.writeEndElement();
        writer.writeEndDocument();
        writer.close();

        CgmesDifferenceModel model = read(out.toString());

        assertEquals(difference.reverseStatements(), model.reverse());
        assertEquals(difference.forwardStatements(), model.forward());
        assertEquals(3, model.header().getVersion());
    }

    @Test
    void typedAndUntypedObjectsAndFullHeader() {
        CgmesDifferenceModel model = read(START + """
                <dm:DifferenceModel rdf:about="urn:uuid:diff">
                    <md:Model.created>2026-01-02T00:00:00Z</md:Model.created>
                    <md:Model.scenarioTime>2026-01-01T00:00:00Z</md:Model.scenarioTime>
                    <md:Model.description>Test &amp; check</md:Model.description>
                    <md:Model.modelingAuthoritySet>http://example.org/CGMES</md:Model.modelingAuthoritySet>
                    <md:Model.profile>http://example.org/profile/one</md:Model.profile>
                    <md:Model.version>001</md:Model.version>
                    <md:Model.DependentOn rdf:resource="urn:uuid:eq" />
                    <md:Model.profile>http://example.org/profile/two</md:Model.profile>
                    <md:Model.Supersedes rdf:resource="urn:uuid:base" />
                    <dm:reverseDifferences rdf:parseType="Statements">
                        <rdf:Description rdf:about="#_point1">
                            <cim:TapChangerTablePoint.x>5.5</cim:TapChangerTablePoint.x>
                        </rdf:Description>
                        <cim:Analog rdf:ID="_removed">
                            <cim:IdentifiedObject.name>A</cim:IdentifiedObject.name>
                            <cim:Measurement.PowerSystemResource rdf:resource="#_line1"/>
                        </cim:Analog>
                    </dm:reverseDifferences>
                    <dm:forwardDifferences rdf:parseType="Statements">
                        <rdf:Description rdf:about="#_point1">
                            <cim:TapChangerTablePoint.x>5.6</cim:TapChangerTablePoint.x>
                        </rdf:Description>
                        <cim:DiagramObjectPoint rdf:ID="_added">
                            <cim:DiagramObjectPoint.xPosition>1.0E2</cim:DiagramObjectPoint.xPosition>
                        </cim:DiagramObjectPoint>
                    </dm:forwardDifferences>
                </dm:DifferenceModel>
            </rdf:RDF>
            """);

        assertEquals("urn:uuid:diff", model.header().getId());
        assertEquals(CgmesSubset.UNKNOWN, model.header().getSubset());
        assertEquals(1, model.header().getVersion());
        assertEquals("Test & check", model.header().getDescription());
        assertEquals("http://example.org/CGMES", model.header().getModelingAuthoritySet());
        assertEquals(Set.of("http://example.org/profile/one", "http://example.org/profile/two"), model.header().getProfiles());
        assertEquals(Set.of("urn:uuid:eq"), model.header().getDependentOn());
        assertEquals(Set.of("urn:uuid:base"), model.header().getSupersedes());
        assertEquals(ZonedDateTime.parse("2026-01-01T00:00:00Z"), model.scenarioTime());
        assertEquals(ZonedDateTime.parse("2026-01-02T00:00:00Z"), model.created());
        assertEquals(List.of(
                new CgmesStatement("_point1", "TapChangerTablePoint.x", "5.5", false),
                new CgmesStatement("_removed", CgmesStatement.TYPE, "Analog", true),
                new CgmesStatement("_removed", "IdentifiedObject.name", "A", false),
                new CgmesStatement("_removed", "Measurement.PowerSystemResource", "#_line1", true)),
            model.reverse());
        // The literals keep their lexical form
        assertEquals(List.of(
                new CgmesStatement("_point1", "TapChangerTablePoint.x", "5.6", false),
                new CgmesStatement("_added", CgmesStatement.TYPE, "DiagramObjectPoint", true),
                new CgmesStatement("_added", "DiagramObjectPoint.xPosition", "1.0E2", false)),
            model.forward());
    }

    @Test
    void propertyOutsideCimAndExtensionNamespacesIsRefused() {
        CgmesModelException e = refused(withContainers("", """
            <rdf:Description rdf:about="#_t1"><x:IdentifiedObject.shortName xmlns:x="http://example.org/x#">P</x:IdentifiedObject.shortName></rdf:Description>
            """));
        assertEquals("The object _t1 has the property x:IdentifiedObject.shortName. "
            + "The reader reads only the properties of the CIM, eu and entsoe namespaces", e.getMessage());
    }

    /** A property in the eu or entsoe namespace keeps its namespace. A CIM property has no namespace. */
    @Test
    void euAndEntsoePropertiesHaveTheirNamespace() {
        CgmesDifferenceModel model = read(withContainers("", """
            <rdf:Description rdf:about="#_t1">
                <eu:OperationalLimitType.kind rdf:resource="http://iec.ch/TC57/CIM100-European#LimitKind.tatl"/>
                <entsoe:OperationalLimitType.limitType xmlns:entsoe="http://entsoe.eu/CIM/SchemaExtension/3/1#"
                    rdf:resource="http://entsoe.eu/CIM/SchemaExtension/3/1#LimitTypeKind.tatl"/>
                <cim:IdentifiedObject.name>T</cim:IdentifiedObject.name>
            </rdf:Description>
            """));
        assertEquals(List.of(
                new CgmesStatement("_t1", "OperationalLimitType.kind", EU_NAMESPACE + "LimitKind.tatl", true, EU_NAMESPACE),
                new CgmesStatement("_t1", "OperationalLimitType.limitType", ENTSOE_NAMESPACE + "LimitTypeKind.tatl", true, ENTSOE_NAMESPACE),
                new CgmesStatement("_t1", "IdentifiedObject.name", "T", false)),
            model.forward());
    }

    @Test
    void classOutsideCimNamespaceIsRefused() {
        CgmesModelException e = refused(withContainers("", """
            <eu:BoundaryPoint rdf:about="#_bp1"><cim:IdentifiedObject.name>B</cim:IdentifiedObject.name></eu:BoundaryPoint>
            """));
        assertEquals("A container of a difference model contains the class eu:BoundaryPoint. "
            + "The reader reads only the classes of the CIM namespace", e.getMessage());
    }

    /** The CIM 16 namespace is also a CIM namespace. */
    @Test
    void cim16Namespace() {
        CgmesDifferenceModel model = read(withContainers("", """
            <cim16:Terminal xmlns:cim16="http://iec.ch/TC57/2013/CIM-schema-cim16#" rdf:about="#_t1">
                <cim16:ACDCTerminal.connected>true</cim16:ACDCTerminal.connected>
            </cim16:Terminal>
            """));
        assertEquals(List.of(
                new CgmesStatement("_t1", CgmesStatement.TYPE, "Terminal", true),
                new CgmesStatement("_t1", "ACDCTerminal.connected", "true", false)),
            model.forward());
    }

    /** A typed element with rdf:about also gives a class statement. */
    @Test
    void typedObjectWithAbout() {
        CgmesDifferenceModel model = read(withContainers("", """
            <cim:Terminal rdf:about="#_t1"><cim:ACDCTerminal.connected>true</cim:ACDCTerminal.connected></cim:Terminal>
            """));
        assertEquals(List.of(
                new CgmesStatement("_t1", CgmesStatement.TYPE, "Terminal", true),
                new CgmesStatement("_t1", "ACDCTerminal.connected", "true", false)),
            model.forward());
    }

    /** An rdf:about without "#" is the subject as it is written. */
    @Test
    void aboutWithoutHash() {
        CgmesDifferenceModel model = read(withContainers("", """
            <rdf:Description rdf:about="urn:uuid:t1"><cim:ACDCTerminal.connected>true</cim:ACDCTerminal.connected></rdf:Description>
            """));
        assertEquals(List.of(new CgmesStatement("urn:uuid:t1", "ACDCTerminal.connected", "true", false)), model.forward());
    }

    /** A comment is not part of a value, and a resource element can contain white space. */
    @Test
    void commentsAndWhiteSpace() {
        CgmesDifferenceModel model = read(withContainers("", """
            <rdf:Description rdf:about="#_t1">
                <cim:IdentifiedObject.name>1<!-- comment -->2</cim:IdentifiedObject.name>
                <cim:Terminal.ConnectivityNode rdf:resource="#_cn1"> </cim:Terminal.ConnectivityNode>
            </rdf:Description>
            """));
        assertEquals(List.of(
                new CgmesStatement("_t1", "IdentifiedObject.name", "12", false),
                new CgmesStatement("_t1", "Terminal.ConnectivityNode", "#_cn1", true)),
            model.forward());
    }

    /** The dates and the version of the header can have white space around their value. */
    @Test
    void headerValuesWithWhiteSpace() {
        CgmesDifferenceModel model = read(withHeader("""
            <md:Model.scenarioTime> 2026-01-01T00:00:00Z </md:Model.scenarioTime>
            <md:Model.created> 2026-01-02T00:00:00Z </md:Model.created>
            <md:Model.version> 2 </md:Model.version>
            """));
        assertEquals(ZonedDateTime.parse("2026-01-01T00:00:00Z"), model.scenarioTime());
        assertEquals(ZonedDateTime.parse("2026-01-02T00:00:00Z"), model.created());
        assertEquals(2, model.header().getVersion());
    }

    /** As the CGMES import, a date and time without a zone is in UTC. */
    @Test
    void headerDatesWithoutZoneAreInUtc() {
        CgmesDifferenceModel model = read(withHeader("""
            <md:Model.scenarioTime>2026-01-01T00:00:00</md:Model.scenarioTime>
            <md:Model.created>2026-01-02T10:30:00.5+01:00</md:Model.created>
            <md:Model.version>1</md:Model.version>
            """));
        assertEquals(ZonedDateTime.parse("2026-01-01T00:00:00Z"), model.scenarioTime());
        assertEquals(ZonedDateTime.parse("2026-01-02T10:30:00.5+01:00"), model.created());
    }

    @Test
    void malformedXmlIsRefused() {
        assertThrows(UncheckedXmlStreamException.class, () -> read(START + HEADER));
    }

    /** A header without dates, profiles or containers gives no dates and empty lists. */
    @Test
    void minimalModel() {
        CgmesDifferenceModel model = read(START + HEADER + END);
        assertNull(model.scenarioTime());
        assertNull(model.created());
        assertTrue(model.header().getProfiles().isEmpty());
        assertTrue(model.reverse().isEmpty());
        assertTrue(model.forward().isEmpty());
    }

    /** A caller can make a difference model without XML, and its lists cannot be changed. */
    @Test
    void modelFromStatements() {
        CgmesDifferenceModel model = read(START + HEADER + END);
        List<CgmesStatement> forward = List.of(new CgmesStatement("_t1", "ACDCTerminal.connected", "false", false));
        CgmesDifferenceModel fromStatements = new CgmesDifferenceModel(model.header(), null, null, List.of(), forward);
        assertEquals(forward, fromStatements.forward());
        assertThrows(UnsupportedOperationException.class, () -> fromStatements.forward().clear());
    }

    @Test
    void twoModelsAreRefused() {
        CgmesModelException e = refused(START + HEADER + "</dm:DifferenceModel>" + HEADER + END);
        assertEquals("A difference model file must contain only one dm:DifferenceModel. It contains more than one", e.getMessage());
    }

    @Test
    void fullModelIsRefused() {
        CgmesModelException e = refused(START + """
                <md:FullModel rdf:about="urn:uuid:full"><md:Model.version>1</md:Model.version></md:FullModel>
            </rdf:RDF>
            """);
        assertEquals("A difference model file must contain only one dm:DifferenceModel. It contains md:FullModel", e.getMessage());
    }

    @Test
    void fileWithoutModelIsRefused() {
        CgmesModelException e = refused(START + "</rdf:RDF>");
        assertEquals("A difference model file must contain one dm:DifferenceModel. It contains none", e.getMessage());
    }

    @Test
    void otherRootIsRefused() {
        CgmesModelException e = refused("<root/>");
        assertEquals("The root element of a difference model file must be rdf:RDF, not root", e.getMessage());
    }

    @Test
    void preconditionsAreRefused() {
        CgmesModelException e = refused(START + HEADER + "<dm:preconditions rdf:parseType=\"Statements\"/>" + END);
        assertEquals("The dm:DifferenceModel urn:uuid:diff contains dm:preconditions. The reader does not support it", e.getMessage());
    }

    @Test
    void otherParseTypeIsRefused() {
        CgmesModelException e = refused(START + HEADER + "<dm:forwardDifferences rdf:parseType=\"Literal\"/>" + END);
        assertEquals("The container dm:forwardDifferences must have rdf:parseType=\"Statements\", not Literal", e.getMessage());
        e = refused(START + HEADER + "<dm:reverseDifferences/>" + END);
        assertEquals("The container dm:reverseDifferences must have rdf:parseType=\"Statements\", not null", e.getMessage());
    }

    @Test
    void nestedObjectIsRefused() {
        String expected = "The property RegulatingCondEq.RegulatingControl of the object _gen1 contains a nested object. "
            + "A difference model must give each property as a literal or an rdf:resource";
        CgmesModelException e = refused(withContainers("", """
            <rdf:Description rdf:about="#_gen1">
                <cim:RegulatingCondEq.RegulatingControl><cim:RegulatingControl rdf:about="#_rc1"/></cim:RegulatingCondEq.RegulatingControl>
            </rdf:Description>
            """));
        assertEquals(expected, e.getMessage());
        e = refused(withContainers("", """
            <rdf:Description rdf:about="#_gen1">
                <cim:RegulatingCondEq.RegulatingControl rdf:parseType="Resource"><cim:RegulatingControl.enabled>true</cim:RegulatingControl.enabled></cim:RegulatingCondEq.RegulatingControl>
            </rdf:Description>
            """));
        assertEquals(expected, e.getMessage());
        e = refused(withContainers("", """
            <rdf:Description rdf:about="#_gen1">
                <cim:RegulatingCondEq.RegulatingControl rdf:resource="#_rc1"><cim:RegulatingControl rdf:about="#_rc1"/></cim:RegulatingCondEq.RegulatingControl>
            </rdf:Description>
            """));
        assertEquals(expected, e.getMessage());
    }

    @Test
    void resourceWithValueIsRefused() {
        CgmesModelException e = refused(withContainers("", """
            <rdf:Description rdf:about="#_t1"><cim:Terminal.ConnectivityNode rdf:resource="#_cn1">text</cim:Terminal.ConnectivityNode></rdf:Description>
            """));
        assertEquals("The property Terminal.ConnectivityNode of the object _t1 has an rdf:resource and a value", e.getMessage());
    }

    @Test
    void propertyInRdfMdOrDmNamespaceIsRefused() {
        CgmesModelException e = refused(withContainers("", """
            <rdf:Description rdf:about="#_t1"><rdf:type rdf:resource="http://iec.ch/TC57/CIM100#Terminal"/></rdf:Description>
            """));
        assertEquals("The object _t1 has the property rdf:type. A property of a difference model must not be in the rdf, md or dm namespace",
            e.getMessage());
        e = refused(withContainers("", """
            <rdf:Description rdf:about="#_t1"><md:Model.version>2</md:Model.version></rdf:Description>
            """));
        assertEquals("The object _t1 has the property md:Model.version. A property of a difference model must not be in the rdf, md or dm namespace",
            e.getMessage());
        e = refused(withContainers("", """
            <rdf:Description rdf:about="#_t1"><dm:x>2</dm:x></rdf:Description>
            """));
        assertEquals("The object _t1 has the property dm:x. A property of a difference model must not be in the rdf, md or dm namespace",
            e.getMessage());
    }

    @Test
    void objectInMdOrDmNamespaceIsRefused() {
        assertEquals("A container of a difference model contains md:FullModel. The reader does not support it",
            refused(withContainers("", "<md:FullModel rdf:about=\"urn:uuid:full\"/>")).getMessage());
        assertEquals("A container of a difference model contains dm:DifferenceModel. The reader does not support it",
            refused(withContainers("", "<dm:DifferenceModel rdf:about=\"urn:uuid:other\"/>")).getMessage());
    }

    /** The reader accepts rdf:datatype and xml:lang, and refuses other attributes. */
    @Test
    void attributes() {
        CgmesDifferenceModel model = read(withContainers("", """
            <rdf:Description rdf:about="#_t1" xml:lang="en">
                <cim:IdentifiedObject.name xml:lang="en" rdf:datatype="http://www.w3.org/2001/XMLSchema#string">T1</cim:IdentifiedObject.name>
            </rdf:Description>
            """));
        assertEquals(List.of(new CgmesStatement("_t1", "IdentifiedObject.name", "T1", false)), model.forward());
        assertEquals("The object _t1 has the attribute cim:ACDCTerminal.connected. The reader does not support it",
            refused(withContainers("", "<rdf:Description rdf:about=\"#_t1\" cim:ACDCTerminal.connected=\"true\"/>")).getMessage());
        assertEquals("The object _t1 has the attribute about. The reader does not support it",
            refused(withContainers("", "<rdf:Description rdf:about=\"#_t1\" about=\"#_t2\"/>")).getMessage());
        assertEquals("The property Terminal.ConnectivityNode of the object _t1 has the attribute rdf:nodeID. The reader does not support it",
            refused(withContainers("", """
                <rdf:Description rdf:about="#_t1"><cim:Terminal.ConnectivityNode rdf:nodeID="n1"/></rdf:Description>
                """)).getMessage());
        assertEquals("The property Terminal.ConnectivityNode of the object _t1 has the attribute cim:IdentifiedObject.name. The reader does not support it",
            refused(withContainers("", """
                <rdf:Description rdf:about="#_t1"><cim:Terminal.ConnectivityNode cim:IdentifiedObject.name="n"/></rdf:Description>
                """)).getMessage());
    }

    @Test
    void streamIsNotClosed() {
        boolean[] closed = {false};
        ByteArrayInputStream is = new ByteArrayInputStream((START + HEADER + END).getBytes(StandardCharsets.UTF_8)) {
            @Override
            public void close() {
                closed[0] = true;
            }
        };
        CgmesDifferenceXmlReader.read(is);
        assertFalse(closed[0]);
    }

    @Test
    void objectWithoutOneIdentifierIsRefused() {
        String expected = " in a difference model must have either rdf:ID or rdf:about, with a value that is not empty";
        assertEquals("The object rdf:Description" + expected,
            refused(withContainers("", "<rdf:Description><cim:ACDCTerminal.connected>true</cim:ACDCTerminal.connected></rdf:Description>")).getMessage());
        assertEquals("The object cim:Terminal" + expected, refused(withContainers("", "<cim:Terminal rdf:ID=\"_t1\" rdf:about=\"#_t1\"/>")).getMessage());
        assertEquals("The object cim:Terminal" + expected, refused(withContainers("", "<cim:Terminal rdf:ID=\"\"/>")).getMessage());
        assertEquals("The object rdf:Description" + expected, refused(withContainers("", "<rdf:Description rdf:about=\"#\"/>")).getMessage());
    }

    @Test
    void otherRdfElementInContainerIsRefused() {
        CgmesModelException e = refused(withContainers("", "<rdf:Bag rdf:about=\"#_b\"/>"));
        assertEquals("A container of a difference model contains rdf:Bag. The reader does not support it", e.getMessage());
    }

    @Test
    void headerErrorsAreRefused() {
        assertEquals("The dm:DifferenceModel has no rdf:about",
            refused(START + "<dm:DifferenceModel><md:Model.version>1</md:Model.version>" + END).getMessage());
        assertEquals("The dm:DifferenceModel urn:uuid:diff has no md:Model.version",
            refused(START + "<dm:DifferenceModel rdf:about=\"urn:uuid:diff\">" + END).getMessage());
        assertEquals("The header of a dm:DifferenceModel contains md:Model.other. The reader does not support it",
            refused(START + HEADER + "<md:Model.other>x</md:Model.other>" + END).getMessage());
        assertEquals("The element md:Model.Supersedes of a difference model must be empty with an rdf:resource",
            refused(START + HEADER + "<md:Model.Supersedes>urn:uuid:base</md:Model.Supersedes>" + END).getMessage());
        assertEquals("The element md:Model.Supersedes of a difference model must be empty with an rdf:resource",
            refused(START + HEADER + "<md:Model.Supersedes rdf:resource=\"urn:uuid:base\">x</md:Model.Supersedes>" + END).getMessage());
        assertEquals("The element md:Model.DependentOn of a difference model must be empty with an rdf:resource",
            refused(START + HEADER + "<md:Model.DependentOn rdf:resource=\"urn:uuid:eq\"><md:x/></md:Model.DependentOn>" + END).getMessage());
        assertEquals("The element md:Model.description of a difference model must contain only text",
            refused(START + HEADER + "<md:Model.description><md:x/></md:Model.description>" + END).getMessage());
    }

    @Test
    void headerValuesThatAreNotValidAreRefused() {
        assertEquals("The md:Model.scenarioTime of a difference model must be a date and time, not x",
            refused(START + HEADER + "<md:Model.scenarioTime>x</md:Model.scenarioTime>" + END).getMessage());
        assertEquals("The md:Model.created of a difference model must be a date and time, not x",
            refused(START + HEADER + "<md:Model.created>x</md:Model.created>" + END).getMessage());
        assertEquals("The md:Model.version of a difference model must be an integer, not x",
            refused(withHeader("<md:Model.version>x</md:Model.version>")).getMessage());
    }

    @Test
    void repeatedHeaderValueIsRefused() {
        for (String property : List.of("Model.scenarioTime", "Model.created", "Model.description", "Model.modelingAuthoritySet")) {
            String value = property.contains("Time") || property.contains("created") ? "2026-01-01T00:00:00Z" : "x";
            String element = "<md:" + property + ">" + value + "</md:" + property + ">";
            assertEquals("The dm:DifferenceModel urn:uuid:diff contains more than one md:" + property,
                refused(START + HEADER + element + element + END).getMessage());
        }
        assertEquals("The dm:DifferenceModel urn:uuid:diff contains more than one md:Model.version",
            refused(START + HEADER + "<md:Model.version>2</md:Model.version>" + END).getMessage());
    }

    @Test
    void secondContainerIsRefused() {
        CgmesModelException e = refused(START + HEADER
            + "<dm:forwardDifferences rdf:parseType=\"Statements\"/><dm:forwardDifferences rdf:parseType=\"Statements\"/>" + END);
        assertEquals("The dm:DifferenceModel contains more than one dm:forwardDifferences", e.getMessage());
    }

    @Test
    void textOutsideAPropertyIsRefused() {
        CgmesModelException e = refused(withContainers("", "text"));
        assertEquals("A difference model contains the text 'text' outside a property", e.getMessage());
    }

    private static boolean isDifferenceModel(String xml) {
        return CgmesDifferenceXmlReader.isDifferenceModel(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void differenceModelFileIsRecognised() {
        assertTrue(isDifferenceModel(withContainers("", "")));
    }

    @Test
    void otherFilesAreNotDifferenceModels() {
        assertFalse(isDifferenceModel(START + "<md:FullModel rdf:about=\"urn:uuid:full\"/><dm:DifferenceModel rdf:about=\"urn:uuid:diff\"/></rdf:RDF>"));
        assertFalse(isDifferenceModel(START + "</rdf:RDF>"));
        assertFalse(isDifferenceModel("<dm:DifferenceModel xmlns:dm=\"" + DM_NAMESPACE + "\"/>"));
        assertFalse(isDifferenceModel("not xml"));
    }

    @Test
    void textAndDoctypeBeforeTheDifferenceModelAreSkipped() {
        assertTrue(isDifferenceModel(START + "text" + HEADER + END));
        assertTrue(isDifferenceModel("<?xml version=\"1.0\"?><!DOCTYPE rdf:RDF>" + START.substring(START.indexOf("<rdf:RDF")) + HEADER + END));
    }
}
