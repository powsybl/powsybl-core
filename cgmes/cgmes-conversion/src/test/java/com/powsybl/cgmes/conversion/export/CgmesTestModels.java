/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.conversion.export;

import com.powsybl.cgmes.conversion.CgmesDifferencePlan;
import com.powsybl.cgmes.model.statement.CgmesObject;
import com.powsybl.cgmes.model.statement.CgmesObjectChange;
import com.powsybl.cgmes.model.statement.CgmesProperty;
import com.powsybl.cgmes.model.statement.CgmesStatement;
import com.powsybl.commons.datasource.MemDataSource;
import com.powsybl.commons.report.ReportNode;
import com.powsybl.commons.report.ReportNodeAdder;
import com.powsybl.commons.report.ReportNodeNoOp;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.VoltageLevel;
import com.powsybl.iidm.network.regulation.RegulationMode;
import com.powsybl.iidm.network.test.EurostagTutorialExample1Factory;
import com.powsybl.iidm.serde.NetworkSerDe;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.powsybl.cgmes.conversion.Conversion.PROPERTY_REGULATING_CONTROL;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

/**
 * CGMES models for the tests of the SSH export, built from networks in code.
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
public final class CgmesTestModels {

    public static final String SHARED_CONTROL_GENERATOR = EurostagTutorialExample1Factory.GENERATOR_ID;
    public static final String SHARED_CONTROL_SHUNT = "SHUNT1";
    public static final String SHARED_CONTROL_SHUNT_2 = "SHUNT2";

    /**
     * The state variables of the IIDM data: the update of a partial SSH does not keep the state variables of the network.
     */
    private static final Pattern STATE_VARIABLE = Pattern.compile(" (p|q|p1|q1|p2|q2|p3|q3|v|angle|solvedTapPosition|solvedSectionCount)=\"[^\"]*\"");

    /**
     * A bus of the bus view of a node-breaker voltage level: the IIDM data contains it only with its state variables.
     */
    private static final Pattern CALCULATED_BUS = Pattern.compile("\\s*<iidm:bus nodes=\"[^\"]*\"/>");

    /**
     * The SSH update recomputes the maximum active power of an HVDC line (issue 4111).
     */
    private static final Pattern HVDC_LINE_MAX_P = Pattern.compile("(<iidm:hvdcLine .*?) maxP=\"[^\"]*\"");

    /**
     * The state variables that the IIDM data keeps as properties, for example at the star bus of a three windings transformer.
     */
    private static final Pattern STATE_VARIABLE_PROPERTY = Pattern.compile("\\s*<iidm:property name=\"(v|angle)\" value=\"[^\"]*\"/>");

    /**
     * The droop of an active power control: CGMES has no droop.
     */
    private static final Pattern DROOP = Pattern.compile("(<apc:activePowerControl .*?) droop=\"[^\"]*\"");

    private CgmesTestModels() {
    }

    /**
     * The CGMES files of the network, in memory.
     */
    public static MemDataSource cgmesFiles(Network network) {
        MemDataSource dataSource = new MemDataSource();
        network.write("CGMES", null, dataSource);
        return dataSource;
    }

    /**
     * The network exported to CGMES and imported again, so that it has the CGMES properties and aliases of an import.
     */
    public static Network cgmesRoundTrip(Network network) {
        return Network.read(cgmesFiles(network));
    }

    /**
     * The CGMES files of Eurostag with two shunt compensators at the bus of the generator.
     * In the EQ, the two shunt compensators refer to the regulating control of the generator,
     * so the generator and the shunt compensators share one regulating control.
     */
    public static MemDataSource sharedControlFiles() {
        Network base = EurostagTutorialExample1Factory.create();
        VoltageLevel vlgen = base.getVoltageLevel(EurostagTutorialExample1Factory.VLGEN);
        for (String shuntId : List.of(SHARED_CONTROL_SHUNT, SHARED_CONTROL_SHUNT_2)) {
            vlgen.newShuntCompensator()
                .setId(shuntId)
                .setBus(EurostagTutorialExample1Factory.NGEN)
                .setConnectableBus(EurostagTutorialExample1Factory.NGEN)
                .setSectionCount(1)
                .newVoltageRegulation()
                    .withMode(RegulationMode.VOLTAGE)
                    .withRegulating(true)
                    .withTargetDeadband(0.5)
                    .add()
                .setLocalTargetV(24.5)
                .newLinearModel()
                    .setMaximumSectionCount(1)
                    .setBPerSection(1e-5)
                    .add()
                .add();
        }
        MemDataSource dataSource = cgmesFiles(base);
        try {
            String eqName = dataSource.listNames(".*_EQ.*").iterator().next();
            String eq;
            try (InputStream is = dataSource.newInputStream(eqName)) {
                eq = new String(is.readAllBytes(), StandardCharsets.UTF_8);
            }
            Matcher generatorControl = regulatingControlReference(SHARED_CONTROL_GENERATOR).matcher(eq);
            assertTrue(generatorControl.find());
            String controlId = generatorControl.group(3);
            for (String shuntId : List.of(SHARED_CONTROL_SHUNT, SHARED_CONTROL_SHUNT_2)) {
                Matcher shuntControl = regulatingControlReference(shuntId).matcher(eq);
                assertTrue(shuntControl.find());
                eq = shuntControl.replaceFirst(Matcher.quoteReplacement(shuntControl.group(1) + controlId + shuntControl.group(4)));
            }
            try (OutputStream os = dataSource.newOutputStream(eqName, false)) {
                os.write(eq.getBytes(StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return dataSource;
    }

    /**
     * The network of {@link #sharedControlFiles()}: the generator and the two shunt compensators share one regulating control.
     */
    public static Network withSharedControl() {
        Network network = Network.read(sharedControlFiles());
        String sharedControl = sharedControl(network);
        assertNotNull(sharedControl);
        assertEquals(sharedControl, network.getShuntCompensator(SHARED_CONTROL_SHUNT).getProperty(PROPERTY_REGULATING_CONTROL));
        assertEquals(sharedControl, network.getShuntCompensator(SHARED_CONTROL_SHUNT_2).getProperty(PROPERTY_REGULATING_CONTROL));
        return network;
    }

    /**
     * The id of the regulating control that the generator and the shunt compensators of {@link #withSharedControl()} share.
     */
    public static String sharedControl(Network network) {
        return network.getGenerator(SHARED_CONTROL_GENERATOR).getProperty(PROPERTY_REGULATING_CONTROL);
    }

    /**
     * The XIIDM of the network, without the state variables, without the data that the SSH update recomputes,
     * and without the data that CGMES does not contain.
     * Two networks with the same SSH data and the same equipment data have the same IIDM data.
     */
    public static String iidmData(Network network) {
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        NetworkSerDe.write(network, os);
        StringBuilder data = new StringBuilder();
        for (String line : os.toString(StandardCharsets.UTF_8).split("\\R")) {
            String withoutStateVariables = STATE_VARIABLE.matcher(line).replaceAll("");
            if (!CALCULATED_BUS.matcher(withoutStateVariables).matches() && !STATE_VARIABLE_PROPERTY.matcher(withoutStateVariables).matches()) {
                String withoutRecomputedData = HVDC_LINE_MAX_P.matcher(withoutStateVariables).replaceAll("$1");
                data.append(DROOP.matcher(withoutRecomputedData).replaceAll("$1")).append('\n');
            }
        }
        return data.toString();
    }

    /**
     * The whole XIIDM of the network: also the state variables, the case date, the properties and the extensions.
     */
    public static String xiidm(Network network) {
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        NetworkSerDe.write(network, os);
        return os.toString(StandardCharsets.UTF_8);
    }

    /**
     * The target values of the plan that the SSH export of the network does not give after the apply.
     * The comparison is that of {@link com.powsybl.cgmes.conversion.CgmesDifferenceImport#plan}.
     */
    public static List<String> mismatches(Network network, CgmesDifferencePlan plan) {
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
     * A report node that throws at the fix of the boundary lines, after the update of all the equipment.
     */
    public static ReportNode failingReportNode(RuntimeException failure) {
        ReportNodeAdder adder = mock(ReportNodeAdder.class, RETURNS_SELF);
        when(adder.withMessageTemplate("core.cgmes.conversion.fixingBoundaryLinesIssues")).thenThrow(failure);
        when(adder.add()).thenReturn(ReportNode.NO_OP);
        ReportNode reportNode = spy(new ReportNodeNoOp());
        doReturn(adder).when(reportNode).newReportNode();
        return reportNode;
    }

    /**
     * The reference from a regulating conducting equipment of the EQ to its regulating control: group 3 is the id of the control.
     */
    private static Pattern regulatingControlReference(String holderId) {
        return Pattern.compile("(<cim:(\\w+) rdf:ID=\"_?" + Pattern.quote(holderId)
            + "\">.*?<cim:RegulatingCondEq.RegulatingControl rdf:resource=\"#_?)([^\"]+)(\".*?</cim:\\2>)", Pattern.DOTALL);
    }
}
