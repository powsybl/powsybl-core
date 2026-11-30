/**
 * Copyright (c) 2017-2018, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.loadflow.validation;

import com.powsybl.iidm.network.Line;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.TieLine;
import com.powsybl.iidm.network.TwoWindingsTransformer;
import com.powsybl.iidm.network.extensions.TwoWindingsTransformerPhaseAngleClock;
import com.powsybl.iidm.network.util.BranchData;
import com.powsybl.loadflow.validation.data.Validated;
import com.powsybl.loadflow.validation.io.ValidationWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.Writer;
import java.nio.file.Path;
import java.util.Objects;

import static com.powsybl.loadflow.validation.ValidationUtils.*;

/**
 *
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
public final class FlowsValidation {

    private static final Logger LOGGER = LoggerFactory.getLogger(FlowsValidation.class);

    private FlowsValidation() {
    }

    public static boolean checkFlows(Network network, ValidationConfig config, Path file) throws IOException {
        return ValidationUtils.check(network, config, file, ValidationType.FLOWS, FlowsValidation::checkFlows);
    }

    public static boolean checkFlows(Network network, ValidationConfig config, Writer writer) {
        return ValidationUtils.check(network, config, writer, ValidationType.FLOWS, FlowsValidation::checkFlows);
    }

    public static boolean checkFlows(BranchData branch, ValidationConfig config, Writer writer) {
        Objects.requireNonNull(branch);
        Objects.requireNonNull(branch.getId());
        return ValidationUtils.check(branch, BranchData::getId, config, writer, ValidationType.FLOWS, FlowsValidation::checkFlows);
    }

    /**
     * Rules for valid results: <br/>
     * Rule: check connected terminal: |P - Pcalc| <= ε and |Q - Qcalc| <= ε
     * Rule: check disconnected terminal: P and Q must be undefined or ~0 <br/>
     */
    public static boolean checkFlows(BranchData branch, ValidationConfig config, ValidationWriter flowsWriter) {
        Objects.requireNonNull(branch);
        Objects.requireNonNull(branch.getId());
        Objects.requireNonNull(config);
        Objects.requireNonNull(flowsWriter);
        boolean validated = true;

        if (!branch.isConnected1()) {
            validated &= checkDisconnectedTerminal(branch.getId(), "1", branch.getP1(), branch.getComputedP1(), branch.getQ1(), branch.getComputedQ1(), config.getThreshold());
        }
        if (!branch.isConnected2()) {
            validated &= checkDisconnectedTerminal(branch.getId(), "2", branch.getP2(), branch.getComputedP2(), branch.getQ2(), branch.getComputedQ2(), config.getThreshold());
        }
        if (branch.isConnected1() && isMainComponent(config, branch.isMainComponent1())) {
            validated &= checkConnectedTerminal(branch.getId(), "1", branch.getP1(), branch.getComputedP1(), branch.getQ1(), branch.getComputedQ1(), config);
        }
        if (branch.isConnected2() && isMainComponent(config, branch.isMainComponent2())) {
            validated &= checkConnectedTerminal(branch.getId(), "2", branch.getP2(), branch.getComputedP2(), branch.getQ2(), branch.getComputedQ2(), config);
        }
        ValidationUtils.write(flowsWriter::writeBranch, new Validated<>(branch, validated));
        return validated;
    }

    private static boolean checkDisconnectedTerminal(String id, String terminalNumber, double p, double pCalc, double q, double qCalc, double threshold) {
        boolean validated = true;
        if (!Double.isNaN(p) && isOutsideTolerance(p, 0.0, threshold)) {
            LOGGER.warn("{} {}: {} disconnected P{} {} {}", ValidationType.FLOWS, VALIDATION_ERROR, id, terminalNumber, p, pCalc);
            validated = false;
        }
        if (!Double.isNaN(q) && isOutsideTolerance(q, 0.0, threshold)) {
            LOGGER.warn("{} {}: {} disconnected Q{} {} {}", ValidationType.FLOWS, VALIDATION_ERROR, id, terminalNumber, q, qCalc);
            validated = false;
        }
        return validated;
    }

    private static boolean checkConnectedTerminal(String id, String terminalNumber, double p, double pCalc, double q, double qCalc, ValidationConfig config) {
        boolean validated = true;
        if (areNaN(config, pCalc) || isOutsideTolerance(p, pCalc, config.getThreshold())) {
            LOGGER.warn("{} {}: {} P{} {} {}", ValidationType.FLOWS, VALIDATION_ERROR, id, terminalNumber, p, pCalc);
            validated = false;
        }
        if (areNaN(config, qCalc) || isOutsideTolerance(q, qCalc, config.getThreshold())) {
            LOGGER.warn("{} {}: {} Q{} {} {}", ValidationType.FLOWS, VALIDATION_ERROR, id, terminalNumber, q, qCalc);
            validated = false;
        }
        return validated;
    }

    public static boolean checkFlows(Line l, ValidationConfig config, Writer writer) {
        return ValidationUtils.check(l, Line::getId, config, writer, ValidationType.FLOWS, FlowsValidation::checkFlows);
    }

    public static boolean checkFlows(Line l, ValidationConfig config, ValidationWriter flowsWriter) {
        Objects.requireNonNull(l);
        Objects.requireNonNull(config);
        Objects.requireNonNull(flowsWriter);

        BranchData branch = new BranchData(l, config.getEpsilonX(), config.applyReactanceCorrection());
        return checkFlows(branch, config, flowsWriter);
    }

    public static boolean checkFlows(TwoWindingsTransformer twt, ValidationConfig config, Writer writer) {
        return ValidationUtils.check(twt, TwoWindingsTransformer::getId, config, writer, ValidationType.FLOWS, FlowsValidation::checkFlows);
    }

    public static boolean checkFlows(TwoWindingsTransformer twt, ValidationConfig config, ValidationWriter flowsWriter) {
        Objects.requireNonNull(twt);
        Objects.requireNonNull(config);
        Objects.requireNonNull(flowsWriter);
        int phaseAngleClock = 0;
        TwoWindingsTransformerPhaseAngleClock phaseAngleClockExtension = twt.getExtension(TwoWindingsTransformerPhaseAngleClock.class);
        if (phaseAngleClockExtension != null) {
            phaseAngleClock = phaseAngleClockExtension.getPhaseAngleClock();
        }

        BranchData branch = new BranchData(twt, phaseAngleClock, config.getEpsilonX(), config.applyReactanceCorrection(), config.getLoadFlowParameters().isTwtSplitShuntAdmittance());
        return checkFlows(branch, config, flowsWriter);
    }

    public static boolean checkFlows(TieLine tl, ValidationConfig config, Writer writer) {
        return ValidationUtils.check(tl, TieLine::getId, config, writer, ValidationType.FLOWS, FlowsValidation::checkFlows);
    }

    public static boolean checkFlows(TieLine tl, ValidationConfig config, ValidationWriter flowsWriter) {
        Objects.requireNonNull(tl);
        Objects.requireNonNull(config);
        Objects.requireNonNull(flowsWriter);

        BranchData branch = new BranchData(tl, config.getEpsilonX(), config.applyReactanceCorrection());
        return checkFlows(branch, config, flowsWriter);
    }

    public static boolean checkFlows(Network network, ValidationConfig config, ValidationWriter flowsWriter) {
        Objects.requireNonNull(network);
        Objects.requireNonNull(config);
        Objects.requireNonNull(flowsWriter);
        LOGGER.info("Checking flows of network {}", network.getId());

        boolean linesValidated = ValidationUtils.checkAll(network.getLineStream(), l -> checkFlows(l, config, flowsWriter));

        boolean transformersValidated = ValidationUtils.checkAll(network.getTwoWindingsTransformerStream(), t -> checkFlows(t, config, flowsWriter));

        boolean tieLinesValidated = ValidationUtils.checkAll(network.getTieLineStream(), tl -> checkFlows(tl, config, flowsWriter));

        return linesValidated && transformersValidated && tieLinesValidated;
    }

}
