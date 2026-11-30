/**
 * Copyright (c) 2017-2018, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.loadflow.validation.io;

import com.powsybl.commons.io.table.Column;
import com.powsybl.commons.io.table.TableFormatterConfig;
import com.powsybl.commons.io.table.TableFormatterFactory;
import com.powsybl.iidm.network.ThreeSides;
import com.powsybl.iidm.network.util.BranchData;
import com.powsybl.iidm.network.util.TwtData;
import com.powsybl.loadflow.validation.ValidationType;
import com.powsybl.loadflow.validation.data.*;
import org.apache.commons.lang3.ArrayUtils;

import java.io.IOException;
import java.io.Writer;
import java.util.Objects;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToDoubleBiFunction;
import java.util.function.ToDoubleFunction;
import java.util.function.ToIntFunction;

/**
 *
 * @author Massimo Ferraro {@literal <massimo.ferraro@techrain.it>}
 */
public class ValidationFormatterCsvMultilineWriter extends AbstractValidationFormatterWriter {

    private final boolean verbose;

    public ValidationFormatterCsvMultilineWriter(String id, Class<? extends TableFormatterFactory> formatterFactoryClass,
                                            TableFormatterConfig formatterConfig, Writer writer, boolean verbose,
                                            ValidationType validationType, boolean compareResults) {
        Objects.requireNonNull(id);
        Objects.requireNonNull(formatterFactoryClass);
        Objects.requireNonNull(writer);
        this.verbose = verbose;
        this.validationType = Objects.requireNonNull(validationType);
        this.compareResults = compareResults;
        formatter = createTableFormatter(id, formatterFactoryClass, formatterConfig, writer, validationType);
        this.invalidString = formatterConfig.getInvalidString();
    }

    public ValidationFormatterCsvMultilineWriter(String id, Class<? extends TableFormatterFactory> formatterFactoryClass,
                                            Writer writer, boolean verbose, ValidationType validationType, boolean compareResults) {
        this(id, formatterFactoryClass, TableFormatterConfig.load(), writer, verbose, validationType, compareResults);
    }

    protected Column[] getColumns() {
        Column[] columns = new Column[] {
            new Column("id"),
            new Column("characteristic"),
            new Column("value")
        };
        if (compareResults) {
            columns = ArrayUtils.add(columns, new Column("value" + POST_COMPUTATION_SUFFIX));
        }
        return columns;
    }

    @Override
    protected void writeBranch(Validated<BranchData> v, Validated<BranchData> validatedFlow, boolean found, boolean writeValues) throws IOException {
        String branchId = v.data().getId();
        write(branchId, NETWORK_P1, found, validatedFlow, writeValues, v, BranchData::getP1);
        write(branchId, EXPECTED_P1, found, validatedFlow, writeValues, v, BranchData::getComputedP1);
        write(branchId, NETWORK_Q1, found, validatedFlow, writeValues, v, BranchData::getQ1);
        write(branchId, EXPECTED_Q1, found, validatedFlow, writeValues, v, BranchData::getComputedQ1);
        write(branchId, NETWORK_P2, found, validatedFlow, writeValues, v, BranchData::getP2);
        write(branchId, EXPECTED_P2, found, validatedFlow, writeValues, v, BranchData::getComputedP2);
        write(branchId, NETWORK_Q2, found, validatedFlow, writeValues, v, BranchData::getQ2);
        write(branchId, EXPECTED_Q2, found, validatedFlow, writeValues, v, BranchData::getComputedQ2);
        if (verbose) {
            write(branchId, "r", found, validatedFlow, writeValues, v, BranchData::getR);
            write(branchId, "x", found, validatedFlow, writeValues, v, BranchData::getX);
            write(branchId, "g1", found, validatedFlow, writeValues, v, BranchData::getG1);
            write(branchId, "g2", found, validatedFlow, writeValues, v, BranchData::getG2);
            write(branchId, "b1", found, validatedFlow, writeValues, v, BranchData::getB1);
            write(branchId, "b2", found, validatedFlow, writeValues, v, BranchData::getB2);
            write(branchId, "rho1", found, validatedFlow, writeValues, v, BranchData::getRho1);
            write(branchId, "rho2", found, validatedFlow, writeValues, v, BranchData::getRho2);
            write(branchId, "alpha1", found, validatedFlow, writeValues, v, BranchData::getAlpha1);
            write(branchId, "alpha2", found, validatedFlow, writeValues, v, BranchData::getAlpha2);
            write(branchId, "u1", found, validatedFlow, writeValues, v, BranchData::getU1);
            write(branchId, "u2", found, validatedFlow, writeValues, v, BranchData::getU2);
            write(branchId, THETA1, found, validatedFlow, writeValues, v, BranchData::getTheta1);
            write(branchId, THETA2, found, validatedFlow, writeValues, v, BranchData::getTheta2);
            write(branchId, "z", found, validatedFlow, writeValues, v, BranchData::getZ);
            write(branchId, "y", found, validatedFlow, writeValues, v, BranchData::getY);
            write(branchId, "ksi", found, validatedFlow, writeValues, v, BranchData::getKsi);
            write(branchId, "phaseAngleClock", found, validatedFlow, writeValues, v, BranchData::getPhaseAngleClock);
            write(branchId, CONNECTED + "1", found, validatedFlow, writeValues, v, BranchData::isConnected1);
            write(branchId, CONNECTED + "2", found, validatedFlow, writeValues, v, BranchData::isConnected2);
            write(branchId, MAIN_COMPONENT + "1", found, validatedFlow, writeValues, v, BranchData::isMainComponent1);
            write(branchId, MAIN_COMPONENT + "2", found, validatedFlow, writeValues, v, BranchData::isMainComponent2);
            writeValidation(branchId, found, validatedFlow, writeValues, v);
        }
    }

    @Override
    protected void writeGenerator(Validated<GeneratorData> v, Validated<GeneratorData> validatedGenerator, boolean found, boolean writeValues) throws IOException {
        String generatorId = v.data().generatorId();
        write(generatorId, "p", found, validatedGenerator, writeValues, v, (GeneratorData d) -> -d.p());
        write(generatorId, "q", found, validatedGenerator, writeValues, v, (GeneratorData d) -> -d.q());
        write(generatorId, "v", found, validatedGenerator, writeValues, v, GeneratorData::v);
        write(generatorId, "targetP", found, validatedGenerator, writeValues, v, GeneratorData::targetP);
        write(generatorId, "targetQ", found, validatedGenerator, writeValues, v, GeneratorData::targetQ);
        write(generatorId, "targetV", found, validatedGenerator, writeValues, v, GeneratorData::targetV);
        write(generatorId, "expectedP", found, validatedGenerator, writeValues, v, GeneratorData::expectedP);
        if (verbose) {
            write(generatorId, CONNECTED, found, validatedGenerator, writeValues, v, GeneratorData::connected);
            write(generatorId, "regulationMode", found, validatedGenerator, writeValues, v, GeneratorData::regulationMode);
            write(generatorId, "regulating", found, validatedGenerator, writeValues, v, GeneratorData::regulating);
            write(generatorId, "minP", found, validatedGenerator, writeValues, v, GeneratorData::minP);
            write(generatorId, "maxP", found, validatedGenerator, writeValues, v, GeneratorData::maxP);
            write(generatorId, "minQ", found, validatedGenerator, writeValues, v, GeneratorData::minQ);
            write(generatorId, "maxQ", found, validatedGenerator, writeValues, v, GeneratorData::maxQ);
            write(generatorId, MAIN_COMPONENT, found, validatedGenerator, writeValues, v, GeneratorData::mainComponent);
            writeValidation(generatorId, found, validatedGenerator, writeValues, v);
        }
    }

    @Override
    protected void writeBus(Validated<BusData> v, Validated<BusData> validatedBus, boolean found, boolean writeValues) throws IOException {
        String busId = v.data().busId();
        write(busId, "incomingP", found, validatedBus, writeValues, v, BusData::incomingP);
        write(busId, "incomingQ", found, validatedBus, writeValues, v, BusData::incomingQ);
        write(busId, "loadP", found, validatedBus, writeValues, v, BusData::loadP);
        write(busId, "loadQ", found, validatedBus, writeValues, v, BusData::loadQ);
        if (verbose) {
            write(busId, "genP", found, validatedBus, writeValues, v, BusData::genP);
            write(busId, "genQ", found, validatedBus, writeValues, v, BusData::genQ);
            write(busId, "batP", found, validatedBus, writeValues, v, BusData::batP);
            write(busId, "batQ", found, validatedBus, writeValues, v, BusData::batQ);
            write(busId, "shuntP", found, validatedBus, writeValues, v, BusData::shuntP);
            write(busId, "shuntQ", found, validatedBus, writeValues, v, BusData::shuntQ);
            write(busId, "svcP", found, validatedBus, writeValues, v, BusData::svcP);
            write(busId, "svcQ", found, validatedBus, writeValues, v, BusData::svcQ);
            write(busId, "vscCSP", found, validatedBus, writeValues, v, BusData::vscCSP);
            write(busId, "vscCSQ", found, validatedBus, writeValues, v, BusData::vscCSQ);
            write(busId, "lineP", found, validatedBus, writeValues, v, BusData::lineP);
            write(busId, "lineQ", found, validatedBus, writeValues, v, BusData::lineQ);
            write(busId, "boundaryLineP", found, validatedBus, writeValues, v, BusData::boundaryLineP);
            write(busId, "boundaryLineQ", found, validatedBus, writeValues, v, BusData::boundaryLineQ);
            write(busId, "twtP", found, validatedBus, writeValues, v, BusData::twtP);
            write(busId, "twtQ", found, validatedBus, writeValues, v, BusData::twtQ);
            write(busId, "tltP", found, validatedBus, writeValues, v, BusData::tltP);
            write(busId, "tltQ", found, validatedBus, writeValues, v, BusData::tltQ);
            write(busId, MAIN_COMPONENT, found, validatedBus, writeValues, v, BusData::mainComponent);
            writeValidation(busId, found, validatedBus, writeValues, v);
        }
    }

    @Override
    protected void writeSvc(Validated<SvcData> v, Validated<SvcData> validatedSvc, boolean found, boolean writeValues) throws IOException {
        String svcId = v.data().svcId();
        write(svcId, "p", found, validatedSvc, writeValues, v, (SvcData d) -> -d.p());
        write(svcId, "q", found, validatedSvc, writeValues, v, (SvcData d) -> -d.q());
        write(svcId, "vControlled", found, validatedSvc, writeValues, v, SvcData::vControlled);
        write(svcId, "vController", found, validatedSvc, writeValues, v, SvcData::vController);
        write(svcId, NOMINAL_V, found, validatedSvc, writeValues, v, SvcData::nominalVcontroller);
        write(svcId, "reactivePowerSetpoint", found, validatedSvc, writeValues, v, SvcData::reactivePowerSetpoint);
        write(svcId, "voltageSetpoint", found, validatedSvc, writeValues, v, SvcData::voltageSetpoint);
        if (verbose) {
            write(svcId, CONNECTED, found, validatedSvc, writeValues, v, SvcData::connected);
            write(svcId, "regulationMode", found, validatedSvc, writeValues, v, (SvcData d) -> d.regulationMode() != null ? d.regulationMode().name() : "");
            write(svcId, "regulating", found, validatedSvc, writeValues, v, SvcData::regulating);
            write(svcId, "bMin", found, validatedSvc, writeValues, v, SvcData::bMin);
            write(svcId, "bMax", found, validatedSvc, writeValues, v, SvcData::bMax);
            write(svcId, MAIN_COMPONENT, found, validatedSvc, writeValues, v, SvcData::mainComponent);
            writeValidation(svcId, found, validatedSvc, writeValues, v);
        }
    }

    protected void writeShunt(Validated<ShuntData> v,
                              Validated<ShuntData> validatedShunt, boolean found, boolean writeValues) throws IOException {
        String shuntId = v.data().shuntId();
        write(shuntId, "q", found, validatedShunt, writeValues, v, ShuntData::q);
        write(shuntId, "expectedQ", found, validatedShunt, writeValues, v, ShuntData::expectedQ);
        if (verbose) {
            write(shuntId, "p", found, validatedShunt, writeValues, v, ShuntData::p);
            write(shuntId, "currentSectionCount", found, validatedShunt, writeValues, v, ShuntData::currentSectionCount);
            write(shuntId, "maximumSectionCount", found, validatedShunt, writeValues, v, ShuntData::maximumSectionCount);
            write(shuntId, "bPerSection", found, validatedShunt, writeValues, v, ShuntData::bPerSection);
            write(shuntId, "v", found, validatedShunt, writeValues, v, ShuntData::v);
            write(shuntId, CONNECTED, found, validatedShunt, writeValues, v, ShuntData::connected);
            write(shuntId, "qMax", found, validatedShunt, writeValues, v, ShuntData::qMax);
            write(shuntId, NOMINAL_V, found, validatedShunt, writeValues, v, ShuntData::nominalV);
            write(shuntId, MAIN_COMPONENT, found, validatedShunt, writeValues, v, ShuntData::mainComponent);
            writeValidation(shuntId, found, validatedShunt, writeValues, v);
        }
    }

    @Override
    protected void writeT2wt(Validated<TransformerData> v, Validated<TransformerData> twtData, boolean found, boolean writeValues) throws IOException {
        String twtId = v.data().twtId();
        write(twtId, "error", found, twtData, writeValues, v, TransformerData::error);
        write(twtId, "upIncrement", found, twtData, writeValues, v, TransformerData::upIncrement);
        write(twtId, "downIncrement", found, twtData, writeValues, v, TransformerData::downIncrement);
        if (verbose) {
            write(twtId, "rho", found, twtData, writeValues, v, TransformerData::rho);
            write(twtId, "rhoPreviousStep", found, twtData, writeValues, v, TransformerData::rhoPreviousStep);
            write(twtId, "rhoNextStep", found, twtData, writeValues, v, TransformerData::rhoNextStep);
            write(twtId, "tapPosition", found, twtData, writeValues, v, TransformerData::tapPosition);
            write(twtId, "lowTapPosition", found, twtData, writeValues, v, TransformerData::lowTapPosition);
            write(twtId, "highTapPosition", found, twtData, writeValues, v, TransformerData::highTapPosition);
            write(twtId, "tapChangerTargetV", found, twtData, writeValues, v, TransformerData::targetV);
            write(twtId, "regulatedSide", found, twtData, writeValues, v, (TransformerData d) -> d.regulatedSide() != null ? d.regulatedSide().name() : invalidString);
            write(twtId, "v", found, twtData, writeValues, v, TransformerData::v);
            write(twtId, CONNECTED, found, twtData, writeValues, v, TransformerData::connected);
            write(twtId, MAIN_COMPONENT, found, twtData, writeValues, v, TransformerData::mainComponent);
            writeValidation(twtId, found, twtData, writeValues, v);
        }
    }

    @Override
    protected void writeT3wt(Validated<TwtData> v, Validated<TwtData> validatedTwt, boolean found, boolean writeValues) throws IOException {
        String twtId = v.data().getId();
        write(twtId, NETWORK_P1, found, validatedTwt, writeValues, v, ThreeSides.ONE, TwtData::getP);
        write(twtId, EXPECTED_P1, found, validatedTwt, writeValues, v, ThreeSides.ONE, TwtData::getComputedP);
        write(twtId, NETWORK_Q1, found, validatedTwt, writeValues, v, ThreeSides.ONE, TwtData::getQ);
        write(twtId, EXPECTED_Q1, found, validatedTwt, writeValues, v, ThreeSides.ONE, TwtData::getComputedQ);
        write(twtId, NETWORK_P2, found, validatedTwt, writeValues, v, ThreeSides.TWO, TwtData::getP);
        write(twtId, EXPECTED_P2, found, validatedTwt, writeValues, v, ThreeSides.TWO, TwtData::getComputedP);
        write(twtId, NETWORK_Q2, found, validatedTwt, writeValues, v, ThreeSides.TWO, TwtData::getQ);
        write(twtId, EXPECTED_Q2, found, validatedTwt, writeValues, v, ThreeSides.TWO, TwtData::getComputedQ);
        write(twtId, NETWORK_P3, found, validatedTwt, writeValues, v, ThreeSides.THREE, TwtData::getP);
        write(twtId, EXPECTED_P3, found, validatedTwt, writeValues, v, ThreeSides.THREE, TwtData::getComputedP);
        write(twtId, NETWORK_Q3, found, validatedTwt, writeValues, v, ThreeSides.THREE, TwtData::getQ);
        write(twtId, EXPECTED_Q3, found, validatedTwt, writeValues, v, ThreeSides.THREE, TwtData::getComputedQ);
        if (verbose) {
            write(twtId, "u1", found, validatedTwt, writeValues, v, ThreeSides.ONE, TwtData::getU);
            write(twtId, "u2", found, validatedTwt, writeValues, v, ThreeSides.TWO, TwtData::getU);
            write(twtId, "u3", found, validatedTwt, writeValues, v, ThreeSides.THREE, TwtData::getU);
            write(twtId, "starU", found, validatedTwt, writeValues, v, TwtData::getStarU);
            write(twtId, THETA1, found, validatedTwt, writeValues, v, ThreeSides.ONE, TwtData::getTheta);
            write(twtId, THETA2, found, validatedTwt, writeValues, v, ThreeSides.TWO, TwtData::getTheta);
            write(twtId, THETA3, found, validatedTwt, writeValues, v, ThreeSides.THREE, TwtData::getTheta);
            write(twtId, "starTheta", found, validatedTwt, writeValues, v, TwtData::getStarTheta);
            write(twtId, "g11", found, validatedTwt, writeValues, v, ThreeSides.ONE, TwtData::getG1);
            write(twtId, "b11", found, validatedTwt, writeValues, v, ThreeSides.ONE, TwtData::getB1);
            write(twtId, "g12", found, validatedTwt, writeValues, v, ThreeSides.ONE, TwtData::getG2);
            write(twtId, "b12", found, validatedTwt, writeValues, v, ThreeSides.ONE, TwtData::getB2);
            write(twtId, "g21", found, validatedTwt, writeValues, v, ThreeSides.TWO, TwtData::getG1);
            write(twtId, "b21", found, validatedTwt, writeValues, v, ThreeSides.TWO, TwtData::getB1);
            write(twtId, "g22", found, validatedTwt, writeValues, v, ThreeSides.TWO, TwtData::getG2);
            write(twtId, "b22", found, validatedTwt, writeValues, v, ThreeSides.TWO, TwtData::getB2);
            write(twtId, "g31", found, validatedTwt, writeValues, v, ThreeSides.THREE, TwtData::getG1);
            write(twtId, "b31", found, validatedTwt, writeValues, v, ThreeSides.THREE, TwtData::getB1);
            write(twtId, "g32", found, validatedTwt, writeValues, v, ThreeSides.THREE, TwtData::getG2);
            write(twtId, "b32", found, validatedTwt, writeValues, v, ThreeSides.THREE, TwtData::getB2);
            write(twtId, "r1", found, validatedTwt, writeValues, v, ThreeSides.ONE, TwtData::getR);
            write(twtId, "r2", found, validatedTwt, writeValues, v, ThreeSides.TWO, TwtData::getR);
            write(twtId, "r3", found, validatedTwt, writeValues, v, ThreeSides.THREE, TwtData::getR);
            write(twtId, "x1", found, validatedTwt, writeValues, v, ThreeSides.ONE, TwtData::getX);
            write(twtId, "x2", found, validatedTwt, writeValues, v, ThreeSides.TWO, TwtData::getX);
            write(twtId, "x3", found, validatedTwt, writeValues, v, ThreeSides.THREE, TwtData::getX);
            write(twtId, "ratedU1", found, validatedTwt, writeValues, v, ThreeSides.ONE, TwtData::getRatedU);
            write(twtId, "ratedU2", found, validatedTwt, writeValues, v, ThreeSides.TWO, TwtData::getRatedU);
            write(twtId, "ratedU3", found, validatedTwt, writeValues, v, ThreeSides.THREE, TwtData::getRatedU);
            write(twtId, "phaseAngleClock2", found, validatedTwt, writeValues, v, TwtData::getPhaseAngleClock2);
            write(twtId, "phaseAngleClock3", found, validatedTwt, writeValues, v, TwtData::getPhaseAngleClock3);
            write(twtId, "ratedU0", found, validatedTwt, writeValues, v, TwtData::getRatedU0);
            write(twtId, CONNECTED + "1", found, validatedTwt, writeValues, v, ThreeSides.ONE, TwtData::isConnected);
            write(twtId, CONNECTED + "2", found, validatedTwt, writeValues, v, ThreeSides.TWO, TwtData::isConnected);
            write(twtId, CONNECTED + "3", found, validatedTwt, writeValues, v, ThreeSides.THREE, TwtData::isConnected);
            write(twtId, MAIN_COMPONENT + "1", found, validatedTwt, writeValues, v, ThreeSides.ONE, TwtData::isMainComponent);
            write(twtId, MAIN_COMPONENT + "2", found, validatedTwt, writeValues, v, ThreeSides.TWO, TwtData::isMainComponent);
            write(twtId, MAIN_COMPONENT + "3", found, validatedTwt, writeValues, v, ThreeSides.THREE, TwtData::isMainComponent);
            writeValidation(twtId, found, validatedTwt, writeValues, v);
        }
    }

    private <T> void write(String id, String label, boolean found, Validated<T> stored, boolean writeValues, Validated<T> v,
                           ToDoubleFunction<T> getter) throws IOException {
        write(id, label, found, getter.applyAsDouble(stored.data()), writeValues, getter.applyAsDouble(v.data()));
    }

    private <T> void write(String id, String label, boolean found, Validated<T> stored, boolean writeValues, Validated<T> v,
                           ToIntFunction<T> getter) throws IOException {
        write(id, label, found, getter.applyAsInt(stored.data()), writeValues, getter.applyAsInt(v.data()));
    }

    private <T> void write(String id, String label, boolean found, Validated<T> stored, boolean writeValues, Validated<T> v,
                           Predicate<T> getter) throws IOException {
        write(id, label, found, getter.test(stored.data()), writeValues, getter.test(v.data()));
    }

    private <T> void write(String id, String label, boolean found, Validated<T> stored, boolean writeValues, Validated<T> v,
                           Function<T, String> getter) throws IOException {
        write(id, label, found, getter.apply(stored.data()), writeValues, getter.apply(v.data()));
    }

    private void write(String id, String label, boolean found, Validated<TwtData> stored, boolean writeValues, Validated<TwtData> v,
                       ThreeSides side, ToDoubleBiFunction<TwtData, ThreeSides> getter) throws IOException {
        write(id, label, found, getter.applyAsDouble(stored.data(), side), writeValues, getter.applyAsDouble(v.data(), side));
    }

    private void write(String id, String label, boolean found, Validated<TwtData> stored, boolean writeValues, Validated<TwtData> v,
                       ThreeSides side, BiPredicate<TwtData, ThreeSides> getter) throws IOException {
        write(id, label, found, getter.test(stored.data(), side), writeValues, getter.test(v.data(), side));
    }

    private <T> void writeValidation(String id, boolean found, Validated<T> stored, boolean writeValues, Validated<T> v) throws IOException {
        write(id, VALIDATION, found, getValidated(stored.validated()), writeValues, getValidated(v.validated()));
    }

    private void write(String id, String label, boolean writeFirst, double first, boolean writeSecond, double second) throws IOException {
        formatter.writeCell(id).writeCell(label);
        if (compareResults) {
            formatter = writeFirst ? formatter.writeCell(first) : formatter.writeEmptyCell();
        }
        formatter = writeSecond ? formatter.writeCell(second) : formatter.writeEmptyCell();
    }

    private void write(String id, String label, boolean writeFirst, int first, boolean writeSecond, int second) throws IOException {
        formatter.writeCell(id).writeCell(label);
        if (compareResults) {
            formatter = writeFirst ? formatter.writeCell(first) : formatter.writeEmptyCell();
        }
        formatter = writeSecond ? formatter.writeCell(second) : formatter.writeEmptyCell();
    }

    private void write(String id, String label, boolean writeFirst, boolean first, boolean writeSecond, boolean second) throws IOException {
        formatter.writeCell(id).writeCell(label);
        if (compareResults) {
            formatter = writeFirst ? formatter.writeCell(first) : formatter.writeEmptyCell();
        }
        formatter = writeSecond ? formatter.writeCell(second) : formatter.writeEmptyCell();
    }

    private void write(String id, String label, boolean writeFirst, String first, boolean writeSecond, String second) throws IOException {
        formatter.writeCell(id).writeCell(label);
        if (compareResults) {
            formatter = writeFirst ? formatter.writeCell(first) : formatter.writeEmptyCell();
        }
        formatter = writeSecond ? formatter.writeCell(second) : formatter.writeEmptyCell();
    }

}
