/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.model.statement;

import com.powsybl.cgmes.model.CgmesModelException;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The objects of statements made by any tool: {@link CgmesObject#fromStatements}.
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
class CgmesObjectFromStatementsTest {

    private static final String CIM = "http://iec.ch/TC57/CIM100#";

    private static final CgmesObject SYNCHRONOUS_MACHINE = CgmesObject.builder("SynchronousMachine", "gen1")
        .literal("RotatingMachine.p", "-90")
        .resource("SynchronousMachine.operatingMode", CIM + "SynchronousMachineOperatingMode.generator")
        .build();

    private static final CgmesObject TERMINAL = CgmesObject.builder("Terminal", "t1").literal("ACDCTerminal.connected", "true").build();

    @Test
    void fromStatementsIsTheInverseOfStatements() {
        List<CgmesStatement> statements = new ArrayList<>(SYNCHRONOUS_MACHINE.statements());
        statements.addAll(TERMINAL.statements());
        assertEquals(List.of(SYNCHRONOUS_MACHINE, TERMINAL), CgmesObject.fromStatements(statements));
    }

    // A property in the eu namespace keeps its namespace
    @Test
    void fromStatementsKeepsTheNamespace() {
        String eu = "http://iec.ch/TC57/CIM100-European#";
        CgmesObject limitType = CgmesObject.builder("OperationalLimitType", "olt1")
            .resource(eu, "OperationalLimitType.kind", eu + "LimitKind.tatl")
            .build();
        List<CgmesObject> objects = CgmesObject.fromStatements(limitType.statements());
        assertEquals(List.of(limitType), objects);
        assertEquals(eu, objects.get(0).properties().get(0).namespace());
    }

    @Test
    void objectsAreInTheOrderOfTheFirstStatementOfEachSubject() {
        List<CgmesStatement> statements = List.of(
            new CgmesStatement("gen1", "RotatingMachine.p", "-90", false),
            new CgmesStatement("t1", CgmesStatement.TYPE, "Terminal", true),
            new CgmesStatement("gen1", CgmesStatement.TYPE, "SynchronousMachine", true),
            new CgmesStatement("t1", "ACDCTerminal.connected", "true", false),
            new CgmesStatement("gen1", "SynchronousMachine.operatingMode", CIM + "SynchronousMachineOperatingMode.generator", true));
        assertEquals(List.of(SYNCHRONOUS_MACHINE, TERMINAL), CgmesObject.fromStatements(statements));
    }

    @Test
    void subjectWithoutClassFails() {
        List<CgmesStatement> statements = List.of(new CgmesStatement("gen1", "RotatingMachine.p", "-90", false));
        CgmesModelException e = assertThrows(CgmesModelException.class, () -> CgmesObject.fromStatements(statements));
        assertEquals("The object gen1 has no class: no rdf:type statement", e.getMessage());
    }

    @Test
    void subjectWithTwoClassesFails() {
        List<CgmesStatement> statements = List.of(
            new CgmesStatement("gen1", CgmesStatement.TYPE, "SynchronousMachine", true),
            new CgmesStatement("gen1", CgmesStatement.TYPE, "AsynchronousMachine", true));
        CgmesModelException e = assertThrows(CgmesModelException.class, () -> CgmesObject.fromStatements(statements));
        assertEquals("The object gen1 has more than one class: SynchronousMachine, AsynchronousMachine", e.getMessage());
    }

    @Test
    void sameClassTwiceIsOneClass() {
        List<CgmesStatement> statements = new ArrayList<>(TERMINAL.statements());
        statements.add(new CgmesStatement("t1", CgmesStatement.TYPE, "Terminal", true));
        assertEquals(List.of(TERMINAL), CgmesObject.fromStatements(statements));
    }
}
