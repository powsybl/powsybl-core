/**
 * Copyright (c) 2026, Artelys (http://www.artelys.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.loadflow.validation.io;

import com.powsybl.iidm.network.ThreeSides;
import com.powsybl.iidm.network.util.BranchData;
import com.powsybl.iidm.network.util.TwtData;
import com.powsybl.loadflow.validation.data.*;

import java.util.function.Supplier;

import static com.powsybl.loadflow.validation.io.AbstractValidationFormatterWriter.*;

/**
 * Definition of the columns of the validation tables, one per element type.
 *
 * @author Damien Jeandemange {@literal <damien.jeandemange at artelys.com>}
 */
final class ValidationTableColumns {

    private static final String REGULATION_MODE = "regulationMode";
    private static final String REGULATING = "regulating";

    private ValidationTableColumns() {
    }

    static ValidationColumns<BranchData> flows() {
        return ValidationColumns.builder(BranchData::getId)
                .doubleColumn(NETWORK_P1, BranchData::getP1)
                .doubleColumn(EXPECTED_P1, BranchData::getComputedP1)
                .doubleColumn(NETWORK_Q1, BranchData::getQ1)
                .doubleColumn(EXPECTED_Q1, BranchData::getComputedQ1)
                .doubleColumn(NETWORK_P2, BranchData::getP2)
                .doubleColumn(EXPECTED_P2, BranchData::getComputedP2)
                .doubleColumn(NETWORK_Q2, BranchData::getQ2)
                .doubleColumn(EXPECTED_Q2, BranchData::getComputedQ2)
                .verbose()
                .doubleColumn("r", BranchData::getR)
                .doubleColumn("x", BranchData::getX)
                .doubleColumn("g1", BranchData::getG1)
                .doubleColumn("g2", BranchData::getG2)
                .doubleColumn("b1", BranchData::getB1)
                .doubleColumn("b2", BranchData::getB2)
                .doubleColumn("rho1", BranchData::getRho1)
                .doubleColumn("rho2", BranchData::getRho2)
                .doubleColumn("alpha1", BranchData::getAlpha1)
                .doubleColumn("alpha2", BranchData::getAlpha2)
                .doubleColumn("u1", BranchData::getU1)
                .doubleColumn("u2", BranchData::getU2)
                .doubleColumn(THETA1, BranchData::getTheta1)
                .doubleColumn(THETA2, BranchData::getTheta2)
                .doubleColumn("z", BranchData::getZ)
                .doubleColumn("y", BranchData::getY)
                .doubleColumn("ksi", BranchData::getKsi)
                .intColumn("phaseAngleClock", BranchData::getPhaseAngleClock)
                .booleanColumn(CONNECTED + "1", BranchData::isConnected1)
                .booleanColumn(CONNECTED + "2", BranchData::isConnected2)
                .booleanColumn(MAIN_COMPONENT + "1", BranchData::isMainComponent1)
                .booleanColumn(MAIN_COMPONENT + "2", BranchData::isMainComponent2)
                .validationColumn()
                .build();
    }

    static ValidationColumns<GeneratorData> generators() {
        return ValidationColumns.builder(GeneratorData::generatorId)
                .doubleColumn("p", d -> -d.p())
                .doubleColumn("q", d -> -d.q())
                .doubleColumn("v", GeneratorData::v)
                .doubleColumn("targetP", GeneratorData::targetP)
                .doubleColumn("targetQ", GeneratorData::targetQ)
                .doubleColumn("targetV", GeneratorData::targetV)
                .doubleColumn("expectedP", GeneratorData::expectedP)
                .verbose()
                .booleanColumn(CONNECTED, GeneratorData::connected)
                .stringColumn(REGULATION_MODE, GeneratorData::regulationMode)
                .booleanColumn(REGULATING, GeneratorData::regulating)
                .doubleColumn("minP", GeneratorData::minP)
                .doubleColumn("maxP", GeneratorData::maxP)
                .doubleColumn("minQ", GeneratorData::minQ)
                .doubleColumn("maxQ", GeneratorData::maxQ)
                .booleanColumn(MAIN_COMPONENT, GeneratorData::mainComponent)
                .validationColumn()
                .build();
    }

    static ValidationColumns<BusData> buses() {
        return ValidationColumns.builder(BusData::busId)
                .doubleColumn("incomingP", BusData::incomingP)
                .doubleColumn("incomingQ", BusData::incomingQ)
                .doubleColumn("loadP", BusData::loadP)
                .doubleColumn("loadQ", BusData::loadQ)
                .verbose()
                .doubleColumn("genP", BusData::genP)
                .doubleColumn("genQ", BusData::genQ)
                // battery contributions are not written in the single-line table
                .multilineOnlyDoubleColumn("batP", BusData::batP)
                .multilineOnlyDoubleColumn("batQ", BusData::batQ)
                .doubleColumn("shuntP", BusData::shuntP)
                .doubleColumn("shuntQ", BusData::shuntQ)
                .doubleColumn("svcP", BusData::svcP)
                .doubleColumn("svcQ", BusData::svcQ)
                .doubleColumn("vscCSP", BusData::vscCSP)
                .doubleColumn("vscCSQ", BusData::vscCSQ)
                .doubleColumn("lineP", BusData::lineP)
                .doubleColumn("lineQ", BusData::lineQ)
                .doubleColumn("boundaryLineP", BusData::boundaryLineP)
                .doubleColumn("boundaryLineQ", BusData::boundaryLineQ)
                .doubleColumn("twtP", BusData::twtP)
                .doubleColumn("twtQ", BusData::twtQ)
                .doubleColumn("tltP", BusData::tltP)
                .doubleColumn("tltQ", BusData::tltQ)
                .booleanColumn(MAIN_COMPONENT, BusData::mainComponent)
                .validationColumn()
                .build();
    }

    static ValidationColumns<SvcData> svcs() {
        return ValidationColumns.builder(SvcData::svcId)
                .doubleColumn("p", d -> -d.p())
                .doubleColumn("q", d -> -d.q())
                .doubleColumn("vControlled", SvcData::vControlled)
                .doubleColumn("vController", SvcData::vController)
                .doubleColumn(NOMINAL_V, SvcData::nominalVcontroller)
                .doubleColumn("reactivePowerSetpoint", SvcData::reactivePowerSetpoint)
                .doubleColumn("voltageSetpoint", SvcData::voltageSetpoint)
                .verbose()
                .booleanColumn(CONNECTED, SvcData::connected)
                .stringColumn(REGULATION_MODE, d -> d.regulationMode() != null ? d.regulationMode().name() : "")
                .booleanColumn(REGULATING, SvcData::regulating)
                .doubleColumn("bMin", SvcData::bMin)
                .doubleColumn("bMax", SvcData::bMax)
                .booleanColumn(MAIN_COMPONENT, SvcData::mainComponent)
                .validationColumn()
                .build();
    }

    static ValidationColumns<ShuntData> shunts() {
        return ValidationColumns.builder(ShuntData::shuntId)
                .doubleColumn("q", ShuntData::q)
                .doubleColumn("expectedQ", ShuntData::expectedQ)
                .verbose()
                .doubleColumn("p", ShuntData::p)
                .intColumn("currentSectionCount", ShuntData::currentSectionCount)
                .intColumn("maximumSectionCount", ShuntData::maximumSectionCount)
                .doubleColumn("bPerSection", ShuntData::bPerSection)
                .doubleColumn("v", ShuntData::v)
                .booleanColumn(CONNECTED, ShuntData::connected)
                .doubleColumn("qMax", ShuntData::qMax)
                .doubleColumn(NOMINAL_V, ShuntData::nominalV)
                .booleanColumn(MAIN_COMPONENT, ShuntData::mainComponent)
                .validationColumn()
                .build();
    }

    /**
     * @param invalidString written when the regulated side is unknown
     */
    static ValidationColumns<TransformerData> twts(Supplier<String> invalidString) {
        return ValidationColumns.builder(TransformerData::twtId)
                .doubleColumn("error", TransformerData::error)
                .doubleColumn("upIncrement", TransformerData::upIncrement)
                .doubleColumn("downIncrement", TransformerData::downIncrement)
                .verbose()
                .doubleColumn("rho", TransformerData::rho)
                .doubleColumn("rhoPreviousStep", TransformerData::rhoPreviousStep)
                .doubleColumn("rhoNextStep", TransformerData::rhoNextStep)
                .intColumn("tapPosition", TransformerData::tapPosition)
                .intColumn("lowTapPosition", TransformerData::lowTapPosition)
                .intColumn("highTapPosition", TransformerData::highTapPosition)
                .doubleColumn("tapChangerTargetV", TransformerData::targetV)
                .stringColumn("regulatedSide", d -> d.regulatedSide() != null ? d.regulatedSide().name() : invalidString.get())
                .doubleColumn("v", TransformerData::v)
                .booleanColumn(CONNECTED, TransformerData::connected)
                .booleanColumn(MAIN_COMPONENT, TransformerData::mainComponent)
                .validationColumn()
                .build();
    }

    static ValidationColumns<TwtData> twts3w() {
        ValidationColumns.Builder<TwtData> builder = ValidationColumns.builder(TwtData::getId);
        for (ThreeSides side : ThreeSides.values()) {
            int n = side.getNum();
            builder.doubleColumn("network_p" + n, d -> d.getP(side))
                    .doubleColumn("expected_p" + n, d -> d.getComputedP(side))
                    .doubleColumn("network_q" + n, d -> d.getQ(side))
                    .doubleColumn("expected_q" + n, d -> d.getComputedQ(side));
        }
        builder.verbose();
        for (ThreeSides side : ThreeSides.values()) {
            builder.doubleColumn("u" + side.getNum(), d -> d.getU(side));
        }
        builder.doubleColumn("starU", TwtData::getStarU);
        for (ThreeSides side : ThreeSides.values()) {
            builder.doubleColumn("theta" + side.getNum(), d -> d.getTheta(side));
        }
        builder.doubleColumn("starTheta", TwtData::getStarTheta);
        for (ThreeSides side : ThreeSides.values()) {
            int n = side.getNum();
            builder.doubleColumn("g" + n + "1", d -> d.getG1(side))
                    .doubleColumn("b" + n + "1", d -> d.getB1(side))
                    .doubleColumn("g" + n + "2", d -> d.getG2(side))
                    .doubleColumn("b" + n + "2", d -> d.getB2(side));
        }
        for (ThreeSides side : ThreeSides.values()) {
            builder.doubleColumn("r" + side.getNum(), d -> d.getR(side));
        }
        for (ThreeSides side : ThreeSides.values()) {
            builder.doubleColumn("x" + side.getNum(), d -> d.getX(side));
        }
        for (ThreeSides side : ThreeSides.values()) {
            builder.doubleColumn("ratedU" + side.getNum(), d -> d.getRatedU(side));
        }
        builder.intColumn("phaseAngleClock2", TwtData::getPhaseAngleClock2)
                .intColumn("phaseAngleClock3", TwtData::getPhaseAngleClock3)
                .doubleColumn("ratedU0", TwtData::getRatedU0);
        for (ThreeSides side : ThreeSides.values()) {
            builder.booleanColumn(CONNECTED + side.getNum(), d -> d.isConnected(side));
        }
        for (ThreeSides side : ThreeSides.values()) {
            builder.booleanColumn(MAIN_COMPONENT + side.getNum(), d -> d.isMainComponent(side));
        }
        return builder.validationColumn().build();
    }
}
