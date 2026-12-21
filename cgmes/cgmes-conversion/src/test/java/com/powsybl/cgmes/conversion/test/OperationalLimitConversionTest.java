/**
 * Copyright (c) 2024, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */

package com.powsybl.cgmes.conversion.test;

import com.google.re2j.Pattern;
import com.powsybl.cgmes.conversion.CgmesExport;
import com.powsybl.cgmes.conversion.CgmesImport;
import com.powsybl.commons.test.AbstractSerDeTest;
import com.powsybl.iidm.network.*;
import com.powsybl.iidm.network.test.EurostagTutorialExample1Factory;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.util.*;

import static com.powsybl.cgmes.conversion.Conversion.*;
import static com.powsybl.cgmes.conversion.test.ConversionUtil.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Romain Courtier {@literal <romain.courtier at rte-france.com>}
 */

class OperationalLimitConversionTest extends AbstractSerDeTest {

    private static final Pattern OPERATIONAL_LIMIT_SET = Pattern.compile("<cim:OperationalLimitSet rdf:ID=\"(.*?)\">");
    private static final Pattern OPERATIONAL_LIMIT_TYPE = Pattern.compile("<cim:OperationalLimitType rdf:ID=\"(.*?)\">");
    private static final Pattern ACTIVE_POWER_LIMIT = Pattern.compile("<cim:ActivePowerLimit rdf:ID=\"(.*?)\">");
    private static final Pattern CURRENT_LIMIT = Pattern.compile("<cim:CurrentLimit rdf:ID=\"(.*?)\">");

    private static final String DIR = "/issues/operational-limits/";
    private static final String DIR_LOWER_LIMITS = "/issues/lower-limits/";

    @Test
    void importMultipleLimitsGroupsOnSameLineEndTest() {
        // CGMES network:
        //   An ACLineSegment LN with:
        //   - On side 1, 1 OperationalLimitSet OLS_1 (Spring).
        //   - On side 2, 2 OperationalLimitSet OLS_2 (Spring) and OLS_3 (Winter).
        //   All sets contain 3 CurrentLimit. Winter set has in addition 3 ActivePowerLimit.
        // IIDM network:
        //   All limits are imported.
        //   In case there is only 1 limit group on an extremity, it becomes the active set.
        Network network = readCgmesResources(DIR, "multiple_limitsets_on_same_terminal.xml");
        assertNotNull(network);

        // There is 1 set on side 1, 2 sets on side 2.
        Line line = network.getLine("LN");
        assertEquals(1, line.getOperationalLimitsGroups1().size());
        assertEquals(2, line.getOperationalLimitsGroups2().size());

        // The winter set (OLS_3) contains current limits and active power limits.
        Optional<OperationalLimitsGroup> winterLimits = line.getOperationalLimitsGroup2("OLS_3");
        assertTrue(winterLimits.isPresent());
        assertTrue(winterLimits.get().getCurrentLimits().isPresent());
        assertTrue(winterLimits.get().getActivePowerLimits().isPresent());

        // When an end has only 1 set, this set gets selected, otherwise none is.
        assertTrue(line.getSelectedOperationalLimitsGroup1().isPresent());
        assertFalse(line.getSelectedOperationalLimitsGroup2().isPresent());

        // The CGMES id/name have been preserved in a property.
        assertEquals("OLS_3", winterLimits.get().getProperty(PROPERTY_OPERATIONAL_LIMIT_SET_RDFID));
        assertEquals("Winter", winterLimits.get().getProperty(PROPERTY_OPERATIONAL_LIMIT_SET_NAME));
    }

    @Test
    void exportSelectedLimitsGroupTest() throws IOException {
        // IIDM network:
        //   A Line LN with:
        //   - On side 1, 1 (selected) OperationalLimitsGroup.
        //   - On side 2, 2 (not selected) OperationalLimitsGroup.
        // CGMES export:
        //   When the parameter to export all limits group is set to false, only the selected groups are exported.
        //   When it is set to true (default value), all limits group are exported, whether selected or not.
        Network network = readCgmesResources(DIR, "multiple_limitsets_on_same_terminal.xml");
        Properties exportParams = new Properties();
        exportParams.put(CgmesExport.EXPORT_ALL_LIMITS_GROUP, false);
        String eqFile = writeCgmesProfile(network, "EQ", tmpDir, exportParams);

        // Only 1 OperationalLimitsGroup is selected, so only 1 is exported.
        assertEquals(1, getUniqueMatches(eqFile, OPERATIONAL_LIMIT_SET).size());
        assertEquals(3, getUniqueMatches(eqFile, OPERATIONAL_LIMIT_TYPE).size());
        assertEquals(0, getUniqueMatches(eqFile, ACTIVE_POWER_LIMIT).size());
        assertEquals(3, getUniqueMatches(eqFile, CURRENT_LIMIT).size());

        // Manually select one of the limits group on side 2 and check that 2 OperationalLimitsGroup are now exported.
        network.getLine("LN").setSelectedOperationalLimitsGroup2("OLS_2");
        eqFile = writeCgmesProfile(network, "EQ", tmpDir, exportParams);
        assertEquals(2, getUniqueMatches(eqFile, OPERATIONAL_LIMIT_SET).size());
        assertEquals(3, getUniqueMatches(eqFile, OPERATIONAL_LIMIT_TYPE).size());
        assertEquals(0, getUniqueMatches(eqFile, ACTIVE_POWER_LIMIT).size());
        assertEquals(6, getUniqueMatches(eqFile, CURRENT_LIMIT).size());

        // Two selected on side 2, check that both are correctly exported
        network.getLine("LN").addSelectedOperationalLimitsGroups(TwoSides.TWO, "OLS_3");
        eqFile = writeCgmesProfile(network, "EQ", tmpDir, exportParams);
        assertEquals(3, getUniqueMatches(eqFile, OPERATIONAL_LIMIT_SET).size());
        assertEquals(3, getUniqueMatches(eqFile, OPERATIONAL_LIMIT_TYPE).size());
        assertEquals(3, getUniqueMatches(eqFile, ACTIVE_POWER_LIMIT).size());
        assertEquals(9, getUniqueMatches(eqFile, CURRENT_LIMIT).size());
        // revert to original situation
        network.getLine("LN").deselectOperationalLimitsGroups(TwoSides.TWO, "OLS_3");

        // Export all 3 limits groups, regardless of selected (default value of the parameter).
        eqFile = writeCgmesProfile(network, "EQ", tmpDir);
        assertEquals(3, getUniqueMatches(eqFile, OPERATIONAL_LIMIT_SET).size());
        assertEquals(3, getUniqueMatches(eqFile, OPERATIONAL_LIMIT_TYPE).size());
        assertEquals(3, getUniqueMatches(eqFile, ACTIVE_POWER_LIMIT).size());
        assertEquals(9, getUniqueMatches(eqFile, CURRENT_LIMIT).size());

        // The CGMES id/name have been correctly exported.
        String regex = "<cim:OperationalLimitSet rdf:ID=\"_OLS_NUM\">.*?<cim:IdentifiedObject.name>(.*?)</cim:IdentifiedObject.name>";
        assertEquals("Spring", getFirstMatch(eqFile, Pattern.compile(regex.replace("NUM", "1"), Pattern.DOTALL)));
        assertEquals("Spring", getFirstMatch(eqFile, Pattern.compile(regex.replace("NUM", "2"), Pattern.DOTALL)));
        assertEquals("Winter", getFirstMatch(eqFile, Pattern.compile(regex.replace("NUM", "3"), Pattern.DOTALL)));
    }

    @Test
    void limitSetsAssociatedToTerminalsTest() {
        // CGMES network:
        //   OperationalLimitSet with CurrentLimit associated to the Terminal of:
        //   a BoundaryLine DL, a Line ACL, a Switch SW, a TwoWindingTransformer PT2, a ThreeWindingTransformer PT3.
        // IIDM network:
        //   Limits associated to terminals of lines or transformers are imported,
        //   limits associated to terminals of switch are discarded.
        Network network = readCgmesResources(DIR, "limitsets_associated_to_terminals_EQ.xml",
                "limitsets_EQBD.xml", "limitsets_TPBD.xml");

        // OperationalLimitSet on boundary line terminal is imported smoothly.
        assertNotNull(network.getBoundaryLine("DL"));
        assertTrue(network.getBoundaryLine("DL").getCurrentLimits().isPresent());

        // OperationalLimitSet on ACLineSegment terminals are imported smoothly.
        assertNotNull(network.getLine("ACL"));
        assertTrue(network.getLine("ACL").getCurrentLimits1().isPresent());
        assertTrue(network.getLine("ACL").getCurrentLimits2().isPresent());

        // OperationalLimitSet on PowerTransformers terminals are imported smoothly.
        assertNotNull(network.getTwoWindingsTransformer("PT2"));
        assertTrue(network.getTwoWindingsTransformer("PT2").getCurrentLimits1().isPresent());
        assertTrue(network.getTwoWindingsTransformer("PT2").getCurrentLimits2().isPresent());

        assertNotNull(network.getThreeWindingsTransformer("PT3"));
        assertTrue(network.getThreeWindingsTransformer("PT3").getLeg1().getCurrentLimits().isPresent());
        assertTrue(network.getThreeWindingsTransformer("PT3").getLeg2().getCurrentLimits().isPresent());
        assertTrue(network.getThreeWindingsTransformer("PT3").getLeg3().getCurrentLimits().isPresent());

        // There can't be any limit associated to switches in IIDM, but check anyway that the switch has been imported.
        assertNotNull(network.getSwitch("SW"));
    }

    @Test
    void limitSetsAssociatedToEquipmentsTest() throws IOException {
        // CGMES network:
        //   OperationalLimitSet with CurrentLimit associated to:
        //   a BoundaryLine DL, a Line ACL, a Switch SW, a TwoWindingTransformer PT2, a ThreeWindingTransformer PT3.
        // IIDM network:
        //   Limits associated to lines are imported, limits associated to transformers or switches are discarded.
        Network network = readCgmesResources(DIR, "limitsets_associated_to_equipments_EQ.xml",
                "limitsets_EQBD.xml", "limitsets_TPBD.xml");

        // OperationalLimitSet on boundary line is imported on its single extremity.
        assertNotNull(network.getBoundaryLine("DL"));
        assertTrue(network.getBoundaryLine("DL").getCurrentLimits().isPresent());

        // OperationalLimitSet on ACLineSegment is imported on its two extremities.
        assertNotNull(network.getLine("ACL"));
        assertTrue(network.getLine("ACL").getCurrentLimits1().isPresent());
        assertTrue(network.getLine("ACL").getCurrentLimits2().isPresent());

        // OperationalLimitSet on PowerTransformers are discarded.
        assertNotNull(network.getTwoWindingsTransformer("PT2"));
        assertFalse(network.getTwoWindingsTransformer("PT2").getCurrentLimits1().isPresent());
        assertFalse(network.getTwoWindingsTransformer("PT2").getCurrentLimits2().isPresent());

        assertNotNull(network.getThreeWindingsTransformer("PT3"));
        assertFalse(network.getThreeWindingsTransformer("PT3").getLeg1().getCurrentLimits().isPresent());
        assertFalse(network.getThreeWindingsTransformer("PT3").getLeg2().getCurrentLimits().isPresent());
        assertFalse(network.getThreeWindingsTransformer("PT3").getLeg3().getCurrentLimits().isPresent());

        // There can't be any limit associated to switches in IIDM, but check anyway that the switch has been imported.
        assertNotNull(network.getSwitch("SW"));

        // Verify that 3 OperationalLimitSet are exported back to CGMES:
        // 1 for the boundary line, 1 per extremity of the ACLineSegment.
        String eqFile = writeCgmesProfile(network, "EQ", tmpDir);
        assertEquals(3, getElementCount(eqFile, "OperationalLimitSet"));
        assertOperationalLimitSetTerminal(eqFile, "OLS_ACL", "T_ACL_1");
        assertOperationalLimitSetTerminal(eqFile, "T_ACL_2_OLS_ACL-1_OLS", "T_ACL_2");
        assertOperationalLimitSetTerminal(eqFile, "OLS_DL", "T_DL_2");
    }

    private void assertOperationalLimitSetTerminal(String eqFile, String limitSetId, String terminalId) {
        String olsAcl = getElement(eqFile, "OperationalLimitSet", limitSetId);
        assertEquals(terminalId, getResource(olsAcl, "OperationalLimitSet.Terminal"));
    }

    @Test
    void loadingLimitTest() {
        // CGMES network:
        //   An ACLineSegment ACL with:
        //   - on side 1: CurrentLimit and ApparentPowerLimit (each time patl and tatl).
        //   - on side 2: CurrentLimit (2 patl and 2 tatl of same duration).
        // IIDM network:
        //   Limits are imported. In case of multiple limits with same terminal/kind/duration, the lowest value is kept.
        Network network = readCgmesResources(DIR, "loading_limits.xml");

        // Loading limits on side 1 have been imported smoothly.
        Line line = network.getLine("ACL");
        assertTrue(line.getCurrentLimits1().isPresent());
        assertEquals(100.0, line.getCurrentLimits1().get().getPermanentLimit());
        assertEquals(200.0, line.getCurrentLimits1().get().getTemporaryLimit(600).getValue());

        assertTrue(line.getActivePowerLimits1().isPresent());
        assertEquals(101.0, line.getActivePowerLimits1().get().getPermanentLimit());
        assertEquals(201.0, line.getActivePowerLimits1().get().getTemporaryLimit(600).getValue());

        assertTrue(line.getApparentPowerLimits1().isPresent());
        assertEquals(102.0, line.getApparentPowerLimits1().get().getPermanentLimit());
        assertEquals(202.0, line.getApparentPowerLimits1().get().getTemporaryLimit(600).getValue());

        // When several limits of same kind and duration are defined on the same terminal, only the lowest is kept.
        assertTrue(line.getCurrentLimits2().isPresent());
        assertEquals(99.0, line.getCurrentLimits2().get().getPermanentLimit());
        assertEquals(199.0, line.getCurrentLimits2().get().getTemporaryLimit(600).getValue());
    }

    @Test
    void voltageLimitTest() {
        // CGMES network:
        //   3 BusbarSection in 3 VoltageLevel:
        //   VL_1 has 420/380 kV high/lowVoltageLimit, BBS_1 has 410/390 kV high/low VoltageLimit.
        //   VL_2 has 420/380 kV high/lowVoltageLimit, BBS_2 has 430/370 kV high/low VoltageLimit.
        //   VL_3 has 380/420 kV high/lowVoltageLimit, BBS_3 has 420/380 kV high/low VoltageLimit.
        // IIDM network:
        //   The IIDM VoltageLevel's limit is the most restrictive one between
        //   the CGMES VoltageLevel's limit and the CGMES VoltageLimit value.
        //   Inconsistent limits (low > high) aren't imported.
        Network network = readCgmesResources(DIR, "voltage_limits.xml");

        // The most restrictive limits for VL_1 are the VoltageLimit values.
        VoltageLevel vl1 = network.getVoltageLevel("VL_1");
        assertNotNull(vl1);
        assertEquals(410.0, vl1.getHighVoltageLimit());
        assertEquals(390.0, vl1.getLowVoltageLimit());

        // The most restrictive limits for VL_2 are the VoltageLevel's high/lowVoltageLimit.
        VoltageLevel vl2 = network.getVoltageLevel("VL_2");
        assertNotNull(vl2);
        assertEquals(420.0, vl2.getHighVoltageLimit());
        assertEquals(380.0, vl2.getLowVoltageLimit());

        // The only applicable limits for VL_3 are the VoltageLimit values.
        VoltageLevel vl3 = network.getVoltageLevel("VL_3");
        assertNotNull(vl3);
        assertEquals(420.0, vl3.getHighVoltageLimit());
        assertEquals(380.0, vl3.getLowVoltageLimit());
    }

    @Test
    void missingLimitsTest() {
        // CGMES network:
        //   An ACLineSegment ACL with 1 OperationalLimitSet on each side.
        //   On side 1, the limit set is missing the PATL. On side 2, the limit set is missing the TATL value for 1200s.
        // IIDM network:
        //   PATL are computed when missing as percentage * lowest tatl value.
        //   TATL are discarded when value is missing.
        Network network = readCgmesResources(DIR, "missing_limits.xml");

        // By default, if PATL is missing, it is set to the lowest TATL value.
        Line line = network.getLine("ACL");
        assertTrue(line.getCurrentLimits1().isPresent());
        assertEquals(125, line.getCurrentLimits1().get().getTemporaryLimits().iterator().next().getValue());
        assertEquals(125, line.getCurrentLimits1().get().getPermanentLimit());

        // It the parameter is set, the missing PATL is calculated as percentage (0.80) * lowest tatl value (125) = 100.
        Properties importParams = new Properties();
        importParams.setProperty(CgmesImport.MISSING_PERMANENT_LIMIT_PERCENTAGE, "80");
        network = readCgmesResources(importParams, DIR, "missing_limits.xml");
        line = network.getLine("ACL");
        assertTrue(line.getCurrentLimits1().isPresent());
        assertEquals(125, line.getCurrentLimits1().get().getTemporaryLimits().iterator().next().getValue());
        assertEquals(100, line.getCurrentLimits1().get().getPermanentLimit());

        // TATL for 1200s has no value, the limit is discarded.
        assertTrue(line.getCurrentLimits2().isPresent());
        assertNull(line.getCurrentLimits2().get().getTemporaryLimit(1200));
    }

    @Test
    void limitsCim100Test() {
        // CGMES network:
        //   An ACLineSegment ACL with CurrentLimit and ApparentPowerLimit (each time patl and tatl) on side 1.
        // IIDM network:
        //   Limits are imported smoothly.
        Network network = readCgmesResources(DIR, "limits_cim100.xml");

        // The difference between CIM16 and CIM100 limits lies in the naming of attributes: value and limitType.
        // It is therefore relevant to test that values and type (permanent vs temporary) are correctly converted
        // from the graph to the property bag. Everything else is common and doesn't need to be tested again.
        Line line = network.getLine("ACL");
        assertTrue(line.getCurrentLimits1().isPresent());
        assertEquals(100.0, line.getCurrentLimits1().get().getPermanentLimit());
        assertEquals(200.0, line.getCurrentLimits1().get().getTemporaryLimit(600).getValue());

        assertTrue(line.getActivePowerLimits1().isPresent());
        assertEquals(101.0, line.getActivePowerLimits1().get().getPermanentLimit());
        assertEquals(201.0, line.getActivePowerLimits1().get().getTemporaryLimit(600).getValue());

        assertTrue(line.getApparentPowerLimits1().isPresent());
        assertEquals(102.0, line.getApparentPowerLimits1().get().getPermanentLimit());
        assertEquals(202.0, line.getApparentPowerLimits1().get().getTemporaryLimit(600).getValue());
    }

    @Test
    void missingTatlName() throws IOException {
        Network network = EurostagTutorialExample1Factory.create();
        Line line = network.getLine("NHV1_NHV2_1");

        line.getOrCreateSelectedOperationalLimitsGroup1().newCurrentLimits().setPermanentLimit(500).add();
        line.getOrCreateSelectedOperationalLimitsGroup2().newCurrentLimits()
                .setPermanentLimit(1100)
                .beginTemporaryLimit()
                .setName("")
                .setAcceptableDuration(10 * 60)
                .setValue(1200)
                .endTemporaryLimit()
                .add();

        String eqFile = writeCgmesProfile(network, "EQ", tmpDir);
        String currentLimits = getElement(eqFile, "CurrentLimit", "NHV1_NHV2_1_ACLS_T_2_DEFAULT_OLS_CurrentLimit_TATL_600_OLV");
        assertTrue(currentLimits.contains("<cim:IdentifiedObject.name>TATL 600</cim:IdentifiedObject.name>"));
    }

    @Test
    void currentLowerLimitsTest() {
        Network network = readCgmesResources(DIR_LOWER_LIMITS, "lower_limits_EQ.xml", "lower_limits_SSH.xml");

        Line line = network.getLine("ACLineSegment12");
        assertNotNull(line);

        // Side 1
        String operationalLimitSet1Id = "OperationalLimitSet_T1";
        assertEquals(2, line.getOperationalLimitsGroups1().size());
        assertEquals(operationalLimitSet1Id, line.getSelectedOperationalLimitsGroupId1().orElseThrow());
        assertOverloadLimits(line.getCurrentLimits1().orElseThrow(), 1000.0, "TATL 900 Current T1", 1200.0);

        OperationalLimitsGroup lowerLimitsGroup1 = line.getOperationalLimitsGroups1().stream()
                .filter(op -> op.getCurrentLimits()
                        .map(limits -> limits.getDetectionKind() == DetectionKind.LOW)
                        .orElse(false))
                .findFirst()
                .orElseThrow();
        assertFalse(line.getAllSelectedOperationalLimitsGroups(TwoSides.ONE).contains(lowerLimitsGroup1)); // Lower limits are not selected
        assertTrippingCurrentLimits(lowerLimitsGroup1, operationalLimitSet1Id, "TC Current T1", 1400, "TCT Current T1");

        // Side 2
        String operationalLimitSet2Id = "OperationalLimitSet_T2";
        assertEquals(2, line.getOperationalLimitsGroups2().size());
        assertEquals(operationalLimitSet2Id, line.getSelectedOperationalLimitsGroupId2().orElseThrow());
        assertOverloadLimits(line.getCurrentLimits2().orElseThrow(), 1050.0, "TATL 900 Current T2", 1250.0);

        OperationalLimitsGroup lowerLimitsGroup2 = line.getOperationalLimitsGroups2().stream()
                .filter(op -> op.getCurrentLimits()
                        .map(limits -> limits.getDetectionKind() == DetectionKind.LOW)
                        .orElse(false))
                .findFirst()
                .orElseThrow();
        assertFalse(line.getAllSelectedOperationalLimitsGroups(TwoSides.TWO).contains(lowerLimitsGroup2)); // Lower limits are not selected
        assertTrippingCurrentLimits(lowerLimitsGroup2, operationalLimitSet2Id, "TC Current T2", 1350, "TCT Current T2");
    }

    private static void assertOverloadLimits(CurrentLimits currentLimits, double permanentLimit, String tatlName, double temporaryLimit) {
        assertEquals(DetectionKind.HIGH, currentLimits.getDetectionKind());
        assertEquals("permanent", currentLimits.getPermanentLimitName());
        assertEquals(permanentLimit, currentLimits.getPermanentLimit());
        assertEquals(1, currentLimits.getTemporaryLimits().size());
        LoadingLimits.TemporaryLimit tatl = currentLimits.getTemporaryLimit(900);
        assertNotNull(tatl);
        assertEquals(temporaryLimit, tatl.getValue());
        assertEquals(tatlName, tatl.getName());
    }

    private static void assertTrippingCurrentLimits(OperationalLimitsGroup limitsGroup, String operationalLimitSetId,
                                                    String tcExpectedName, double tctExpectedValue, String tctExpectedName) {
        assertEquals(operationalLimitSetId, limitsGroup.getProperty(PROPERTY_OPERATIONAL_LIMIT_SET_RDFID));
        assertTrue(limitsGroup.getActivePowerLimits().isEmpty());
        assertTrue(limitsGroup.getApparentPowerLimits().isEmpty());

        CurrentLimits lowerLimits = limitsGroup.getCurrentLimits().orElseThrow();
        assertEquals(DetectionKind.LOW, lowerLimits.getDetectionKind());
        assertEquals(2, lowerLimits.getTemporaryLimits().size());
        LoadingLimits.TemporaryLimit tc = lowerLimits.getTemporaryLimit(0);
        assertNotNull(tc);
        assertEquals(1500, tc.getValue());
        assertEquals(tcExpectedName, tc.getName());

        LoadingLimits.TemporaryLimit tct = lowerLimits.getTemporaryLimit(800);
        assertNotNull(tct);
        assertEquals(tctExpectedValue, tct.getValue());
        assertEquals(tctExpectedName, tct.getName());
    }

    @Test
    void currentLowerLimitsExportTest() throws IOException {
        Network network = readCgmesResources(DIR_LOWER_LIMITS, "lower_limits_EQ.xml", "lower_limits_SSH.xml");

        Properties exportParameters = new Properties();
        exportParameters.put(CgmesExport.PROFILES, List.of("EQ"));

        String baseName = "lowerLimits";
        network.write("CGMES", exportParameters, tmpDir.toAbsolutePath().resolve(baseName));

        String eqXml = Files.readString(tmpDir.toAbsolutePath().resolve(baseName + "_EQ.xml"));
        assertTc(eqXml, "OperationalLimitSet_T1_CurrentLimit_TC_OLV", "TC Current T1", "OperationalLimitSet_T1");
        assertTct(eqXml, "OperationalLimitSet_T1_CurrentLimit_TCT_800_OLV", "TCT Current T1", 1400.0, "OperationalLimitSet_T1");

        assertTc(eqXml, "OperationalLimitSet_T2_CurrentLimit_TC_OLV", "TC Current T2", "OperationalLimitSet_T2");
        assertTct(eqXml, "OperationalLimitSet_T2_CurrentLimit_TCT_800_OLV", "TCT Current T2", 1350.0, "OperationalLimitSet_T2");
    }

    private static void assertTc(String eqXml, String rdfid, String expectedName, String operationalLimitSetId) {
        String tc = getElement(eqXml, "CurrentLimit", rdfid);
        assertNotNull(tc);
        assertEquals(expectedName, getAttribute(tc, "IdentifiedObject.name"));
        assertEquals(1500, Double.parseDouble(getAttribute(tc, "CurrentLimit.normalValue")));
        assertEquals(operationalLimitSetId, getResource(tc, "OperationalLimit.OperationalLimitSet"));
        String tctLimitTypeId = getResource(tc, "OperationalLimit.OperationalLimitType");
        assertNotNull(tctLimitTypeId);
        assertTrue(tctLimitTypeId.startsWith("TC_OLT"));

        String tctLimitType = getElement(eqXml, "OperationalLimitType", tctLimitTypeId);
        assertNotNull(tctLimitType);
        assertTrue(tctLimitType.contains("LimitKind.tc\""));
    }

    private static void assertTct(String eqXml, String rdfid, String expectedName, double expectedValue, String operationalLimitSetId) {
        int acceptableDuration = 800;
        String tct = getElement(eqXml, "CurrentLimit", rdfid);
        assertNotNull(tct);
        assertEquals(expectedName, getAttribute(tct, "IdentifiedObject.name"));

        assertEquals(expectedValue, Double.parseDouble(getAttribute(tct, "CurrentLimit.normalValue")));
        assertEquals(operationalLimitSetId, getResource(tct, "OperationalLimit.OperationalLimitSet"));
        String tctLimitTypeId = getResource(tct, "OperationalLimit.OperationalLimitType");
        assertNotNull(tctLimitTypeId);
        assertTrue(tctLimitTypeId.startsWith("TCT_" + acceptableDuration + "_OLT"));

        String tctLimitType = getElement(eqXml, "OperationalLimitType", tctLimitTypeId);
        assertNotNull(tctLimitType);

        assertEquals(acceptableDuration, Integer.parseInt(getAttribute(tctLimitType, "OperationalLimitType.acceptableDuration")));
        assertTrue(tctLimitType.contains("LimitKind.tct\""));
    }
}
