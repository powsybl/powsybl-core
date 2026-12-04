/**
 * Copyright (c) 2017-2018, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.loadflow.validation.io;

import com.powsybl.commons.io.table.CsvTableFormatterFactory;
import com.powsybl.commons.io.table.TableFormatterConfig;
import com.powsybl.loadflow.validation.ValidationType;
import com.powsybl.loadflow.validation.data.*;
import com.powsybl.loadflow.validation.util.TwtTestData;

import java.io.Writer;
import java.util.Locale;

/**
 *
 * @author Massimo Ferraro {@literal <massimo.ferraro@techrain.it>}
 */
class ValidationFormatterCsvMultilineWriterTest extends AbstractValidationFormatterWriterTest {

    @Override
    protected String getFlowsContent() {
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.FLOWS + " check",
                           String.join(";", "id", "characteristic", "value"),
                           String.join(";", branchId, AbstractValidationFormatterWriter.NETWORK_P1, String.format(Locale.getDefault(), "%g", p1)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.EXPECTED_P1, String.format(Locale.getDefault(), "%g", p1Calc)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.NETWORK_Q1, String.format(Locale.getDefault(), "%g", q1)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.EXPECTED_Q1, String.format(Locale.getDefault(), "%g", q1Calc)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.NETWORK_P2, String.format(Locale.getDefault(), "%g", p2)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.EXPECTED_P2, String.format(Locale.getDefault(), "%g", p2Calc)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.NETWORK_Q2, String.format(Locale.getDefault(), "%g", q2)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.EXPECTED_Q2, String.format(Locale.getDefault(), "%g", q2Calc)));
    }

    @Override
    protected String getFlowsVerboseContent() {
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.FLOWS + " check",
                           String.join(";", "id", "characteristic", "value"),
                           String.join(";", branchId, AbstractValidationFormatterWriter.NETWORK_P1, String.format(Locale.getDefault(), "%g", p1)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.EXPECTED_P1, String.format(Locale.getDefault(), "%g", p1Calc)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.NETWORK_Q1, String.format(Locale.getDefault(), "%g", q1)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.EXPECTED_Q1, String.format(Locale.getDefault(), "%g", q1Calc)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.NETWORK_P2, String.format(Locale.getDefault(), "%g", p2)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.EXPECTED_P2, String.format(Locale.getDefault(), "%g", p2Calc)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.NETWORK_Q2, String.format(Locale.getDefault(), "%g", q2)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.EXPECTED_Q2, String.format(Locale.getDefault(), "%g", q2Calc)),
                           String.join(";", branchId, "r", String.format(Locale.getDefault(), "%g", r)),
                           String.join(";", branchId, "x", String.format(Locale.getDefault(), "%g", x)),
                           String.join(";", branchId, "g1", String.format(Locale.getDefault(), "%g", g1)),
                           String.join(";", branchId, "g2", String.format(Locale.getDefault(), "%g", g2)),
                           String.join(";", branchId, "b1", String.format(Locale.getDefault(), "%g", b1)),
                           String.join(";", branchId, "b2", String.format(Locale.getDefault(), "%g", b2)),
                           String.join(";", branchId, "rho1", String.format(Locale.getDefault(), "%g", rho1)),
                           String.join(";", branchId, "rho2", String.format(Locale.getDefault(), "%g", rho2)),
                           String.join(";", branchId, "alpha1", String.format(Locale.getDefault(), "%g", alpha1)),
                           String.join(";", branchId, "alpha2", String.format(Locale.getDefault(), "%g", alpha2)),
                           String.join(";", branchId, "u1", String.format(Locale.getDefault(), "%g", u1)),
                           String.join(";", branchId, "u2", String.format(Locale.getDefault(), "%g", u2)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.THETA1, String.format(Locale.getDefault(), "%g", theta1)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.THETA2, String.format(Locale.getDefault(), "%g", theta2)),
                           String.join(";", branchId, "z", String.format(Locale.getDefault(), "%g", z)),
                           String.join(";", branchId, "y", String.format(Locale.getDefault(), "%g", y)),
                           String.join(";", branchId, "ksi", String.format(Locale.getDefault(), "%g", ksi)),
                           String.join(";", branchId, "phaseAngleClock", String.format(Locale.getDefault(), "%d", phaseAngleClock)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.CONNECTED + "1", Boolean.toString(connected1)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.CONNECTED + "2", Boolean.toString(connected2)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.MAIN_COMPONENT + "1", Boolean.toString(mainComponent1)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.MAIN_COMPONENT + "2", Boolean.toString(mainComponent2)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.VALIDATION, AbstractValidationFormatterWriter.SUCCESS));
    }

    @Override
    protected String getFlowsCompareContent() {
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.FLOWS + " check",
                           String.join(";", "id", "characteristic", "value", "value" + AbstractValidationFormatterWriter.POST_COMPUTATION_SUFFIX),
                           String.join(";", branchId, AbstractValidationFormatterWriter.NETWORK_P1,
                               String.format(Locale.getDefault(), "%g", p1), String.format(Locale.getDefault(), "%g", p1)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.EXPECTED_P1,
                               String.format(Locale.getDefault(), "%g", p1Calc), String.format(Locale.getDefault(), "%g", p1Calc)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.NETWORK_Q1,
                               String.format(Locale.getDefault(), "%g", q1), String.format(Locale.getDefault(), "%g", q1)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.EXPECTED_Q1,
                               String.format(Locale.getDefault(), "%g", q1Calc), String.format(Locale.getDefault(), "%g", q1Calc)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.NETWORK_P2,
                               String.format(Locale.getDefault(), "%g", p2), String.format(Locale.getDefault(), "%g", p2)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.EXPECTED_P2,
                               String.format(Locale.getDefault(), "%g", p2Calc), String.format(Locale.getDefault(), "%g", p2Calc)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.NETWORK_Q2,
                               String.format(Locale.getDefault(), "%g", q2), String.format(Locale.getDefault(), "%g", q2)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.EXPECTED_Q2,
                               String.format(Locale.getDefault(), "%g", q2Calc), String.format(Locale.getDefault(), "%g", q2Calc)));
    }

    @Override
    protected String getFlowsCompareDifferentIdsContent() {
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.FLOWS + " check",
                           String.join(";", "id", "characteristic", "value", "value" + AbstractValidationFormatterWriter.POST_COMPUTATION_SUFFIX),
                           String.join(";", otherBranchId, AbstractValidationFormatterWriter.NETWORK_P1, "", String.format(Locale.getDefault(), "%g", p1)),
                           String.join(";", otherBranchId, AbstractValidationFormatterWriter.EXPECTED_P1, "", String.format(Locale.getDefault(), "%g", p1Calc)),
                           String.join(";", otherBranchId, AbstractValidationFormatterWriter.NETWORK_Q1, "", String.format(Locale.getDefault(), "%g", q1)),
                           String.join(";", otherBranchId, AbstractValidationFormatterWriter.EXPECTED_Q1, "", String.format(Locale.getDefault(), "%g", q1Calc)),
                           String.join(";", otherBranchId, AbstractValidationFormatterWriter.NETWORK_P2, "", String.format(Locale.getDefault(), "%g", p2)),
                           String.join(";", otherBranchId, AbstractValidationFormatterWriter.EXPECTED_P2, "", String.format(Locale.getDefault(), "%g", p2Calc)),
                           String.join(";", otherBranchId, AbstractValidationFormatterWriter.NETWORK_Q2, "", String.format(Locale.getDefault(), "%g", q2)),
                           String.join(";", otherBranchId, AbstractValidationFormatterWriter.EXPECTED_Q2, "", String.format(Locale.getDefault(), "%g", q2Calc)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.NETWORK_P1, String.format(Locale.getDefault(), "%g", p1), ""),
                           String.join(";", branchId, AbstractValidationFormatterWriter.EXPECTED_P1, String.format(Locale.getDefault(), "%g", p1Calc), ""),
                           String.join(";", branchId, AbstractValidationFormatterWriter.NETWORK_Q1, String.format(Locale.getDefault(), "%g", q1), ""),
                           String.join(";", branchId, AbstractValidationFormatterWriter.EXPECTED_Q1, String.format(Locale.getDefault(), "%g", q1Calc), ""),
                           String.join(";", branchId, AbstractValidationFormatterWriter.NETWORK_P2, String.format(Locale.getDefault(), "%g", p2), ""),
                           String.join(";", branchId, AbstractValidationFormatterWriter.EXPECTED_P2, String.format(Locale.getDefault(), "%g", p2Calc), ""),
                           String.join(";", branchId, AbstractValidationFormatterWriter.NETWORK_Q2, String.format(Locale.getDefault(), "%g", q2), ""),
                           String.join(";", branchId, AbstractValidationFormatterWriter.EXPECTED_Q2, String.format(Locale.getDefault(), "%g", q2Calc), ""));
    }

    @Override
    protected String getFlowsCompareVerboseContent() {
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.FLOWS + " check",
                           String.join(";", "id", "characteristic", "value", "value" + AbstractValidationFormatterWriter.POST_COMPUTATION_SUFFIX),
                           String.join(";", branchId, AbstractValidationFormatterWriter.NETWORK_P1,
                               String.format(Locale.getDefault(), "%g", p1), String.format(Locale.getDefault(), "%g", p1)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.EXPECTED_P1,
                               String.format(Locale.getDefault(), "%g", p1Calc), String.format(Locale.getDefault(), "%g", p1Calc)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.NETWORK_Q1,
                               String.format(Locale.getDefault(), "%g", q1), String.format(Locale.getDefault(), "%g", q1)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.EXPECTED_Q1,
                               String.format(Locale.getDefault(), "%g", q1Calc), String.format(Locale.getDefault(), "%g", q1Calc)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.NETWORK_P2,
                               String.format(Locale.getDefault(), "%g", p2), String.format(Locale.getDefault(), "%g", p2)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.EXPECTED_P2,
                               String.format(Locale.getDefault(), "%g", p2Calc), String.format(Locale.getDefault(), "%g", p2Calc)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.NETWORK_Q2,
                               String.format(Locale.getDefault(), "%g", q2), String.format(Locale.getDefault(), "%g", q2)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.EXPECTED_Q2,
                               String.format(Locale.getDefault(), "%g", q2Calc), String.format(Locale.getDefault(), "%g", q2Calc)),
                           String.join(";", branchId, "r", String.format(Locale.getDefault(), "%g", r), String.format(Locale.getDefault(), "%g", r)),
                           String.join(";", branchId, "x", String.format(Locale.getDefault(), "%g", x), String.format(Locale.getDefault(), "%g", x)),
                           String.join(";", branchId, "g1", String.format(Locale.getDefault(), "%g", g1), String.format(Locale.getDefault(), "%g", g1)),
                           String.join(";", branchId, "g2", String.format(Locale.getDefault(), "%g", g2), String.format(Locale.getDefault(), "%g", g2)),
                           String.join(";", branchId, "b1", String.format(Locale.getDefault(), "%g", b1), String.format(Locale.getDefault(), "%g", b1)),
                           String.join(";", branchId, "b2", String.format(Locale.getDefault(), "%g", b2), String.format(Locale.getDefault(), "%g", b2)),
                           String.join(";", branchId, "rho1", String.format(Locale.getDefault(), "%g", rho1), String.format(Locale.getDefault(), "%g", rho1)),
                           String.join(";", branchId, "rho2", String.format(Locale.getDefault(), "%g", rho2), String.format(Locale.getDefault(), "%g", rho2)),
                           String.join(";", branchId, "alpha1", String.format(Locale.getDefault(), "%g", alpha1), String.format(Locale.getDefault(), "%g", alpha1)),
                           String.join(";", branchId, "alpha2", String.format(Locale.getDefault(), "%g", alpha2), String.format(Locale.getDefault(), "%g", alpha2)),
                           String.join(";", branchId, "u1", String.format(Locale.getDefault(), "%g", u1), String.format(Locale.getDefault(), "%g", u1)),
                           String.join(";", branchId, "u2", String.format(Locale.getDefault(), "%g", u2), String.format(Locale.getDefault(), "%g", u2)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.THETA1, String.format(Locale.getDefault(), "%g", theta1), String.format(Locale.getDefault(), "%g", theta1)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.THETA2, String.format(Locale.getDefault(), "%g", theta2), String.format(Locale.getDefault(), "%g", theta2)),
                           String.join(";", branchId, "z", String.format(Locale.getDefault(), "%g", z), String.format(Locale.getDefault(), "%g", z)),
                           String.join(";", branchId, "y", String.format(Locale.getDefault(), "%g", y), String.format(Locale.getDefault(), "%g", y)),
                           String.join(";", branchId, "ksi", String.format(Locale.getDefault(), "%g", ksi), String.format(Locale.getDefault(), "%g", ksi)),
                           String.join(";", branchId, "phaseAngleClock", String.format(Locale.getDefault(), "%d", phaseAngleClock), String.format(Locale.getDefault(), "%d", phaseAngleClock)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.CONNECTED + "1", Boolean.toString(connected1), Boolean.toString(connected1)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.CONNECTED + "2", Boolean.toString(connected2), Boolean.toString(connected2)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.MAIN_COMPONENT + "1", Boolean.toString(mainComponent1), Boolean.toString(mainComponent1)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.MAIN_COMPONENT + "2", Boolean.toString(mainComponent2), Boolean.toString(mainComponent2)),
                           String.join(";", branchId, AbstractValidationFormatterWriter.VALIDATION, AbstractValidationFormatterWriter.SUCCESS, AbstractValidationFormatterWriter.SUCCESS));
    }

    @Override
    protected String getFlowsCompareDifferentIdsVerboseContent() {
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.FLOWS + " check",
                           String.join(";", "id", "characteristic", "value", "value" + AbstractValidationFormatterWriter.POST_COMPUTATION_SUFFIX),
                           String.join(";", otherBranchId, AbstractValidationFormatterWriter.NETWORK_P1, "", String.format(Locale.getDefault(), "%g", p1)),
                           String.join(";", otherBranchId, AbstractValidationFormatterWriter.EXPECTED_P1, "", String.format(Locale.getDefault(), "%g", p1Calc)),
                           String.join(";", otherBranchId, AbstractValidationFormatterWriter.NETWORK_Q1, "", String.format(Locale.getDefault(), "%g", q1)),
                           String.join(";", otherBranchId, AbstractValidationFormatterWriter.EXPECTED_Q1, "", String.format(Locale.getDefault(), "%g", q1Calc)),
                           String.join(";", otherBranchId, AbstractValidationFormatterWriter.NETWORK_P2, "", String.format(Locale.getDefault(), "%g", p2)),
                           String.join(";", otherBranchId, AbstractValidationFormatterWriter.EXPECTED_P2, "", String.format(Locale.getDefault(), "%g", p2Calc)),
                           String.join(";", otherBranchId, AbstractValidationFormatterWriter.NETWORK_Q2, "", String.format(Locale.getDefault(), "%g", q2)),
                           String.join(";", otherBranchId, AbstractValidationFormatterWriter.EXPECTED_Q2, "", String.format(Locale.getDefault(), "%g", q2Calc)),
                           String.join(";", otherBranchId, "r", "", String.format(Locale.getDefault(), "%g", r)),
                           String.join(";", otherBranchId, "x", "", String.format(Locale.getDefault(), "%g", x)),
                           String.join(";", otherBranchId, "g1", "", String.format(Locale.getDefault(), "%g", g1)),
                           String.join(";", otherBranchId, "g2", "", String.format(Locale.getDefault(), "%g", g2)),
                           String.join(";", otherBranchId, "b1", "", String.format(Locale.getDefault(), "%g", b1)),
                           String.join(";", otherBranchId, "b2", "", String.format(Locale.getDefault(), "%g", b2)),
                           String.join(";", otherBranchId, "rho1", "", String.format(Locale.getDefault(), "%g", rho1)),
                           String.join(";", otherBranchId, "rho2", "", String.format(Locale.getDefault(), "%g", rho2)),
                           String.join(";", otherBranchId, "alpha1", "", String.format(Locale.getDefault(), "%g", alpha1)),
                           String.join(";", otherBranchId, "alpha2", "", String.format(Locale.getDefault(), "%g", alpha2)),
                           String.join(";", otherBranchId, "u1", "", String.format(Locale.getDefault(), "%g", u1)),
                           String.join(";", otherBranchId, "u2", "", String.format(Locale.getDefault(), "%g", u2)),
                           String.join(";", otherBranchId, AbstractValidationFormatterWriter.THETA1, "", String.format(Locale.getDefault(), "%g", theta1)),
                           String.join(";", otherBranchId, AbstractValidationFormatterWriter.THETA2, "", String.format(Locale.getDefault(), "%g", theta2)),
                           String.join(";", otherBranchId, "z", "", String.format(Locale.getDefault(), "%g", z)),
                           String.join(";", otherBranchId, "y", "", String.format(Locale.getDefault(), "%g", y)),
                           String.join(";", otherBranchId, "ksi", "", String.format(Locale.getDefault(), "%g", ksi)),
                           String.join(";", otherBranchId, "phaseAngleClock", "", String.format(Locale.getDefault(), "%d", phaseAngleClock)),
                           String.join(";", otherBranchId, AbstractValidationFormatterWriter.CONNECTED + "1", "", Boolean.toString(connected1)),
                           String.join(";", otherBranchId, AbstractValidationFormatterWriter.CONNECTED + "2", "", Boolean.toString(connected2)),
                           String.join(";", otherBranchId, AbstractValidationFormatterWriter.MAIN_COMPONENT + "1", "", Boolean.toString(mainComponent1)),
                           String.join(";", otherBranchId, AbstractValidationFormatterWriter.MAIN_COMPONENT + "2", "", Boolean.toString(mainComponent2)),
                           String.join(";", otherBranchId, AbstractValidationFormatterWriter.VALIDATION, "", AbstractValidationFormatterWriter.SUCCESS),
                           String.join(";", branchId, AbstractValidationFormatterWriter.NETWORK_P1, String.format(Locale.getDefault(), "%g", p1), ""),
                           String.join(";", branchId, AbstractValidationFormatterWriter.EXPECTED_P1, String.format(Locale.getDefault(), "%g", p1Calc), ""),
                           String.join(";", branchId, AbstractValidationFormatterWriter.NETWORK_Q1, String.format(Locale.getDefault(), "%g", q1), ""),
                           String.join(";", branchId, AbstractValidationFormatterWriter.EXPECTED_Q1, String.format(Locale.getDefault(), "%g", q1Calc), ""),
                           String.join(";", branchId, AbstractValidationFormatterWriter.NETWORK_P2, String.format(Locale.getDefault(), "%g", p2), ""),
                           String.join(";", branchId, AbstractValidationFormatterWriter.EXPECTED_P2, String.format(Locale.getDefault(), "%g", p2Calc), ""),
                           String.join(";", branchId, AbstractValidationFormatterWriter.NETWORK_Q2, String.format(Locale.getDefault(), "%g", q2), ""),
                           String.join(";", branchId, AbstractValidationFormatterWriter.EXPECTED_Q2, String.format(Locale.getDefault(), "%g", q2Calc), ""),
                           String.join(";", branchId, "r", String.format(Locale.getDefault(), "%g", r), ""),
                           String.join(";", branchId, "x", String.format(Locale.getDefault(), "%g", x), ""),
                           String.join(";", branchId, "g1", String.format(Locale.getDefault(), "%g", g1), ""),
                           String.join(";", branchId, "g2", String.format(Locale.getDefault(), "%g", g2), ""),
                           String.join(";", branchId, "b1", String.format(Locale.getDefault(), "%g", b1), ""),
                           String.join(";", branchId, "b2", String.format(Locale.getDefault(), "%g", b2), ""),
                           String.join(";", branchId, "rho1", String.format(Locale.getDefault(), "%g", rho1), ""),
                           String.join(";", branchId, "rho2", String.format(Locale.getDefault(), "%g", rho2), ""),
                           String.join(";", branchId, "alpha1", String.format(Locale.getDefault(), "%g", alpha1), ""),
                           String.join(";", branchId, "alpha2", String.format(Locale.getDefault(), "%g", alpha2), ""),
                           String.join(";", branchId, "u1", String.format(Locale.getDefault(), "%g", u1), ""),
                           String.join(";", branchId, "u2", String.format(Locale.getDefault(), "%g", u2), ""),
                           String.join(";", branchId, AbstractValidationFormatterWriter.THETA1, String.format(Locale.getDefault(), "%g", theta1), ""),
                           String.join(";", branchId, AbstractValidationFormatterWriter.THETA2, String.format(Locale.getDefault(), "%g", theta2), ""),
                           String.join(";", branchId, "z", String.format(Locale.getDefault(), "%g", z), ""),
                           String.join(";", branchId, "y", String.format(Locale.getDefault(), "%g", y), ""),
                           String.join(";", branchId, "ksi", String.format(Locale.getDefault(), "%g", ksi), ""),
                           String.join(";", branchId, "phaseAngleClock", String.format(Locale.getDefault(), "%d", phaseAngleClock), ""),
                           String.join(";", branchId, AbstractValidationFormatterWriter.CONNECTED + "1", Boolean.toString(connected1), ""),
                           String.join(";", branchId, AbstractValidationFormatterWriter.CONNECTED + "2", Boolean.toString(connected2), ""),
                           String.join(";", branchId, AbstractValidationFormatterWriter.MAIN_COMPONENT + "1", Boolean.toString(mainComponent1), ""),
                           String.join(";", branchId, AbstractValidationFormatterWriter.MAIN_COMPONENT + "2", Boolean.toString(mainComponent2), ""),
                           String.join(";", branchId, AbstractValidationFormatterWriter.VALIDATION, AbstractValidationFormatterWriter.SUCCESS, ""));
    }

    @Override
    protected ValidationWriter getFlowsValidationFormatterCsvWriter(TableFormatterConfig config, Writer writer, boolean verbose, boolean compareResults) {
        return new ValidationFormatterCsvMultilineWriter("test", CsvTableFormatterFactory.class, config, writer, verbose, ValidationType.FLOWS, compareResults);
    }

    @Override
    protected String getGeneratorsContent() {
        GeneratorData genData = generatorData(GENERATOR_ID);
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.GENERATORS + " check",
                           String.join(";", "id", "characteristic", "value"),
                           String.join(";", genData.generatorId(), "p", format(-genData.p())),
                           String.join(";", genData.generatorId(), "q", format(-genData.q())),
                           String.join(";", genData.generatorId(), "v", format(genData.v())),
                           String.join(";", genData.generatorId(), "targetP", format(genData.targetP())),
                           String.join(";", genData.generatorId(), "targetQ", format(genData.targetQ())),
                           String.join(";", genData.generatorId(), "targetV", format(genData.targetV())),
                           String.join(";", genData.generatorId(), "expectedP", format(genData.expectedP())));
    }

    @Override
    protected String getGeneratorsVerboseContent() {
        GeneratorData genData = generatorData(GENERATOR_ID);
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.GENERATORS + " check",
                           String.join(";", "id", "characteristic", "value"),
                           String.join(";", genData.generatorId(), "p", format(-genData.p())),
                           String.join(";", genData.generatorId(), "q", format(-genData.q())),
                           String.join(";", genData.generatorId(), "v", format(genData.v())),
                           String.join(";", genData.generatorId(), "targetP", format(genData.targetP())),
                           String.join(";", genData.generatorId(), "targetQ", format(genData.targetQ())),
                           String.join(";", genData.generatorId(), "targetV", format(genData.targetV())),
                           String.join(";", genData.generatorId(), "expectedP", format(genData.expectedP())),
                           String.join(";", genData.generatorId(), AbstractValidationFormatterWriter.CONNECTED, Boolean.toString(genData.connected())),
                           String.join(";", genData.generatorId(), "regulationMode", genData.regulationMode()),
                           String.join(";", genData.generatorId(), "regulating", Boolean.toString(genData.regulating())),
                           String.join(";", genData.generatorId(), "minP", format(genData.minP())),
                           String.join(";", genData.generatorId(), "maxP", format(genData.maxP())),
                           String.join(";", genData.generatorId(), "minQ", format(genData.minQ())),
                           String.join(";", genData.generatorId(), "maxQ", format(genData.maxQ())),
                           String.join(";", genData.generatorId(), AbstractValidationFormatterWriter.MAIN_COMPONENT, Boolean.toString(genData.mainComponent())),
                           String.join(";", genData.generatorId(), AbstractValidationFormatterWriter.VALIDATION, AbstractValidationFormatterWriter.SUCCESS));
    }

    @Override
    protected String getGeneratorsCompareContent() {
        GeneratorData genData = generatorData(GENERATOR_ID);
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.GENERATORS + " check",
                           String.join(";", "id", "characteristic", "value", "value" + AbstractValidationFormatterWriter.POST_COMPUTATION_SUFFIX),
                           String.join(";", genData.generatorId(), "p", format(-genData.p()), format(-genData.p())),
                           String.join(";", genData.generatorId(), "q", format(-genData.q()), format(-genData.q())),
                           String.join(";", genData.generatorId(), "v", format(genData.v()), format(genData.v())),
                           String.join(";", genData.generatorId(), "targetP", format(genData.targetP()), format(genData.targetP())),
                           String.join(";", genData.generatorId(), "targetQ", format(genData.targetQ()), format(genData.targetQ())),
                           String.join(";", genData.generatorId(), "targetV", format(genData.targetV()), format(genData.targetV())),
                           String.join(";", genData.generatorId(), "expectedP", format(genData.expectedP()), format(genData.expectedP())));
    }

    @Override
    protected String getGeneratorsCompareDifferentIdsContent() {
        GeneratorData genData = generatorData(GENERATOR_ID);
        GeneratorData otherGenData = generatorData(OTHER_GENERATOR_ID);
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.GENERATORS + " check",
                           String.join(";", "id", "characteristic", "value", "value" + AbstractValidationFormatterWriter.POST_COMPUTATION_SUFFIX),
                           String.join(";", otherGenData.generatorId(), "p", "", format(-otherGenData.p())),
                           String.join(";", otherGenData.generatorId(), "q", "", format(-otherGenData.q())),
                           String.join(";", otherGenData.generatorId(), "v", "", format(otherGenData.v())),
                           String.join(";", otherGenData.generatorId(), "targetP", "", format(otherGenData.targetP())),
                           String.join(";", otherGenData.generatorId(), "targetQ", "", format(otherGenData.targetQ())),
                           String.join(";", otherGenData.generatorId(), "targetV", "", format(otherGenData.targetV())),
                           String.join(";", otherGenData.generatorId(), "expectedP", "", format(otherGenData.expectedP())),
                           String.join(";", genData.generatorId(), "p", format(-genData.p()), ""),
                           String.join(";", genData.generatorId(), "q", format(-genData.q()), ""),
                           String.join(";", genData.generatorId(), "v", format(genData.v()), ""),
                           String.join(";", genData.generatorId(), "targetP", format(genData.targetP()), ""),
                           String.join(";", genData.generatorId(), "targetQ", format(genData.targetQ()), ""),
                           String.join(";", genData.generatorId(), "targetV", format(genData.targetV()), ""),
                           String.join(";", genData.generatorId(), "expectedP", format(genData.expectedP()), ""));
    }

    @Override
    protected String getGeneratorsCompareVerboseContent() {
        GeneratorData genData = generatorData(GENERATOR_ID);
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.GENERATORS + " check",
                           String.join(";", "id", "characteristic", "value", "value" + AbstractValidationFormatterWriter.POST_COMPUTATION_SUFFIX),
                           String.join(";", genData.generatorId(), "p", format(-genData.p()), format(-genData.p())),
                           String.join(";", genData.generatorId(), "q", format(-genData.q()), format(-genData.q())),
                           String.join(";", genData.generatorId(), "v", format(genData.v()), format(genData.v())),
                           String.join(";", genData.generatorId(), "targetP", format(genData.targetP()), format(genData.targetP())),
                           String.join(";", genData.generatorId(), "targetQ", format(genData.targetQ()), format(genData.targetQ())),
                           String.join(";", genData.generatorId(), "targetV", format(genData.targetV()), format(genData.targetV())),
                           String.join(";", genData.generatorId(), "expectedP", format(genData.expectedP()), format(genData.expectedP())),
                           String.join(";", genData.generatorId(), AbstractValidationFormatterWriter.CONNECTED, Boolean.toString(genData.connected()), Boolean.toString(genData.connected())),
                           String.join(";", genData.generatorId(), "regulationMode", genData.regulationMode(), genData.regulationMode()),
                           String.join(";", genData.generatorId(), "regulating", Boolean.toString(genData.regulating()), Boolean.toString(genData.regulating())),
                           String.join(";", genData.generatorId(), "minP", format(genData.minP()), format(genData.minP())),
                           String.join(";", genData.generatorId(), "maxP", format(genData.maxP()), format(genData.maxP())),
                           String.join(";", genData.generatorId(), "minQ", format(genData.minQ()), format(genData.minQ())),
                           String.join(";", genData.generatorId(), "maxQ", format(genData.maxQ()), format(genData.maxQ())),
                           String.join(";", genData.generatorId(), AbstractValidationFormatterWriter.MAIN_COMPONENT,
                                   Boolean.toString(genData.mainComponent()), Boolean.toString(genData.mainComponent())),
                           String.join(";", genData.generatorId(), AbstractValidationFormatterWriter.VALIDATION, AbstractValidationFormatterWriter.SUCCESS, AbstractValidationFormatterWriter.SUCCESS));
    }

    @Override
    protected String getGeneratorsCompareDifferentIdsVerboseContent() {
        GeneratorData genData = generatorData(GENERATOR_ID);
        GeneratorData otherGenData = generatorData(OTHER_GENERATOR_ID);
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.GENERATORS + " check",
                           String.join(";", "id", "characteristic", "value", "value" + AbstractValidationFormatterWriter.POST_COMPUTATION_SUFFIX),
                           String.join(";", otherGenData.generatorId(), "p", "", format(-otherGenData.p())),
                           String.join(";", otherGenData.generatorId(), "q", "", format(-otherGenData.q())),
                           String.join(";", otherGenData.generatorId(), "v", "", format(otherGenData.v())),
                           String.join(";", otherGenData.generatorId(), "targetP", "", format(otherGenData.targetP())),
                           String.join(";", otherGenData.generatorId(), "targetQ", "", format(otherGenData.targetQ())),
                           String.join(";", otherGenData.generatorId(), "targetV", "", format(otherGenData.targetV())),
                           String.join(";", otherGenData.generatorId(), "expectedP", "", format(otherGenData.expectedP())),
                           String.join(";", otherGenData.generatorId(), AbstractValidationFormatterWriter.CONNECTED, "", Boolean.toString(otherGenData.connected())),
                           String.join(";", otherGenData.generatorId(), "regulationMode", "", otherGenData.regulationMode()),
                           String.join(";", otherGenData.generatorId(), "regulating", "", Boolean.toString(otherGenData.regulating())),
                           String.join(";", otherGenData.generatorId(), "minP", "", format(otherGenData.minP())),
                           String.join(";", otherGenData.generatorId(), "maxP", "", format(otherGenData.maxP())),
                           String.join(";", otherGenData.generatorId(), "minQ", "", format(otherGenData.minQ())),
                           String.join(";", otherGenData.generatorId(), "maxQ", "", format(otherGenData.maxQ())),
                           String.join(";", otherGenData.generatorId(), AbstractValidationFormatterWriter.MAIN_COMPONENT, "", Boolean.toString(otherGenData.mainComponent())),
                           String.join(";", otherGenData.generatorId(), AbstractValidationFormatterWriter.VALIDATION, "", AbstractValidationFormatterWriter.SUCCESS),
                           String.join(";", genData.generatorId(), "p", format(-genData.p()), ""),
                           String.join(";", genData.generatorId(), "q", format(-genData.q()), ""),
                           String.join(";", genData.generatorId(), "v", format(genData.v()), ""),
                           String.join(";", genData.generatorId(), "targetP", format(genData.targetP()), ""),
                           String.join(";", genData.generatorId(), "targetQ", format(genData.targetQ()), ""),
                           String.join(";", genData.generatorId(), "targetV", format(genData.targetV()), ""),
                           String.join(";", genData.generatorId(), "expectedP", format(genData.expectedP()), ""),
                           String.join(";", genData.generatorId(), AbstractValidationFormatterWriter.CONNECTED, Boolean.toString(genData.connected()), ""),
                           String.join(";", genData.generatorId(), "regulationMode", genData.regulationMode(), ""),
                           String.join(";", genData.generatorId(), "regulating", Boolean.toString(genData.connected()), ""),
                           String.join(";", genData.generatorId(), "minP", format(genData.minP()), ""),
                           String.join(";", genData.generatorId(), "maxP", format(genData.maxP()), ""),
                           String.join(";", genData.generatorId(), "minQ", format(genData.minQ()), ""),
                           String.join(";", genData.generatorId(), "maxQ", format(genData.maxQ()), ""),
                           String.join(";", genData.generatorId(), AbstractValidationFormatterWriter.MAIN_COMPONENT, Boolean.toString(genData.mainComponent()), ""),
                           String.join(";", genData.generatorId(), AbstractValidationFormatterWriter.VALIDATION, AbstractValidationFormatterWriter.SUCCESS, ""));
    }

    @Override
    protected ValidationWriter getGeneratorsValidationFormatterCsvWriter(TableFormatterConfig config, Writer writer, boolean verbose, boolean compareResults) {
        return new ValidationFormatterCsvMultilineWriter("test", CsvTableFormatterFactory.class, config, writer, verbose, ValidationType.GENERATORS, compareResults);
    }

    @Override
    protected String getBusesContent() {
        BusData busData = busData(BUS_ID);
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.BUSES + " check",
                           String.join(";", "id", "characteristic", "value"),
                           String.join(";", busData.busId(), "incomingP", format(busData.incomingP())),
                           String.join(";", busData.busId(), "incomingQ", format(busData.incomingQ())),
                           String.join(";", busData.busId(), "loadP", format(busData.loadP())),
                           String.join(";", busData.busId(), "loadQ", format(busData.loadQ())));
    }

    @Override
    protected String getBusesVerboseContent() {
        BusData busData = busData(BUS_ID);
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.BUSES + " check",
                           String.join(";", "id", "characteristic", "value"),
                           String.join(";", busData.busId(), "incomingP", format(busData.incomingP())),
                           String.join(";", busData.busId(), "incomingQ", format(busData.incomingQ())),
                           String.join(";", busData.busId(), "loadP", format(busData.loadP())),
                           String.join(";", busData.busId(), "loadQ", format(busData.loadQ())),
                           String.join(";", busData.busId(), "genP", format(busData.genP())),
                           String.join(";", busData.busId(), "genQ", format(busData.genQ())),
                           String.join(";", busData.busId(), "batP", format(busData.batP())),
                           String.join(";", busData.busId(), "batQ", format(busData.batQ())),
                           String.join(";", busData.busId(), "shuntP", format(busData.shuntP())),
                           String.join(";", busData.busId(), "shuntQ", format(busData.shuntQ())),
                           String.join(";", busData.busId(), "svcP", format(busData.svcP())),
                           String.join(";", busData.busId(), "svcQ", format(busData.svcQ())),
                           String.join(";", busData.busId(), "vscCSP", format(busData.vscCSP())),
                           String.join(";", busData.busId(), "vscCSQ", format(busData.vscCSQ())),
                           String.join(";", busData.busId(), "lineP", format(busData.lineP())),
                           String.join(";", busData.busId(), "lineQ", format(busData.lineQ())),
                           String.join(";", busData.busId(), "boundaryLineP", format(busData.boundaryLineP())),
                           String.join(";", busData.busId(), "boundaryLineQ", format(busData.boundaryLineQ())),
                           String.join(";", busData.busId(), "twtP", format(busData.twtP())),
                           String.join(";", busData.busId(), "twtQ", format(busData.twtQ())),
                           String.join(";", busData.busId(), "tltP", format(busData.tltP())),
                           String.join(";", busData.busId(), "tltQ", format(busData.tltQ())),
                           String.join(";", busData.busId(), AbstractValidationFormatterWriter.MAIN_COMPONENT, Boolean.toString(busData.mainComponent())),
                           String.join(";", busData.busId(), AbstractValidationFormatterWriter.VALIDATION, AbstractValidationFormatterWriter.SUCCESS));
    }

    @Override
    protected String getBusesCompareContent() {
        BusData busData = busData(BUS_ID);
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.BUSES + " check",
                           String.join(";", "id", "characteristic", "value", "value" + AbstractValidationFormatterWriter.POST_COMPUTATION_SUFFIX),
                           String.join(";", busData.busId(), "incomingP", format(busData.incomingP()), format(busData.incomingP())),
                           String.join(";", busData.busId(), "incomingQ", format(busData.incomingQ()), format(busData.incomingQ())),
                           String.join(";", busData.busId(), "loadP", format(busData.loadP()), format(busData.loadP())),
                           String.join(";", busData.busId(), "loadQ", format(busData.loadQ()), format(busData.loadQ())));
    }

    @Override
    protected String getBusesCompareDifferentIdsContent() {
        BusData busData = busData(BUS_ID);
        BusData otherBusData = busData(OTHER_BUS_ID);
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.BUSES + " check",
                           String.join(";", "id", "characteristic", "value", "value" + AbstractValidationFormatterWriter.POST_COMPUTATION_SUFFIX),
                           String.join(";", otherBusData.busId(), "incomingP", "", format(otherBusData.incomingP())),
                           String.join(";", otherBusData.busId(), "incomingQ", "", format(otherBusData.incomingQ())),
                           String.join(";", otherBusData.busId(), "loadP", "", format(otherBusData.loadP())),
                           String.join(";", otherBusData.busId(), "loadQ", "", format(otherBusData.loadQ())),
                           String.join(";", busData.busId(), "incomingP", format(busData.incomingP()), ""),
                           String.join(";", busData.busId(), "incomingQ", format(busData.incomingQ()), ""),
                           String.join(";", busData.busId(), "loadP", format(busData.loadP()), ""),
                           String.join(";", busData.busId(), "loadQ", format(busData.loadQ()), ""));
    }

    @Override
    protected String getBusesCompareVerboseContent() {
        BusData busData = busData(BUS_ID);
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.BUSES + " check",
                           String.join(";", "id", "characteristic", "value", "value" + AbstractValidationFormatterWriter.POST_COMPUTATION_SUFFIX),
                           String.join(";", busData.busId(), "incomingP", format(busData.incomingP()), format(busData.incomingP())),
                           String.join(";", busData.busId(), "incomingQ", format(busData.incomingQ()), format(busData.incomingQ())),
                           String.join(";", busData.busId(), "loadP", format(busData.loadP()), format(busData.loadP())),
                           String.join(";", busData.busId(), "loadQ", format(busData.loadQ()), format(busData.loadQ())),
                           String.join(";", busData.busId(), "genP", format(busData.genP()), format(busData.genP())),
                           String.join(";", busData.busId(), "genQ", format(busData.genQ()), format(busData.genQ())),
                           String.join(";", busData.busId(), "batP", format(busData.batP()), format(busData.batP())),
                           String.join(";", busData.busId(), "batQ", format(busData.batQ()), format(busData.batQ())),
                           String.join(";", busData.busId(), "shuntP", format(busData.shuntP()), format(busData.shuntP())),
                           String.join(";", busData.busId(), "shuntQ", format(busData.shuntQ()), format(busData.shuntQ())),
                           String.join(";", busData.busId(), "svcP", format(busData.svcP()), format(busData.svcP())),
                           String.join(";", busData.busId(), "svcQ", format(busData.svcQ()), format(busData.svcQ())),
                           String.join(";", busData.busId(), "vscCSP", format(busData.vscCSP()), format(busData.vscCSP())),
                           String.join(";", busData.busId(), "vscCSQ", format(busData.vscCSQ()), format(busData.vscCSQ())),
                           String.join(";", busData.busId(), "lineP", format(busData.lineP()), format(busData.lineP())),
                           String.join(";", busData.busId(), "lineQ", format(busData.lineQ()), format(busData.lineQ())),
                           String.join(";", busData.busId(), "boundaryLineP", format(busData.boundaryLineP()), format(busData.boundaryLineP())),
                           String.join(";", busData.busId(), "boundaryLineQ", format(busData.boundaryLineQ()), format(busData.boundaryLineQ())),
                           String.join(";", busData.busId(), "twtP", format(busData.twtP()), format(busData.twtP())),
                           String.join(";", busData.busId(), "twtQ", format(busData.twtQ()), format(busData.twtQ())),
                           String.join(";", busData.busId(), "tltP", format(busData.tltP()), format(busData.tltP())),
                           String.join(";", busData.busId(), "tltQ", format(busData.tltQ()), format(busData.tltQ())),
                           String.join(";", busData.busId(), AbstractValidationFormatterWriter.MAIN_COMPONENT, Boolean.toString(busData.mainComponent()), Boolean.toString(busData.mainComponent())),
                           String.join(";", busData.busId(), AbstractValidationFormatterWriter.VALIDATION, AbstractValidationFormatterWriter.SUCCESS, AbstractValidationFormatterWriter.SUCCESS));
    }

    @Override
    protected String getBusesCompareDifferentIdsVerboseContent() {
        BusData busData = busData(BUS_ID);
        BusData otherBusData = busData(OTHER_BUS_ID);
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.BUSES + " check",
                           String.join(";", "id", "characteristic", "value", "value" + AbstractValidationFormatterWriter.POST_COMPUTATION_SUFFIX),
                           String.join(";", otherBusData.busId(), "incomingP", "", format(otherBusData.incomingP())),
                           String.join(";", otherBusData.busId(), "incomingQ", "", format(otherBusData.incomingQ())),
                           String.join(";", otherBusData.busId(), "loadP", "", format(otherBusData.loadP())),
                           String.join(";", otherBusData.busId(), "loadQ", "", format(otherBusData.loadQ())),
                           String.join(";", otherBusData.busId(), "genP", "", format(otherBusData.genP())),
                           String.join(";", otherBusData.busId(), "genQ", "", format(otherBusData.genQ())),
                           String.join(";", otherBusData.busId(), "batP", "", format(otherBusData.batP())),
                           String.join(";", otherBusData.busId(), "batQ", "", format(otherBusData.batQ())),
                           String.join(";", otherBusData.busId(), "shuntP", "", format(otherBusData.shuntP())),
                           String.join(";", otherBusData.busId(), "shuntQ", "", format(otherBusData.shuntQ())),
                           String.join(";", otherBusData.busId(), "svcP", "", format(otherBusData.svcP())),
                           String.join(";", otherBusData.busId(), "svcQ", "", format(otherBusData.svcQ())),
                           String.join(";", otherBusData.busId(), "vscCSP", "", format(otherBusData.vscCSP())),
                           String.join(";", otherBusData.busId(), "vscCSQ", "", format(otherBusData.vscCSQ())),
                           String.join(";", otherBusData.busId(), "lineP", "", format(otherBusData.lineP())),
                           String.join(";", otherBusData.busId(), "lineQ", "", format(otherBusData.lineQ())),
                           String.join(";", otherBusData.busId(), "boundaryLineP", "", format(otherBusData.boundaryLineP())),
                           String.join(";", otherBusData.busId(), "boundaryLineQ", "", format(otherBusData.boundaryLineQ())),
                           String.join(";", otherBusData.busId(), "twtP", "", format(otherBusData.twtP())),
                           String.join(";", otherBusData.busId(), "twtQ", "", format(otherBusData.twtQ())),
                           String.join(";", otherBusData.busId(), "tltP", "", format(otherBusData.tltP())),
                           String.join(";", otherBusData.busId(), "tltQ", "", format(otherBusData.tltQ())),
                           String.join(";", otherBusData.busId(), AbstractValidationFormatterWriter.MAIN_COMPONENT, "", Boolean.toString(otherBusData.mainComponent())),
                           String.join(";", otherBusData.busId(), AbstractValidationFormatterWriter.VALIDATION, "", AbstractValidationFormatterWriter.SUCCESS),
                           String.join(";", busData.busId(), "incomingP", format(busData.incomingP()), ""),
                           String.join(";", busData.busId(), "incomingQ", format(busData.incomingQ()), ""),
                           String.join(";", busData.busId(), "loadP", format(busData.loadP()), ""),
                           String.join(";", busData.busId(), "loadQ", format(busData.loadQ()), ""),
                           String.join(";", busData.busId(), "genP", format(busData.genP()), ""),
                           String.join(";", busData.busId(), "genQ", format(busData.genQ()), ""),
                           String.join(";", busData.busId(), "batP", format(busData.batP()), ""),
                           String.join(";", busData.busId(), "batQ", format(busData.batQ()), ""),
                           String.join(";", busData.busId(), "shuntP", format(busData.shuntP()), ""),
                           String.join(";", busData.busId(), "shuntQ", format(busData.shuntQ()), ""),
                           String.join(";", busData.busId(), "svcP", format(busData.svcP()), ""),
                           String.join(";", busData.busId(), "svcQ", format(busData.svcQ()), ""),
                           String.join(";", busData.busId(), "vscCSP", format(busData.vscCSP()), ""),
                           String.join(";", busData.busId(), "vscCSQ", format(busData.vscCSQ()), ""),
                           String.join(";", busData.busId(), "lineP", format(busData.lineP()), ""),
                           String.join(";", busData.busId(), "lineQ", format(busData.lineQ()), ""),
                           String.join(";", busData.busId(), "boundaryLineP", format(busData.boundaryLineP()), ""),
                           String.join(";", busData.busId(), "boundaryLineQ", format(busData.boundaryLineQ()), ""),
                           String.join(";", busData.busId(), "twtP", format(busData.twtP()), ""),
                           String.join(";", busData.busId(), "twtQ", format(busData.twtQ()), ""),
                           String.join(";", busData.busId(), "tltP", format(busData.tltP()), ""),
                           String.join(";", busData.busId(), "tltQ", format(busData.tltQ()), ""),
                           String.join(";", busData.busId(), AbstractValidationFormatterWriter.MAIN_COMPONENT, Boolean.toString(busData.mainComponent()), ""),
                           String.join(";", busData.busId(), AbstractValidationFormatterWriter.VALIDATION, AbstractValidationFormatterWriter.SUCCESS, ""));
    }

    @Override
    protected ValidationWriter getBusesValidationFormatterCsvWriter(TableFormatterConfig config, Writer writer, boolean verbose, boolean compareResults) {
        return new ValidationFormatterCsvMultilineWriter("test", CsvTableFormatterFactory.class, config, writer, verbose, ValidationType.BUSES, compareResults);
    }

    @Override
    protected String getSvcsContent() {
        SvcData svcData = svcData(SVC_ID);
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.SVCS + " check",
                           String.join(";", "id", "characteristic", "value"),
                           String.join(";", svcData.svcId(), "p", format(-svcData.p())),
                           String.join(";", svcData.svcId(), "q", format(-svcData.q())),
                           String.join(";", svcData.svcId(), "vControlled", format(svcData.vControlled())),
                           String.join(";", svcData.svcId(), "vController", format(svcData.vController())),
                           String.join(";", svcData.svcId(), AbstractValidationFormatterWriter.NOMINAL_V, format(svcData.nominalVcontroller())),
                           String.join(";", svcData.svcId(), "reactivePowerSetpoint", format(svcData.reactivePowerSetpoint())),
                           String.join(";", svcData.svcId(), "voltageSetpoint", format(svcData.voltageSetpoint())));
    }

    @Override
    protected String getSvcsVerboseContent() {
        SvcData svcData = svcData(SVC_ID);
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.SVCS + " check",
                           String.join(";", "id", "characteristic", "value"),
                           String.join(";", svcData.svcId(), "p", format(-svcData.p())),
                           String.join(";", svcData.svcId(), "q", format(-svcData.q())),
                           String.join(";", svcData.svcId(), "vControlled", format(svcData.vControlled())),
                           String.join(";", svcData.svcId(), "vController", format(svcData.vController())),
                           String.join(";", svcData.svcId(), AbstractValidationFormatterWriter.NOMINAL_V, format(svcData.nominalVcontroller())),
                           String.join(";", svcData.svcId(), "reactivePowerSetpoint", format(svcData.reactivePowerSetpoint())),
                           String.join(";", svcData.svcId(), "voltageSetpoint", format(svcData.voltageSetpoint())),
                           String.join(";", svcData.svcId(), AbstractValidationFormatterWriter.CONNECTED, Boolean.toString(svcData.connected())),
                           String.join(";", svcData.svcId(), "regulationMode", svcData.regulationMode().name()),
                           String.join(";", svcData.svcId(), "regulating", Boolean.toString(svcData.regulating())),
                           String.join(";", svcData.svcId(), "bMin", format(svcData.bMin())),
                           String.join(";", svcData.svcId(), "bMax", format(svcData.bMax())),
                           String.join(";", svcData.svcId(), AbstractValidationFormatterWriter.MAIN_COMPONENT, Boolean.toString(svcData.mainComponent())),
                           String.join(";", svcData.svcId(), AbstractValidationFormatterWriter.VALIDATION, AbstractValidationFormatterWriter.SUCCESS));
    }

    @Override
    protected String getSvcsCompareContent() {
        SvcData svcData = svcData(SVC_ID);
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.SVCS + " check",
                           String.join(";", "id", "characteristic", "value", "value" + AbstractValidationFormatterWriter.POST_COMPUTATION_SUFFIX),
                           String.join(";", svcData.svcId(), "p", format(-svcData.p()), format(-svcData.p())),
                           String.join(";", svcData.svcId(), "q", format(-svcData.q()), format(-svcData.q())),
                           String.join(";", svcData.svcId(), "vControlled", format(svcData.vControlled()), format(svcData.vControlled())),
                           String.join(";", svcData.svcId(), "vController", format(svcData.vController()), format(svcData.vController())),
                           String.join(";", svcData.svcId(), AbstractValidationFormatterWriter.NOMINAL_V, format(svcData.nominalVcontroller()), format(svcData.nominalVcontroller())),
                           String.join(";", svcData.svcId(), "reactivePowerSetpoint", format(svcData.reactivePowerSetpoint()), format(svcData.reactivePowerSetpoint())),
                           String.join(";", svcData.svcId(), "voltageSetpoint", format(svcData.voltageSetpoint()), format(svcData.voltageSetpoint())));
    }

    @Override
    protected String getSvcsCompareDifferentIdsContent() {
        SvcData svcData = svcData(SVC_ID);
        SvcData otherSvcData = svcData(OTHER_SVC_ID);
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.SVCS + " check",
                           String.join(";", "id", "characteristic", "value", "value" + AbstractValidationFormatterWriter.POST_COMPUTATION_SUFFIX),
                           String.join(";", otherSvcData.svcId(), "p", "", format(-otherSvcData.p())),
                           String.join(";", otherSvcData.svcId(), "q", "", format(-otherSvcData.q())),
                           String.join(";", otherSvcData.svcId(), "vControlled", "", format(otherSvcData.vControlled())),
                           String.join(";", otherSvcData.svcId(), "vController", "", format(otherSvcData.vController())),
                           String.join(";", otherSvcData.svcId(), AbstractValidationFormatterWriter.NOMINAL_V, "", format(otherSvcData.nominalVcontroller())),
                           String.join(";", otherSvcData.svcId(), "reactivePowerSetpoint", "", format(otherSvcData.reactivePowerSetpoint())),
                           String.join(";", otherSvcData.svcId(), "voltageSetpoint", "", format(otherSvcData.voltageSetpoint())),
                           String.join(";", svcData.svcId(), "p", format(-svcData.p()), ""),
                           String.join(";", svcData.svcId(), "q", format(-svcData.q()), ""),
                           String.join(";", svcData.svcId(), "vControlled", format(svcData.vControlled()), ""),
                           String.join(";", svcData.svcId(), "vController", format(svcData.vController()), ""),
                           String.join(";", svcData.svcId(), AbstractValidationFormatterWriter.NOMINAL_V, format(svcData.nominalVcontroller()), ""),
                           String.join(";", svcData.svcId(), "reactivePowerSetpoint", format(svcData.reactivePowerSetpoint()), ""),
                           String.join(";", svcData.svcId(), "voltageSetpoint", format(svcData.voltageSetpoint()), ""));
    }

    @Override
    protected String getSvcsCompareVerboseContent() {
        SvcData svcData = svcData(SVC_ID);
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.SVCS + " check",
                           String.join(";", "id", "characteristic", "value", "value" + AbstractValidationFormatterWriter.POST_COMPUTATION_SUFFIX),
                           String.join(";", svcData.svcId(), "p", format(-svcData.p()), format(-svcData.p())),
                           String.join(";", svcData.svcId(), "q", format(-svcData.q()), format(-svcData.q())),
                           String.join(";", svcData.svcId(), "vControlled", format(svcData.vControlled()), format(svcData.vControlled())),
                           String.join(";", svcData.svcId(), "vController", format(svcData.vController()), format(svcData.vController())),
                           String.join(";", svcData.svcId(), AbstractValidationFormatterWriter.NOMINAL_V,
                               format(svcData.nominalVcontroller()), format(svcData.nominalVcontroller())),
                           String.join(";", svcData.svcId(), "reactivePowerSetpoint",
                               format(svcData.reactivePowerSetpoint()), format(svcData.reactivePowerSetpoint())),
                           String.join(";", svcData.svcId(), "voltageSetpoint",
                               format(svcData.voltageSetpoint()), format(svcData.voltageSetpoint())),
                           String.join(";", svcData.svcId(), AbstractValidationFormatterWriter.CONNECTED, Boolean.toString(svcData.connected()), Boolean.toString(svcData.connected())),
                           String.join(";", svcData.svcId(), "regulationMode", svcData.regulationMode().name(), svcData.regulationMode().name()),
                           String.join(";", svcData.svcId(), "regulating", Boolean.toString(svcData.regulating()), Boolean.toString(svcData.regulating())),
                           String.join(";", svcData.svcId(), "bMin", format(svcData.bMin()), format(svcData.bMin())),
                           String.join(";", svcData.svcId(), "bMax", format(svcData.bMax()), format(svcData.bMax())),
                           String.join(";", svcData.svcId(), AbstractValidationFormatterWriter.MAIN_COMPONENT, Boolean.toString(svcData.mainComponent()), Boolean.toString(svcData.mainComponent())),
                           String.join(";", svcData.svcId(), AbstractValidationFormatterWriter.VALIDATION, AbstractValidationFormatterWriter.SUCCESS, AbstractValidationFormatterWriter.SUCCESS));
    }

    @Override
    protected String getSvcsCompareDifferentIdsVerboseContent() {
        SvcData svcData = svcData(SVC_ID);
        SvcData otherSvcData = svcData(OTHER_SVC_ID);
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.SVCS + " check",
                           String.join(";", "id", "characteristic", "value", "value" + AbstractValidationFormatterWriter.POST_COMPUTATION_SUFFIX),
                           String.join(";", otherSvcData.svcId(), "p", "", format(-otherSvcData.p())),
                           String.join(";", otherSvcData.svcId(), "q", "", format(-otherSvcData.q())),
                           String.join(";", otherSvcData.svcId(), "vControlled", "", format(otherSvcData.vControlled())),
                           String.join(";", otherSvcData.svcId(), "vController", "", format(otherSvcData.vController())),
                           String.join(";", otherSvcData.svcId(), AbstractValidationFormatterWriter.NOMINAL_V, "", format(otherSvcData.nominalVcontroller())),
                           String.join(";", otherSvcData.svcId(), "reactivePowerSetpoint", "", format(otherSvcData.reactivePowerSetpoint())),
                           String.join(";", otherSvcData.svcId(), "voltageSetpoint", "", format(otherSvcData.voltageSetpoint())),
                           String.join(";", otherSvcData.svcId(), AbstractValidationFormatterWriter.CONNECTED, "", Boolean.toString(otherSvcData.connected())),
                           String.join(";", otherSvcData.svcId(), "regulationMode", "", otherSvcData.regulationMode().name()),
                           String.join(";", otherSvcData.svcId(), "regulating", "", Boolean.toString(otherSvcData.regulating())),
                           String.join(";", otherSvcData.svcId(), "bMin", "", format(otherSvcData.bMin())),
                           String.join(";", otherSvcData.svcId(), "bMax", "", format(otherSvcData.bMax())),
                           String.join(";", otherSvcData.svcId(), AbstractValidationFormatterWriter.MAIN_COMPONENT, "", Boolean.toString(otherSvcData.mainComponent())),
                           String.join(";", otherSvcData.svcId(), AbstractValidationFormatterWriter.VALIDATION, "", AbstractValidationFormatterWriter.SUCCESS),
                           String.join(";", svcData.svcId(), "p", format(-otherSvcData.p()), ""),
                           String.join(";", svcData.svcId(), "q", format(-otherSvcData.q()), ""),
                           String.join(";", svcData.svcId(), "vControlled", format(svcData.vControlled()), ""),
                           String.join(";", svcData.svcId(), "vController", format(svcData.vController()), ""),
                           String.join(";", svcData.svcId(), AbstractValidationFormatterWriter.NOMINAL_V, format(svcData.nominalVcontroller()), ""),
                           String.join(";", svcData.svcId(), "reactivePowerSetpoint", format(svcData.reactivePowerSetpoint()), ""),
                           String.join(";", svcData.svcId(), "voltageSetpoint", format(svcData.voltageSetpoint()), ""),
                           String.join(";", svcData.svcId(), AbstractValidationFormatterWriter.CONNECTED, Boolean.toString(otherSvcData.connected()), ""),
                           String.join(";", svcData.svcId(), "regulationMode", otherSvcData.regulationMode().name(), ""),
                           String.join(";", svcData.svcId(), "regulating", Boolean.toString(otherSvcData.regulating()), ""),
                           String.join(";", svcData.svcId(), "bMin", format(svcData.bMin()), ""),
                           String.join(";", svcData.svcId(), "bMax", format(svcData.bMax()), ""),
                           String.join(";", svcData.svcId(), AbstractValidationFormatterWriter.MAIN_COMPONENT, Boolean.toString(svcData.mainComponent()), ""),
                           String.join(";", svcData.svcId(), AbstractValidationFormatterWriter.VALIDATION, AbstractValidationFormatterWriter.SUCCESS, ""));
    }

    @Override
    protected ValidationWriter getSvcsValidationFormatterCsvWriter(TableFormatterConfig config, Writer writer, boolean verbose, boolean compareResults) {
        return new ValidationFormatterCsvMultilineWriter("test", CsvTableFormatterFactory.class, config, writer, verbose, ValidationType.SVCS, compareResults);
    }

    @Override
    protected String getShuntsContent() {
        ShuntData shuntData = shuntData(SHUNT_ID);
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.SHUNTS + " check",
                           String.join(";", "id", "characteristic", "value"),
                           String.join(";", shuntData.shuntId(), "q", format(shuntData.q())),
                           String.join(";", shuntData.shuntId(), "expectedQ", format(shuntData.expectedQ())));
    }

    @Override
    protected String getShuntsVerboseContent() {
        ShuntData shuntData = shuntData(SHUNT_ID);
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.SHUNTS + " check",
                           String.join(";", "id", "characteristic", "value"),
                           String.join(";", shuntData.shuntId(), "q", format(shuntData.q())),
                           String.join(";", shuntData.shuntId(), "expectedQ", format(shuntData.expectedQ())),
                           String.join(";", shuntData.shuntId(), "p", format(shuntData.p())),
                           String.join(";", shuntData.shuntId(), "currentSectionCount", Integer.toString(shuntData.currentSectionCount())),
                           String.join(";", shuntData.shuntId(), "maximumSectionCount", Integer.toString(shuntData.maximumSectionCount())),
                           String.join(";", shuntData.shuntId(), "bPerSection", format(shuntData.bPerSection())),
                           String.join(";", shuntData.shuntId(), "v", format(shuntData.v())),
                           String.join(";", shuntData.shuntId(), AbstractValidationFormatterWriter.CONNECTED, Boolean.toString(shuntData.connected())),
                           String.join(";", shuntData.shuntId(), "qMax", format(shuntData.qMax())),
                           String.join(";", shuntData.shuntId(), AbstractValidationFormatterWriter.NOMINAL_V, format(shuntData.nominalV())),
                           String.join(";", shuntData.shuntId(), AbstractValidationFormatterWriter.MAIN_COMPONENT, Boolean.toString(shuntData.mainComponent())),
                           String.join(";", shuntData.shuntId(), AbstractValidationFormatterWriter.VALIDATION, AbstractValidationFormatterWriter.SUCCESS));
    }

    @Override
    protected String getShuntsCompareContent() {
        ShuntData shuntData = shuntData(SHUNT_ID);
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.SHUNTS + " check",
                           String.join(";", "id", "characteristic", "value", "value" + AbstractValidationFormatterWriter.POST_COMPUTATION_SUFFIX),
                           String.join(";", shuntData.shuntId(), "q", format(shuntData.q()), format(shuntData.q())),
                           String.join(";", shuntData.shuntId(), "expectedQ", format(shuntData.expectedQ()), format(shuntData.expectedQ())));
    }

    @Override
    protected String getShuntsCompareDifferentIdsContent() {
        ShuntData shuntData = shuntData(SHUNT_ID);
        ShuntData otherShuntData = shuntData(OTHER_SHUNT_ID);
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.SHUNTS + " check",
                           String.join(";", "id", "characteristic", "value", "value" + AbstractValidationFormatterWriter.POST_COMPUTATION_SUFFIX),
                           String.join(";", otherShuntData.shuntId(), "q", "", format(otherShuntData.q())),
                           String.join(";", otherShuntData.shuntId(), "expectedQ", "", format(otherShuntData.expectedQ())),
                           String.join(";", shuntData.shuntId(), "q", format(shuntData.q()), ""),
                           String.join(";", shuntData.shuntId(), "expectedQ", format(shuntData.expectedQ()), ""));
    }

    @Override
    protected String getShuntsCompareVerboseContent() {
        ShuntData shuntData = shuntData(SHUNT_ID);
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.SHUNTS + " check",
                           String.join(";", "id", "characteristic", "value", "value" + AbstractValidationFormatterWriter.POST_COMPUTATION_SUFFIX),
                           String.join(";", shuntData.shuntId(), "q", format(shuntData.q()), format(shuntData.q())),
                           String.join(";", shuntData.shuntId(), "expectedQ", format(shuntData.expectedQ()), format(shuntData.expectedQ())),
                           String.join(";", shuntData.shuntId(), "p", format(shuntData.p()), format(shuntData.p())),
                           String.join(";", shuntData.shuntId(), "currentSectionCount", Integer.toString(shuntData.currentSectionCount()), Integer.toString(shuntData.currentSectionCount())),
                           String.join(";", shuntData.shuntId(), "maximumSectionCount", Integer.toString(shuntData.maximumSectionCount()), Integer.toString(shuntData.maximumSectionCount())),
                           String.join(";", shuntData.shuntId(), "bPerSection", format(shuntData.bPerSection()), format(shuntData.bPerSection())),
                           String.join(";", shuntData.shuntId(), "v", format(shuntData.v()), format(shuntData.v())),
                           String.join(";", shuntData.shuntId(), AbstractValidationFormatterWriter.CONNECTED, Boolean.toString(shuntData.connected()), Boolean.toString(shuntData.connected())),
                           String.join(";", shuntData.shuntId(), "qMax", format(shuntData.qMax()), format(shuntData.qMax())),
                           String.join(";", shuntData.shuntId(), AbstractValidationFormatterWriter.NOMINAL_V, format(shuntData.nominalV()), format(shuntData.nominalV())),
                           String.join(";", shuntData.shuntId(), AbstractValidationFormatterWriter.MAIN_COMPONENT,
                                   Boolean.toString(shuntData.mainComponent()), Boolean.toString(shuntData.mainComponent())),
                           String.join(";", shuntData.shuntId(), AbstractValidationFormatterWriter.VALIDATION, AbstractValidationFormatterWriter.SUCCESS, AbstractValidationFormatterWriter.SUCCESS));
    }

    @Override
    protected String getShuntsCompareDifferentIdsVerboseContent() {
        ShuntData shuntData = shuntData(SHUNT_ID);
        ShuntData otherShuntIData = shuntData(OTHER_SHUNT_ID);
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.SHUNTS + " check",
                           String.join(";", "id", "characteristic", "value", "value" + AbstractValidationFormatterWriter.POST_COMPUTATION_SUFFIX),
                           String.join(";", otherShuntIData.shuntId(), "q", "", format(otherShuntIData.q())),
                           String.join(";", otherShuntIData.shuntId(), "expectedQ", "", format(otherShuntIData.expectedQ())),
                           String.join(";", otherShuntIData.shuntId(), "p", "", format(otherShuntIData.p())),
                           String.join(";", otherShuntIData.shuntId(), "currentSectionCount", "", Integer.toString(otherShuntIData.currentSectionCount())),
                           String.join(";", otherShuntIData.shuntId(), "maximumSectionCount", "", Integer.toString(otherShuntIData.maximumSectionCount())),
                           String.join(";", otherShuntIData.shuntId(), "bPerSection", "", format(otherShuntIData.bPerSection())),
                           String.join(";", otherShuntIData.shuntId(), "v", "", format(otherShuntIData.v())),
                           String.join(";", otherShuntIData.shuntId(), AbstractValidationFormatterWriter.CONNECTED, "", Boolean.toString(otherShuntIData.connected())),
                           String.join(";", otherShuntIData.shuntId(), "qMax", "", format(otherShuntIData.qMax())),
                           String.join(";", otherShuntIData.shuntId(), AbstractValidationFormatterWriter.NOMINAL_V, "", format(otherShuntIData.nominalV())),
                           String.join(";", otherShuntIData.shuntId(), AbstractValidationFormatterWriter.MAIN_COMPONENT, "", Boolean.toString(otherShuntIData.mainComponent())),
                           String.join(";", otherShuntIData.shuntId(), AbstractValidationFormatterWriter.VALIDATION, "", AbstractValidationFormatterWriter.SUCCESS),
                           String.join(";", shuntData.shuntId(), "q", format(shuntData.q()), ""),
                           String.join(";", shuntData.shuntId(), "expectedQ", format(shuntData.expectedQ()), ""),
                           String.join(";", shuntData.shuntId(), "p", format(shuntData.p()), ""),
                           String.join(";", shuntData.shuntId(), "currentSectionCount", Integer.toString(shuntData.currentSectionCount()), ""),
                           String.join(";", shuntData.shuntId(), "maximumSectionCount", Integer.toString(shuntData.maximumSectionCount()), ""),
                           String.join(";", shuntData.shuntId(), "bPerSection", format(shuntData.bPerSection()), ""),
                           String.join(";", shuntData.shuntId(), "v", format(shuntData.v()), ""),
                           String.join(";", shuntData.shuntId(), AbstractValidationFormatterWriter.CONNECTED, Boolean.toString(shuntData.connected()), ""),
                           String.join(";", shuntData.shuntId(), "qMax", format(shuntData.qMax()), ""),
                           String.join(";", shuntData.shuntId(), AbstractValidationFormatterWriter.NOMINAL_V, format(shuntData.nominalV()), ""),
                           String.join(";", shuntData.shuntId(), AbstractValidationFormatterWriter.MAIN_COMPONENT, Boolean.toString(shuntData.mainComponent()), ""),
                           String.join(";", shuntData.shuntId(), AbstractValidationFormatterWriter.VALIDATION, AbstractValidationFormatterWriter.SUCCESS, ""));
    }

    @Override
    protected ValidationWriter getShuntsValidationFormatterCsvWriter(TableFormatterConfig config, Writer writer, boolean verbose, boolean compareResults) {
        return new ValidationFormatterCsvMultilineWriter("test", CsvTableFormatterFactory.class, config, writer, verbose, ValidationType.SHUNTS, compareResults);
    }

    @Override
    protected String getTwtsContent() {
        TransformerData twtData = twtData(TWT_ID);
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.TWTS + " check",
                           String.join(";", "id", "characteristic", "value"),
                           String.join(";", twtData.twtId(), "error", format(twtData.error())),
                           String.join(";", twtData.twtId(), "upIncrement", format(twtData.upIncrement())),
                           String.join(";", twtData.twtId(), "downIncrement", format(twtData.downIncrement())));
    }

    @Override
    protected String getTwtsVerboseContent() {
        TransformerData twtData = twtData(TWT_ID);
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.TWTS + " check",
                           String.join(";", "id", "characteristic", "value"),
                           String.join(";", twtData.twtId(), "error", format(twtData.error())),
                           String.join(";", twtData.twtId(), "upIncrement", format(twtData.upIncrement())),
                           String.join(";", twtData.twtId(), "downIncrement", format(twtData.downIncrement())),
                           String.join(";", twtData.twtId(), "rho", format(twtData.rho())),
                           String.join(";", twtData.twtId(), "rhoPreviousStep", format(twtData.rhoPreviousStep())),
                           String.join(";", twtData.twtId(), "rhoNextStep", format(twtData.rhoNextStep())),
                           String.join(";", twtData.twtId(), "tapPosition", Integer.toString(twtData.tapPosition())),
                           String.join(";", twtData.twtId(), "lowTapPosition", Integer.toString(twtData.lowTapPosition())),
                           String.join(";", twtData.twtId(), "highTapPosition", Integer.toString(twtData.highTapPosition())),
                           String.join(";", twtData.twtId(), "tapChangerTargetV", format(twtData.targetV())),
                           String.join(";", twtData.twtId(), "regulatedSide", twtData.regulatedSide().name()),
                           String.join(";", twtData.twtId(), "v", format(twtData.v())),
                           String.join(";", twtData.twtId(), AbstractValidationFormatterWriter.CONNECTED, Boolean.toString(twtData.connected())),
                           String.join(";", twtData.twtId(), AbstractValidationFormatterWriter.MAIN_COMPONENT, Boolean.toString(twtData.mainComponent())),
                           String.join(";", twtData.twtId(), AbstractValidationFormatterWriter.VALIDATION, AbstractValidationFormatterWriter.SUCCESS));
    }

    @Override
    protected String getTwtsCompareContent() {
        TransformerData twtData = twtData(TWT_ID);
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.TWTS + " check",
                           String.join(";", "id", "characteristic", "value", "value" + AbstractValidationFormatterWriter.POST_COMPUTATION_SUFFIX),
                           String.join(";", twtData.twtId(), "error", format(twtData.error()), format(twtData.error())),
                           String.join(";", twtData.twtId(), "upIncrement", format(twtData.upIncrement()), format(twtData.upIncrement())),
                           String.join(";", twtData.twtId(), "downIncrement", format(twtData.downIncrement()), format(twtData.downIncrement())));
    }

    @Override
    protected String getTwtsCompareDifferentIdsContent() {
        TransformerData twtData = twtData(TWT_ID);
        TransformerData otherTwtData = twtData(OTHER_TWT_ID);
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.TWTS + " check",
                           String.join(";", "id", "characteristic", "value", "value" + AbstractValidationFormatterWriter.POST_COMPUTATION_SUFFIX),
                           String.join(";", otherTwtData.twtId(), "error", "", format(otherTwtData.error())),
                           String.join(";", otherTwtData.twtId(), "upIncrement", "", format(otherTwtData.upIncrement())),
                           String.join(";", otherTwtData.twtId(), "downIncrement", "", format(otherTwtData.downIncrement())),
                           String.join(";", twtData.twtId(), "error", format(twtData.error()), ""),
                           String.join(";", twtData.twtId(), "upIncrement", format(twtData.upIncrement()), ""),
                           String.join(";", twtData.twtId(), "downIncrement", format(twtData.downIncrement()), ""));
    }

    @Override
    protected String getTwtsCompareVerboseContent() {
        TransformerData twtData = twtData(TWT_ID);
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.TWTS + " check",
                           String.join(";", "id", "characteristic", "value", "value" + AbstractValidationFormatterWriter.POST_COMPUTATION_SUFFIX),
                           String.join(";", twtData.twtId(), "error", format(twtData.error()), format(twtData.error())),
                           String.join(";", twtData.twtId(), "upIncrement", format(twtData.upIncrement()), format(twtData.upIncrement())),
                           String.join(";", twtData.twtId(), "downIncrement", format(twtData.downIncrement()), format(twtData.downIncrement())),
                           String.join(";", twtData.twtId(), "rho", format(twtData.rho()), format(twtData.rho())),
                           String.join(";", twtData.twtId(), "rhoPreviousStep", format(twtData.rhoPreviousStep()), format(twtData.rhoPreviousStep())),
                           String.join(";", twtData.twtId(), "rhoNextStep", format(twtData.rhoNextStep()), format(twtData.rhoNextStep())),
                           String.join(";", twtData.twtId(), "tapPosition", Integer.toString(twtData.tapPosition()), Integer.toString(twtData.tapPosition())),
                           String.join(";", twtData.twtId(), "lowTapPosition", Integer.toString(twtData.lowTapPosition()), Integer.toString(twtData.lowTapPosition())),
                           String.join(";", twtData.twtId(), "highTapPosition", Integer.toString(twtData.highTapPosition()), Integer.toString(twtData.highTapPosition())),
                           String.join(";", twtData.twtId(), "tapChangerTargetV", format(twtData.targetV()), format(twtData.targetV())),
                           String.join(";", twtData.twtId(), "regulatedSide", twtData.regulatedSide().name(), twtData.regulatedSide().name()),
                           String.join(";", twtData.twtId(), "v", format(twtData.v()), format(twtData.v())),
                           String.join(";", twtData.twtId(), AbstractValidationFormatterWriter.CONNECTED, Boolean.toString(twtData.connected()), Boolean.toString(twtData.connected())),
                           String.join(";", twtData.twtId(), AbstractValidationFormatterWriter.MAIN_COMPONENT, Boolean.toString(twtData.mainComponent()), Boolean.toString(twtData.mainComponent())),
                           String.join(";", twtData.twtId(), AbstractValidationFormatterWriter.VALIDATION, AbstractValidationFormatterWriter.SUCCESS, AbstractValidationFormatterWriter.SUCCESS));
    }

    @Override
    protected String getTwtsCompareDifferentIdsVerboseContent() {
        TransformerData twtData = twtData(TWT_ID);
        TransformerData otherTwtData = twtData(OTHER_TWT_ID);
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.TWTS + " check",
                           String.join(";", "id", "characteristic", "value", "value" + AbstractValidationFormatterWriter.POST_COMPUTATION_SUFFIX),
                           String.join(";", otherTwtData.twtId(), "error", "", format(otherTwtData.error())),
                           String.join(";", otherTwtData.twtId(), "upIncrement", "", format(otherTwtData.upIncrement())),
                           String.join(";", otherTwtData.twtId(), "downIncrement", "", format(otherTwtData.downIncrement())),
                           String.join(";", otherTwtData.twtId(), "rho", "", format(otherTwtData.rho())),
                           String.join(";", otherTwtData.twtId(), "rhoPreviousStep", "", format(otherTwtData.rhoPreviousStep())),
                           String.join(";", otherTwtData.twtId(), "rhoNextStep", "", format(otherTwtData.rhoNextStep())),
                           String.join(";", otherTwtData.twtId(), "tapPosition", "", Integer.toString(otherTwtData.tapPosition())),
                           String.join(";", otherTwtData.twtId(), "lowTapPosition", "", Integer.toString(otherTwtData.lowTapPosition())),
                           String.join(";", otherTwtData.twtId(), "highTapPosition", "", Integer.toString(otherTwtData.highTapPosition())),
                           String.join(";", otherTwtData.twtId(), "tapChangerTargetV", "", format(otherTwtData.targetV())),
                           String.join(";", otherTwtData.twtId(), "regulatedSide", "", otherTwtData.regulatedSide().name()),
                           String.join(";", otherTwtData.twtId(), "v", "", format(otherTwtData.v())),
                           String.join(";", otherTwtData.twtId(), AbstractValidationFormatterWriter.CONNECTED, "", Boolean.toString(otherTwtData.connected())),
                           String.join(";", otherTwtData.twtId(), AbstractValidationFormatterWriter.MAIN_COMPONENT, "", Boolean.toString(otherTwtData.mainComponent())),
                           String.join(";", otherTwtData.twtId(), AbstractValidationFormatterWriter.VALIDATION, "", AbstractValidationFormatterWriter.SUCCESS),
                           String.join(";", twtData.twtId(), "error", format(twtData.error()), ""),
                           String.join(";", twtData.twtId(), "upIncrement", format(twtData.upIncrement()), ""),
                           String.join(";", twtData.twtId(), "downIncrement", format(twtData.downIncrement()), ""),
                           String.join(";", twtData.twtId(), "rho", format(twtData.rho()), ""),
                           String.join(";", twtData.twtId(), "rhoPreviousStep", format(twtData.rhoPreviousStep()), ""),
                           String.join(";", twtData.twtId(), "rhoNextStep", format(twtData.rhoNextStep()), ""),
                           String.join(";", twtData.twtId(), "tapPosition", Integer.toString(twtData.tapPosition()), ""),
                           String.join(";", twtData.twtId(), "lowTapPosition", Integer.toString(twtData.lowTapPosition()), ""),
                           String.join(";", twtData.twtId(), "highTapPosition", Integer.toString(twtData.highTapPosition()), ""),
                           String.join(";", twtData.twtId(), "tapChangerTargetV", format(twtData.targetV()), ""),
                           String.join(";", twtData.twtId(), "regulatedSide", twtData.regulatedSide().name(), ""),
                           String.join(";", twtData.twtId(), "v", format(twtData.v()), ""),
                           String.join(";", twtData.twtId(), AbstractValidationFormatterWriter.CONNECTED, Boolean.toString(twtData.connected()), ""),
                           String.join(";", twtData.twtId(), AbstractValidationFormatterWriter.MAIN_COMPONENT, Boolean.toString(twtData.mainComponent()), ""),
                           String.join(";", twtData.twtId(), AbstractValidationFormatterWriter.VALIDATION, AbstractValidationFormatterWriter.SUCCESS, ""));
    }

    @Override
    protected ValidationWriter getTwtsValidationFormatterCsvWriter(TableFormatterConfig config, Writer writer, boolean verbose, boolean compareResults) {
        return new ValidationFormatterCsvMultilineWriter("test", CsvTableFormatterFactory.class, config, writer, verbose, ValidationType.TWTS, compareResults);
    }

    @Override
    protected String getTwtsMissingSideContent() {
        TransformerData twtData = twtData(TWT_ID);
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.TWTS + " check",
                           String.join(";", "id", "characteristic", "value"),
                           String.join(";", twtData.twtId(), "error", "inv"),
                           String.join(";", twtData.twtId(), "upIncrement", "inv"),
                           String.join(";", twtData.twtId(), "downIncrement", "inv"),
                           String.join(";", twtData.twtId(), "rho", format(twtData.rho())),
                           String.join(";", twtData.twtId(), "rhoPreviousStep", format(twtData.rhoPreviousStep())),
                           String.join(";", twtData.twtId(), "rhoNextStep", format(twtData.rhoNextStep())),
                           String.join(";", twtData.twtId(), "tapPosition", Integer.toString(twtData.tapPosition())),
                           String.join(";", twtData.twtId(), "lowTapPosition", Integer.toString(twtData.lowTapPosition())),
                           String.join(";", twtData.twtId(), "highTapPosition", Integer.toString(twtData.highTapPosition())),
                           String.join(";", twtData.twtId(), "tapChangerTargetV", format(twtData.targetV())),
                           String.join(";", twtData.twtId(), "regulatedSide", "inv"),
                           String.join(";", twtData.twtId(), "v", "inv"),
                           String.join(";", twtData.twtId(), AbstractValidationFormatterWriter.CONNECTED, Boolean.toString(false)),
                           String.join(";", twtData.twtId(), AbstractValidationFormatterWriter.MAIN_COMPONENT, Boolean.toString(false)),
                           String.join(";", twtData.twtId(), AbstractValidationFormatterWriter.VALIDATION, AbstractValidationFormatterWriter.SUCCESS));
    }

    @Override
    protected String getTwts3wContent() {
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.TWTS3W + " check",
                            String.join(";", "id", "characteristic", "value"),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_P1, String.format(Locale.getDefault(), "%g", TwtTestData.P1)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_P1, String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_P1)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_Q1, String.format(Locale.getDefault(), "%g", TwtTestData.Q1)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_Q1, String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_Q1)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_P2, String.format(Locale.getDefault(), "%g", TwtTestData.P2)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_P2, String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_P2)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_Q2, String.format(Locale.getDefault(), "%g", TwtTestData.Q2)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_Q2, String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_Q2)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_P3, String.format(Locale.getDefault(), "%g", TwtTestData.P3)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_P3, String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_P3)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_Q3, String.format(Locale.getDefault(), "%g", TwtTestData.Q3)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_Q3, String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_Q3)));
    }

    @Override
    protected String getTwts3wVerboseContent() {
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.TWTS3W + " check",
                            String.join(";", "id", "characteristic", "value"),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_P1, String.format(Locale.getDefault(), "%g", TwtTestData.P1)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_P1, String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_P1)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_Q1, String.format(Locale.getDefault(), "%g", TwtTestData.Q1)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_Q1, String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_Q1)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_P2, String.format(Locale.getDefault(), "%g", TwtTestData.P2)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_P2, String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_P2)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_Q2, String.format(Locale.getDefault(), "%g", TwtTestData.Q2)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_Q2, String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_Q2)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_P3, String.format(Locale.getDefault(), "%g", TwtTestData.P3)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_P3, String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_P3)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_Q3, String.format(Locale.getDefault(), "%g", TwtTestData.Q3)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_Q3, String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_Q3)),
                            String.join(";", TWT3W_ID, "u1", String.format(Locale.getDefault(), "%g", TwtTestData.U1)),
                            String.join(";", TWT3W_ID, "u2", String.format(Locale.getDefault(), "%g", TwtTestData.U2)),
                            String.join(";", TWT3W_ID, "u3", String.format(Locale.getDefault(), "%g", TwtTestData.U3)),
                            String.join(";", TWT3W_ID, "starU", String.format(Locale.getDefault(), "%g", TwtTestData.STAR_U)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.THETA1, String.format(Locale.getDefault(), "%g", Math.toRadians(TwtTestData.ANGLE1))),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.THETA2, String.format(Locale.getDefault(), "%g", Math.toRadians(TwtTestData.ANGLE2))),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.THETA3, String.format(Locale.getDefault(), "%g", Math.toRadians(TwtTestData.ANGLE3))),
                            String.join(";", TWT3W_ID, "starTheta", String.format(Locale.getDefault(), "%g", Math.toRadians(TwtTestData.STAR_ANGLE))),
                            String.join(";", TWT3W_ID, "g11", String.format(Locale.getDefault(), "%g", TwtTestData.G11)),
                            String.join(";", TWT3W_ID, "b11", String.format(Locale.getDefault(), "%g", TwtTestData.B11)),
                            String.join(";", TWT3W_ID, "g12", String.format(Locale.getDefault(), "%g", TwtTestData.G12)),
                            String.join(";", TWT3W_ID, "b12", String.format(Locale.getDefault(), "%g", TwtTestData.B12)),
                            String.join(";", TWT3W_ID, "g21", String.format(Locale.getDefault(), "%g", TwtTestData.G21)),
                            String.join(";", TWT3W_ID, "b21", String.format(Locale.getDefault(), "%g", TwtTestData.B21)),
                            String.join(";", TWT3W_ID, "g22", String.format(Locale.getDefault(), "%g", TwtTestData.G22)),
                            String.join(";", TWT3W_ID, "b22", String.format(Locale.getDefault(), "%g", TwtTestData.B22)),
                            String.join(";", TWT3W_ID, "g31", String.format(Locale.getDefault(), "%g", TwtTestData.G31)),
                            String.join(";", TWT3W_ID, "b31", String.format(Locale.getDefault(), "%g", TwtTestData.B31)),
                            String.join(";", TWT3W_ID, "g32", String.format(Locale.getDefault(), "%g", TwtTestData.G32)),
                            String.join(";", TWT3W_ID, "b32", String.format(Locale.getDefault(), "%g", TwtTestData.B32)),
                            String.join(";", TWT3W_ID, "r1", String.format(Locale.getDefault(), "%g", TwtTestData.R1)),
                            String.join(";", TWT3W_ID, "r2", String.format(Locale.getDefault(), "%g", TwtTestData.R2)),
                            String.join(";", TWT3W_ID, "r3", String.format(Locale.getDefault(), "%g", TwtTestData.R3)),
                            String.join(";", TWT3W_ID, "x1", String.format(Locale.getDefault(), "%g", TwtTestData.X1)),
                            String.join(";", TWT3W_ID, "x2", String.format(Locale.getDefault(), "%g", TwtTestData.X2)),
                            String.join(";", TWT3W_ID, "x3", String.format(Locale.getDefault(), "%g", TwtTestData.X3)),
                            String.join(";", TWT3W_ID, "ratedU1", String.format(Locale.getDefault(), "%g", TwtTestData.RATED_U1)),
                            String.join(";", TWT3W_ID, "ratedU2", String.format(Locale.getDefault(), "%g", TwtTestData.RATED_U2)),
                            String.join(";", TWT3W_ID, "ratedU3", String.format(Locale.getDefault(), "%g", TwtTestData.RATED_U3)),
                            String.join(";", TWT3W_ID, "phaseAngleClock2", String.format(Locale.getDefault(), "%d", TwtTestData.PHASE_ANGLE_CLOCK_2)),
                            String.join(";", TWT3W_ID, "phaseAngleClock3", String.format(Locale.getDefault(), "%d", TwtTestData.PHASE_ANGLE_CLOCK_3)),
                            String.join(";", TWT3W_ID, "ratedU0", String.format(Locale.getDefault(), "%g", TwtTestData.RATED_U0)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.CONNECTED + "1", Boolean.toString(TwtTestData.CONNECTED1)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.CONNECTED + "2", Boolean.toString(TwtTestData.CONNECTED2)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.CONNECTED + "3", Boolean.toString(TwtTestData.CONNECTED3)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.MAIN_COMPONENT + "1", Boolean.toString(TwtTestData.MAIN_COMPONENT1)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.MAIN_COMPONENT + "2", Boolean.toString(TwtTestData.MAIN_COMPONENT1)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.MAIN_COMPONENT + "3", Boolean.toString(TwtTestData.MAIN_COMPONENT1)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.VALIDATION, AbstractValidationFormatterWriter.SUCCESS));
    }

    @Override
    protected String getTwts3wCompareContent() {
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.TWTS3W + " check",
                            String.join(";", "id", "characteristic", "value", "value" + AbstractValidationFormatterWriter.POST_COMPUTATION_SUFFIX),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_P1, String.format(Locale.getDefault(), "%g", TwtTestData.P1),
                                        String.format(Locale.getDefault(), "%g", TwtTestData.P1)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_P1, String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_P1),
                                        String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_P1)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_Q1, String.format(Locale.getDefault(), "%g", TwtTestData.Q1),
                                        String.format(Locale.getDefault(), "%g", TwtTestData.Q1)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_Q1, String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_Q1),
                                        String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_Q1)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_P2, String.format(Locale.getDefault(), "%g", TwtTestData.P2),
                                        String.format(Locale.getDefault(), "%g", TwtTestData.P2)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_P2, String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_P2),
                                        String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_P2)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_Q2, String.format(Locale.getDefault(), "%g", TwtTestData.Q2),
                                        String.format(Locale.getDefault(), "%g", TwtTestData.Q2)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_Q2, String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_Q2),
                                        String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_Q2)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_P3, String.format(Locale.getDefault(), "%g", TwtTestData.P3),
                                        String.format(Locale.getDefault(), "%g", TwtTestData.P3)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_P3, String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_P3),
                                        String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_P3)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_Q3, String.format(Locale.getDefault(), "%g", TwtTestData.Q3),
                                        String.format(Locale.getDefault(), "%g", TwtTestData.Q3)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_Q3, String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_Q3),
                                        String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_Q3)));
    }

    @Override
    protected String getTwts3wCompareDifferentIdsContent() {
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.TWTS3W + " check",
                            String.join(";", "id", "characteristic", "value", "value" + AbstractValidationFormatterWriter.POST_COMPUTATION_SUFFIX),
                            String.join(";", OTHER_TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_P1, "", String.format(Locale.getDefault(), "%g", TwtTestData.P1)),
                            String.join(";", OTHER_TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_P1, "", String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_P1)),
                            String.join(";", OTHER_TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_Q1, "", String.format(Locale.getDefault(), "%g", TwtTestData.Q1)),
                            String.join(";", OTHER_TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_Q1, "", String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_Q1)),
                            String.join(";", OTHER_TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_P2, "", String.format(Locale.getDefault(), "%g", TwtTestData.P2)),
                            String.join(";", OTHER_TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_P2, "", String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_P2)),
                            String.join(";", OTHER_TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_Q2, "", String.format(Locale.getDefault(), "%g", TwtTestData.Q2)),
                            String.join(";", OTHER_TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_Q2, "", String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_Q2)),
                            String.join(";", OTHER_TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_P3, "", String.format(Locale.getDefault(), "%g", TwtTestData.P3)),
                            String.join(";", OTHER_TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_P3, "", String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_P3)),
                            String.join(";", OTHER_TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_Q3, "", String.format(Locale.getDefault(), "%g", TwtTestData.Q3)),
                            String.join(";", OTHER_TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_Q3, "", String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_Q3)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_P1, String.format(Locale.getDefault(), "%g", TwtTestData.P1), ""),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_P1, String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_P1), ""),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_Q1, String.format(Locale.getDefault(), "%g", TwtTestData.Q1), ""),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_Q1, String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_Q1), ""),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_P2, String.format(Locale.getDefault(), "%g", TwtTestData.P2), ""),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_P2, String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_P2), ""),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_Q2, String.format(Locale.getDefault(), "%g", TwtTestData.Q2), ""),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_Q2, String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_Q2), ""),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_P3, String.format(Locale.getDefault(), "%g", TwtTestData.P3), ""),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_P3, String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_P3), ""),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_Q3, String.format(Locale.getDefault(), "%g", TwtTestData.Q3), ""),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_Q3, String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_Q3), ""));
    }

    @Override
    protected String getTwts3wCompareVerboseContent() {
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.TWTS3W + " check",
                            String.join(";", "id", "characteristic", "value", "value" + AbstractValidationFormatterWriter.POST_COMPUTATION_SUFFIX),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_P1, String.format(Locale.getDefault(), "%g", TwtTestData.P1),
                                    String.format(Locale.getDefault(), "%g", TwtTestData.P1)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_P1, String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_P1),
                                        String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_P1)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_Q1, String.format(Locale.getDefault(), "%g", TwtTestData.Q1),
                                        String.format(Locale.getDefault(), "%g", TwtTestData.Q1)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_Q1, String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_Q1),
                                        String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_Q1)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_P2, String.format(Locale.getDefault(), "%g", TwtTestData.P2),
                                        String.format(Locale.getDefault(), "%g", TwtTestData.P2)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_P2, String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_P2),
                                        String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_P2)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_Q2, String.format(Locale.getDefault(), "%g", TwtTestData.Q2),
                                        String.format(Locale.getDefault(), "%g", TwtTestData.Q2)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_Q2, String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_Q2),
                                        String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_Q2)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_P3, String.format(Locale.getDefault(), "%g", TwtTestData.P3),
                                        String.format(Locale.getDefault(), "%g", TwtTestData.P3)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_P3, String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_P3),
                                        String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_P3)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_Q3, String.format(Locale.getDefault(), "%g", TwtTestData.Q3),
                                        String.format(Locale.getDefault(), "%g", TwtTestData.Q3)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_Q3, String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_Q3),
                                        String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_Q3)),
                            String.join(";", TWT3W_ID, "u1", String.format(Locale.getDefault(), "%g", TwtTestData.U1), String.format(Locale.getDefault(), "%g", TwtTestData.U1)),
                            String.join(";", TWT3W_ID, "u2", String.format(Locale.getDefault(), "%g", TwtTestData.U2), String.format(Locale.getDefault(), "%g", TwtTestData.U2)),
                            String.join(";", TWT3W_ID, "u3", String.format(Locale.getDefault(), "%g", TwtTestData.U3), String.format(Locale.getDefault(), "%g", TwtTestData.U3)),
                            String.join(";", TWT3W_ID, "starU", String.format(Locale.getDefault(), "%g", TwtTestData.STAR_U), String.format(Locale.getDefault(), "%g", TwtTestData.STAR_U)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.THETA1, String.format(Locale.getDefault(), "%g", Math.toRadians(TwtTestData.ANGLE1)),
                                        String.format(Locale.getDefault(), "%g", Math.toRadians(TwtTestData.ANGLE1))),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.THETA2, String.format(Locale.getDefault(), "%g", Math.toRadians(TwtTestData.ANGLE2)),
                                        String.format(Locale.getDefault(), "%g", Math.toRadians(TwtTestData.ANGLE2))),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.THETA3, String.format(Locale.getDefault(), "%g", Math.toRadians(TwtTestData.ANGLE3)),
                                        String.format(Locale.getDefault(), "%g", Math.toRadians(TwtTestData.ANGLE3))),
                            String.join(";", TWT3W_ID, "starTheta", String.format(Locale.getDefault(), "%g", Math.toRadians(TwtTestData.STAR_ANGLE)),
                                        String.format(Locale.getDefault(), "%g", Math.toRadians(TwtTestData.STAR_ANGLE))),
                            String.join(";", TWT3W_ID, "g11", String.format(Locale.getDefault(), "%g", TwtTestData.G11), String.format(Locale.getDefault(), "%g", TwtTestData.G11)),
                            String.join(";", TWT3W_ID, "b11", String.format(Locale.getDefault(), "%g", TwtTestData.B11), String.format(Locale.getDefault(), "%g", TwtTestData.B11)),
                            String.join(";", TWT3W_ID, "g12", String.format(Locale.getDefault(), "%g", TwtTestData.G12), String.format(Locale.getDefault(), "%g", TwtTestData.G12)),
                            String.join(";", TWT3W_ID, "b12", String.format(Locale.getDefault(), "%g", TwtTestData.B12), String.format(Locale.getDefault(), "%g", TwtTestData.B12)),
                            String.join(";", TWT3W_ID, "g21", String.format(Locale.getDefault(), "%g", TwtTestData.G21), String.format(Locale.getDefault(), "%g", TwtTestData.G21)),
                            String.join(";", TWT3W_ID, "b21", String.format(Locale.getDefault(), "%g", TwtTestData.B21), String.format(Locale.getDefault(), "%g", TwtTestData.B21)),
                            String.join(";", TWT3W_ID, "g22", String.format(Locale.getDefault(), "%g", TwtTestData.G22), String.format(Locale.getDefault(), "%g", TwtTestData.G22)),
                            String.join(";", TWT3W_ID, "b22", String.format(Locale.getDefault(), "%g", TwtTestData.B22), String.format(Locale.getDefault(), "%g", TwtTestData.B22)),
                            String.join(";", TWT3W_ID, "g31", String.format(Locale.getDefault(), "%g", TwtTestData.G31), String.format(Locale.getDefault(), "%g", TwtTestData.G31)),
                            String.join(";", TWT3W_ID, "b31", String.format(Locale.getDefault(), "%g", TwtTestData.B31), String.format(Locale.getDefault(), "%g", TwtTestData.B31)),
                            String.join(";", TWT3W_ID, "g32", String.format(Locale.getDefault(), "%g", TwtTestData.G32), String.format(Locale.getDefault(), "%g", TwtTestData.G32)),
                            String.join(";", TWT3W_ID, "b32", String.format(Locale.getDefault(), "%g", TwtTestData.B32), String.format(Locale.getDefault(), "%g", TwtTestData.B32)),
                            String.join(";", TWT3W_ID, "r1", String.format(Locale.getDefault(), "%g", TwtTestData.R1), String.format(Locale.getDefault(), "%g", TwtTestData.R1)),
                            String.join(";", TWT3W_ID, "r2", String.format(Locale.getDefault(), "%g", TwtTestData.R2), String.format(Locale.getDefault(), "%g", TwtTestData.R2)),
                            String.join(";", TWT3W_ID, "r3", String.format(Locale.getDefault(), "%g", TwtTestData.R3), String.format(Locale.getDefault(), "%g", TwtTestData.R3)),
                            String.join(";", TWT3W_ID, "x1", String.format(Locale.getDefault(), "%g", TwtTestData.X1), String.format(Locale.getDefault(), "%g", TwtTestData.X1)),
                            String.join(";", TWT3W_ID, "x2", String.format(Locale.getDefault(), "%g", TwtTestData.X2), String.format(Locale.getDefault(), "%g", TwtTestData.X2)),
                            String.join(";", TWT3W_ID, "x3", String.format(Locale.getDefault(), "%g", TwtTestData.X3), String.format(Locale.getDefault(), "%g", TwtTestData.X3)),
                            String.join(";", TWT3W_ID, "ratedU1", String.format(Locale.getDefault(), "%g", TwtTestData.RATED_U1),
                                        String.format(Locale.getDefault(), "%g", TwtTestData.RATED_U1)),
                            String.join(";", TWT3W_ID, "ratedU2", String.format(Locale.getDefault(), "%g", TwtTestData.RATED_U2),
                                        String.format(Locale.getDefault(), "%g", TwtTestData.RATED_U2)),
                            String.join(";", TWT3W_ID, "ratedU3", String.format(Locale.getDefault(), "%g", TwtTestData.RATED_U3),
                                        String.format(Locale.getDefault(), "%g", TwtTestData.RATED_U3)),
                            String.join(";", TWT3W_ID, "phaseAngleClock2", String.format(Locale.getDefault(), "%d", TwtTestData.PHASE_ANGLE_CLOCK_2),
                                String.format(Locale.getDefault(), "%d", TwtTestData.PHASE_ANGLE_CLOCK_2)),
                            String.join(";", TWT3W_ID, "phaseAngleClock3", String.format(Locale.getDefault(), "%d", TwtTestData.PHASE_ANGLE_CLOCK_3),
                                String.format(Locale.getDefault(), "%d", TwtTestData.PHASE_ANGLE_CLOCK_3)),
                            String.join(";", TWT3W_ID, "ratedU0", String.format(Locale.getDefault(), "%g", TwtTestData.RATED_U0),
                                String.format(Locale.getDefault(), "%g", TwtTestData.RATED_U0)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.CONNECTED + "1", Boolean.toString(TwtTestData.CONNECTED1),
                                        Boolean.toString(TwtTestData.CONNECTED1)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.CONNECTED + "2", Boolean.toString(TwtTestData.CONNECTED2),
                                        Boolean.toString(TwtTestData.CONNECTED2)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.CONNECTED + "3", Boolean.toString(TwtTestData.CONNECTED3),
                                        Boolean.toString(TwtTestData.CONNECTED3)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.MAIN_COMPONENT + "1", Boolean.toString(TwtTestData.MAIN_COMPONENT1),
                                        Boolean.toString(TwtTestData.MAIN_COMPONENT1)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.MAIN_COMPONENT + "2", Boolean.toString(TwtTestData.MAIN_COMPONENT1),
                                        Boolean.toString(TwtTestData.MAIN_COMPONENT1)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.MAIN_COMPONENT + "3", Boolean.toString(TwtTestData.MAIN_COMPONENT1),
                                        Boolean.toString(TwtTestData.MAIN_COMPONENT1)),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.VALIDATION, AbstractValidationFormatterWriter.SUCCESS,
                                        AbstractValidationFormatterWriter.SUCCESS));
    }

    @Override
    protected String getTwts3wCompareDifferentIdsVerboseContent() {
        return String.join(System.lineSeparator(),
                           "test " + ValidationType.TWTS3W + " check",
                            String.join(";", "id", "characteristic", "value", "value" + AbstractValidationFormatterWriter.POST_COMPUTATION_SUFFIX),
                            String.join(";", OTHER_TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_P1, "", String.format(Locale.getDefault(), "%g", TwtTestData.P1)),
                            String.join(";", OTHER_TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_P1, "", String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_P1)),
                            String.join(";", OTHER_TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_Q1, "", String.format(Locale.getDefault(), "%g", TwtTestData.Q1)),
                            String.join(";", OTHER_TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_Q1, "", String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_Q1)),
                            String.join(";", OTHER_TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_P2, "", String.format(Locale.getDefault(), "%g", TwtTestData.P2)),
                            String.join(";", OTHER_TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_P2, "", String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_P2)),
                            String.join(";", OTHER_TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_Q2, "", String.format(Locale.getDefault(), "%g", TwtTestData.Q2)),
                            String.join(";", OTHER_TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_Q2, "", String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_Q2)),
                            String.join(";", OTHER_TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_P3, "", String.format(Locale.getDefault(), "%g", TwtTestData.P3)),
                            String.join(";", OTHER_TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_P3, "", String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_P3)),
                            String.join(";", OTHER_TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_Q3, "", String.format(Locale.getDefault(), "%g", TwtTestData.Q3)),
                            String.join(";", OTHER_TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_Q3, "", String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_Q3)),
                            String.join(";", OTHER_TWT3W_ID, "u1", "", String.format(Locale.getDefault(), "%g", TwtTestData.U1)),
                            String.join(";", OTHER_TWT3W_ID, "u2", "", String.format(Locale.getDefault(), "%g", TwtTestData.U2)),
                            String.join(";", OTHER_TWT3W_ID, "u3", "", String.format(Locale.getDefault(), "%g", TwtTestData.U3)),
                            String.join(";", OTHER_TWT3W_ID, "starU", "", String.format(Locale.getDefault(), "%g", TwtTestData.STAR_U)),
                            String.join(";", OTHER_TWT3W_ID, AbstractValidationFormatterWriter.THETA1, "", String.format(Locale.getDefault(), "%g", Math.toRadians(TwtTestData.ANGLE1))),
                            String.join(";", OTHER_TWT3W_ID, AbstractValidationFormatterWriter.THETA2, "", String.format(Locale.getDefault(), "%g", Math.toRadians(TwtTestData.ANGLE2))),
                            String.join(";", OTHER_TWT3W_ID, AbstractValidationFormatterWriter.THETA3, "", String.format(Locale.getDefault(), "%g", Math.toRadians(TwtTestData.ANGLE3))),
                            String.join(";", OTHER_TWT3W_ID, "starTheta", "", String.format(Locale.getDefault(), "%g", Math.toRadians(TwtTestData.STAR_ANGLE))),
                            String.join(";", OTHER_TWT3W_ID, "g11", "", String.format(Locale.getDefault(), "%g", TwtTestData.G11)),
                            String.join(";", OTHER_TWT3W_ID, "b11", "", String.format(Locale.getDefault(), "%g", TwtTestData.B11)),
                            String.join(";", OTHER_TWT3W_ID, "g12", "", String.format(Locale.getDefault(), "%g", TwtTestData.G12)),
                            String.join(";", OTHER_TWT3W_ID, "b12", "", String.format(Locale.getDefault(), "%g", TwtTestData.B12)),
                            String.join(";", OTHER_TWT3W_ID, "g21", "", String.format(Locale.getDefault(), "%g", TwtTestData.G21)),
                            String.join(";", OTHER_TWT3W_ID, "b21", "", String.format(Locale.getDefault(), "%g", TwtTestData.B21)),
                            String.join(";", OTHER_TWT3W_ID, "g22", "", String.format(Locale.getDefault(), "%g", TwtTestData.G22)),
                            String.join(";", OTHER_TWT3W_ID, "b22", "", String.format(Locale.getDefault(), "%g", TwtTestData.B22)),
                            String.join(";", OTHER_TWT3W_ID, "g31", "", String.format(Locale.getDefault(), "%g", TwtTestData.G31)),
                            String.join(";", OTHER_TWT3W_ID, "b31", "", String.format(Locale.getDefault(), "%g", TwtTestData.B31)),
                            String.join(";", OTHER_TWT3W_ID, "g32", "", String.format(Locale.getDefault(), "%g", TwtTestData.G32)),
                            String.join(";", OTHER_TWT3W_ID, "b32", "", String.format(Locale.getDefault(), "%g", TwtTestData.B32)),
                            String.join(";", OTHER_TWT3W_ID, "r1", "", String.format(Locale.getDefault(), "%g", TwtTestData.R1)),
                            String.join(";", OTHER_TWT3W_ID, "r2", "", String.format(Locale.getDefault(), "%g", TwtTestData.R2)),
                            String.join(";", OTHER_TWT3W_ID, "r3", "", String.format(Locale.getDefault(), "%g", TwtTestData.R3)),
                            String.join(";", OTHER_TWT3W_ID, "x1", "", String.format(Locale.getDefault(), "%g", TwtTestData.X1)),
                            String.join(";", OTHER_TWT3W_ID, "x2", "", String.format(Locale.getDefault(), "%g", TwtTestData.X2)),
                            String.join(";", OTHER_TWT3W_ID, "x3", "", String.format(Locale.getDefault(), "%g", TwtTestData.X3)),
                            String.join(";", OTHER_TWT3W_ID, "ratedU1", "", String.format(Locale.getDefault(), "%g", TwtTestData.RATED_U1)),
                            String.join(";", OTHER_TWT3W_ID, "ratedU2", "", String.format(Locale.getDefault(), "%g", TwtTestData.RATED_U2)),
                            String.join(";", OTHER_TWT3W_ID, "ratedU3", "", String.format(Locale.getDefault(), "%g", TwtTestData.RATED_U3)),
                            String.join(";", OTHER_TWT3W_ID, "phaseAngleClock2", "", String.format(Locale.getDefault(), "%d", TwtTestData.PHASE_ANGLE_CLOCK_2)),
                            String.join(";", OTHER_TWT3W_ID, "phaseAngleClock3", "", String.format(Locale.getDefault(), "%d", TwtTestData.PHASE_ANGLE_CLOCK_3)),
                            String.join(";", OTHER_TWT3W_ID, "ratedU0", "", String.format(Locale.getDefault(), "%g", TwtTestData.RATED_U0)),
                            String.join(";", OTHER_TWT3W_ID, AbstractValidationFormatterWriter.CONNECTED + "1", "", Boolean.toString(TwtTestData.CONNECTED1)),
                            String.join(";", OTHER_TWT3W_ID, AbstractValidationFormatterWriter.CONNECTED + "2", "", Boolean.toString(TwtTestData.CONNECTED2)),
                            String.join(";", OTHER_TWT3W_ID, AbstractValidationFormatterWriter.CONNECTED + "3", "", Boolean.toString(TwtTestData.CONNECTED3)),
                            String.join(";", OTHER_TWT3W_ID, AbstractValidationFormatterWriter.MAIN_COMPONENT + "1", "", Boolean.toString(TwtTestData.MAIN_COMPONENT1)),
                            String.join(";", OTHER_TWT3W_ID, AbstractValidationFormatterWriter.MAIN_COMPONENT + "2", "", Boolean.toString(TwtTestData.MAIN_COMPONENT1)),
                            String.join(";", OTHER_TWT3W_ID, AbstractValidationFormatterWriter.MAIN_COMPONENT + "3", "", Boolean.toString(TwtTestData.MAIN_COMPONENT1)),
                            String.join(";", OTHER_TWT3W_ID, AbstractValidationFormatterWriter.VALIDATION, "", AbstractValidationFormatterWriter.SUCCESS),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_P1, String.format(Locale.getDefault(), "%g", TwtTestData.P1), ""),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_P1, String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_P1), ""),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_Q1, String.format(Locale.getDefault(), "%g", TwtTestData.Q1), ""),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_Q1, String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_Q1), ""),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_P2, String.format(Locale.getDefault(), "%g", TwtTestData.P2), ""),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_P2, String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_P2), ""),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_Q2, String.format(Locale.getDefault(), "%g", TwtTestData.Q2), ""),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_Q2, String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_Q2), ""),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_P3, String.format(Locale.getDefault(), "%g", TwtTestData.P3), ""),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_P3, String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_P3), ""),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.NETWORK_Q3, String.format(Locale.getDefault(), "%g", TwtTestData.Q3), ""),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.EXPECTED_Q3, String.format(Locale.getDefault(), "%g", TwtTestData.COMPUTED_Q3), ""),
                            String.join(";", TWT3W_ID, "u1", String.format(Locale.getDefault(), "%g", TwtTestData.U1), ""),
                            String.join(";", TWT3W_ID, "u2", String.format(Locale.getDefault(), "%g", TwtTestData.U2), ""),
                            String.join(";", TWT3W_ID, "u3", String.format(Locale.getDefault(), "%g", TwtTestData.U3), ""),
                            String.join(";", TWT3W_ID, "starU", String.format(Locale.getDefault(), "%g", TwtTestData.STAR_U), ""),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.THETA1, String.format(Locale.getDefault(), "%g", Math.toRadians(TwtTestData.ANGLE1)), ""),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.THETA2, String.format(Locale.getDefault(), "%g", Math.toRadians(TwtTestData.ANGLE2)), ""),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.THETA3, String.format(Locale.getDefault(), "%g", Math.toRadians(TwtTestData.ANGLE3)), ""),
                            String.join(";", TWT3W_ID, "starTheta", String.format(Locale.getDefault(), "%g", Math.toRadians(TwtTestData.STAR_ANGLE)), ""),
                            String.join(";", TWT3W_ID, "g11", String.format(Locale.getDefault(), "%g", TwtTestData.G11), ""),
                            String.join(";", TWT3W_ID, "b11", String.format(Locale.getDefault(), "%g", TwtTestData.B11), ""),
                            String.join(";", TWT3W_ID, "g12", String.format(Locale.getDefault(), "%g", TwtTestData.G12), ""),
                            String.join(";", TWT3W_ID, "b12", String.format(Locale.getDefault(), "%g", TwtTestData.B12), ""),
                            String.join(";", TWT3W_ID, "g21", String.format(Locale.getDefault(), "%g", TwtTestData.G21), ""),
                            String.join(";", TWT3W_ID, "b21", String.format(Locale.getDefault(), "%g", TwtTestData.B21), ""),
                            String.join(";", TWT3W_ID, "g22", String.format(Locale.getDefault(), "%g", TwtTestData.G22), ""),
                            String.join(";", TWT3W_ID, "b22", String.format(Locale.getDefault(), "%g", TwtTestData.B22), ""),
                            String.join(";", TWT3W_ID, "g31", String.format(Locale.getDefault(), "%g", TwtTestData.G31), ""),
                            String.join(";", TWT3W_ID, "b31", String.format(Locale.getDefault(), "%g", TwtTestData.B31), ""),
                            String.join(";", TWT3W_ID, "g32", String.format(Locale.getDefault(), "%g", TwtTestData.G32), ""),
                            String.join(";", TWT3W_ID, "b32", String.format(Locale.getDefault(), "%g", TwtTestData.B32), ""),
                            String.join(";", TWT3W_ID, "r1", String.format(Locale.getDefault(), "%g", TwtTestData.R1), ""),
                            String.join(";", TWT3W_ID, "r2", String.format(Locale.getDefault(), "%g", TwtTestData.R2), ""),
                            String.join(";", TWT3W_ID, "r3", String.format(Locale.getDefault(), "%g", TwtTestData.R3), ""),
                            String.join(";", TWT3W_ID, "x1", String.format(Locale.getDefault(), "%g", TwtTestData.X1), ""),
                            String.join(";", TWT3W_ID, "x2", String.format(Locale.getDefault(), "%g", TwtTestData.X2), ""),
                            String.join(";", TWT3W_ID, "x3", String.format(Locale.getDefault(), "%g", TwtTestData.X3), ""),
                            String.join(";", TWT3W_ID, "ratedU1", String.format(Locale.getDefault(), "%g", TwtTestData.RATED_U1), ""),
                            String.join(";", TWT3W_ID, "ratedU2", String.format(Locale.getDefault(), "%g", TwtTestData.RATED_U2), ""),
                            String.join(";", TWT3W_ID, "ratedU3", String.format(Locale.getDefault(), "%g", TwtTestData.RATED_U3), ""),
                            String.join(";", TWT3W_ID, "phaseAngleClock2", String.format(Locale.getDefault(), "%d", TwtTestData.PHASE_ANGLE_CLOCK_2), ""),
                            String.join(";", TWT3W_ID, "phaseAngleClock3", String.format(Locale.getDefault(), "%d", TwtTestData.PHASE_ANGLE_CLOCK_3), ""),
                            String.join(";", TWT3W_ID, "ratedU0", String.format(Locale.getDefault(), "%g", TwtTestData.RATED_U0), ""),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.CONNECTED + "1", Boolean.toString(TwtTestData.CONNECTED1), ""),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.CONNECTED + "2", Boolean.toString(TwtTestData.CONNECTED2), ""),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.CONNECTED + "3", Boolean.toString(TwtTestData.CONNECTED3), ""),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.MAIN_COMPONENT + "1", Boolean.toString(TwtTestData.MAIN_COMPONENT1), ""),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.MAIN_COMPONENT + "2", Boolean.toString(TwtTestData.MAIN_COMPONENT1), ""),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.MAIN_COMPONENT + "3", Boolean.toString(TwtTestData.MAIN_COMPONENT1), ""),
                            String.join(";", TWT3W_ID, AbstractValidationFormatterWriter.VALIDATION, AbstractValidationFormatterWriter.SUCCESS, ""));
    }

    @Override
    protected ValidationWriter getTwts3wValidationFormatterCsvWriter(TableFormatterConfig config, Writer writer, boolean verbose, boolean compareResults) {
        return new ValidationFormatterCsvMultilineWriter("test", CsvTableFormatterFactory.class, config, writer, verbose, ValidationType.TWTS3W, compareResults);
    }

}
