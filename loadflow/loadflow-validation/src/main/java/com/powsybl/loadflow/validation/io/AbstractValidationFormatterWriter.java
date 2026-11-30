/**
 * Copyright (c) 2017-2018, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.loadflow.validation.io;

import com.powsybl.commons.io.table.Column;
import com.powsybl.commons.io.table.TableFormatter;
import com.powsybl.commons.io.table.TableFormatterConfig;
import com.powsybl.commons.io.table.TableFormatterFactory;
import com.powsybl.iidm.network.util.BranchData;
import com.powsybl.iidm.network.util.TwtData;
import com.powsybl.loadflow.validation.ValidationType;
import com.powsybl.loadflow.validation.data.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.Writer;
import java.lang.reflect.InvocationTargetException;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 *
 * @author Massimo Ferraro {@literal <massimo.ferraro@techrain.it>}
 */
public abstract class AbstractValidationFormatterWriter implements ValidationWriter {

    private static final Logger LOGGER = LoggerFactory.getLogger(AbstractValidationFormatterWriter.class);

    protected static final String SUCCESS = "success";
    protected static final String FAIL = "fail";
    protected static final String VALIDATION = "validation";
    protected static final String CONNECTED = "connected";
    protected static final String MAIN_COMPONENT = "mainComponent";
    protected static final String POST_COMPUTATION_SUFFIX = "_postComp";
    protected static final String NOMINAL_V = "nominalV";
    protected static final String NETWORK_P1 = "network_p1";
    protected static final String EXPECTED_P1 = "expected_p1";
    protected static final String NETWORK_Q1 = "network_q1";
    protected static final String EXPECTED_Q1 = "expected_q1";
    protected static final String NETWORK_P2 = "network_p2";
    protected static final String EXPECTED_P2 = "expected_p2";
    protected static final String NETWORK_Q2 = "network_q2";
    protected static final String EXPECTED_Q2 = "expected_q2";
    protected static final String NETWORK_P3 = "network_p3";
    protected static final String EXPECTED_P3 = "expected_p3";
    protected static final String NETWORK_Q3 = "network_q3";
    protected static final String EXPECTED_Q3 = "expected_q3";
    protected static final String THETA1 = "theta1";
    protected static final String THETA2 = "theta2";
    protected static final String THETA3 = "theta3";

    protected ValidationType validationType;
    protected boolean compareResults;
    protected TableFormatter formatter;
    protected String invalidString;
    protected boolean preLoadflowValidationCompleted = false;
    private final ElementWriter<BranchData> flowsWriter = new ElementWriter<>("branch", BranchData::getId, BranchData::createEmpty, this::writeBranch);
    private final ElementWriter<GeneratorData> generatorsWriter = new ElementWriter<>("generator", GeneratorData::generatorId, GeneratorData::createEmpty, this::writeGenerator);
    private final ElementWriter<BusData> busesWriter = new ElementWriter<>("bus", BusData::busId, BusData::createEmpty, this::writeBus);
    private final ElementWriter<SvcData> svcsWriter = new ElementWriter<>("svc", SvcData::svcId, SvcData::createEmpty, this::writeSvc);
    private final ElementWriter<ShuntData> shuntsWriter = new ElementWriter<>("shunt", ShuntData::shuntId, ShuntData::createEmpty, this::writeShunt);
    private final ElementWriter<TransformerData> twtsWriter = new ElementWriter<>("twt", TransformerData::twtId, TransformerData::createEmpty, this::writeT2wt);
    private final ElementWriter<TwtData> twts3wWriter = new ElementWriter<>("t3wt", TwtData::getId, TwtData::createEmpty, this::writeT3wt);

    protected TableFormatter createTableFormatter(String id, Class<? extends TableFormatterFactory> formatterFactoryClass,
                                                  TableFormatterConfig formatterConfig, Writer writer, ValidationType validationType) {
        try {
            TableFormatterFactory factory = formatterFactoryClass.getDeclaredConstructor().newInstance();
            return factory.create(writer, id + " " + validationType + " check", formatterConfig, getColumns());
        } catch (InstantiationException | IllegalAccessException | InvocationTargetException |
                 NoSuchMethodException e) {
            throw new IllegalArgumentException(e);
        }
    }

    protected abstract Column[] getColumns();

    protected String getValidated(boolean validated) {
        return validated ? SUCCESS : FAIL;
    }

    @Override
    public void writeBranch(Validated<BranchData> validatedBranchData) throws IOException {
        flowsWriter.write(validatedBranchData);
    }

    protected abstract void writeBranch(Validated<BranchData> v, Validated<BranchData> validatedFlow, boolean found, boolean writeValues) throws IOException;

    @Override
    public void writeGenerator(Validated<GeneratorData> validatedGeneratorData) throws IOException {
        generatorsWriter.write(validatedGeneratorData);
    }

    protected abstract void writeGenerator(Validated<GeneratorData> v, Validated<GeneratorData> validatedGenerator, boolean found, boolean writeValues) throws IOException;

    @Override
    public void writeBus(Validated<BusData> validatedBusData) throws IOException {
        busesWriter.write(validatedBusData);
    }

    protected abstract void writeBus(Validated<BusData> v, Validated<BusData> validatedBus, boolean found, boolean writeValues) throws IOException;

    @Override
    public void writeSvc(Validated<SvcData> validatedSvcData) throws IOException {
        svcsWriter.write(validatedSvcData);
    }

    protected abstract void writeSvc(Validated<SvcData> v, Validated<SvcData> validatedSvc, boolean found, boolean writeValues) throws IOException;

    @Override
    public void writeShunt(Validated<ShuntData> validatedShuntData) throws IOException {
        shuntsWriter.write(validatedShuntData);
    }

    protected abstract void writeShunt(Validated<ShuntData> v, Validated<ShuntData> validatedShunt, boolean found, boolean writeValues) throws IOException;

    @Override
    public void writeT2wt(Validated<TransformerData> validatedT2wtData) throws IOException {
        twtsWriter.write(validatedT2wtData);
    }

    protected abstract void writeT2wt(Validated<TransformerData> v, Validated<TransformerData> twtData, boolean found, boolean writeValues) throws IOException;

    @Override
    public void writeT3wt(Validated<TwtData> validatedTwtData) throws IOException {
        twts3wWriter.write(validatedTwtData);
    }

    protected abstract void writeT3wt(Validated<TwtData> v, Validated<TwtData> validatedTwt, boolean found, boolean writeValues) throws IOException;

    @Override
    public void setValidationCompleted() {
        if (!preLoadflowValidationCompleted) {
            preLoadflowValidationCompleted = true;
            return;
        }
        ElementWriter<?> elementWriter = switch (validationType) {
            case FLOWS -> flowsWriter;
            case GENERATORS -> generatorsWriter;
            case BUSES -> busesWriter;
            case SVCS -> svcsWriter;
            case SHUNTS -> shuntsWriter;
            case TWTS -> twtsWriter;
            case TWTS3W -> twts3wWriter;
        };
        elementWriter.writeStoredData();
    }

    /**
     * Writes one row: current values {@code v}, compared with the values {@code stored} from the pre-computation validation.
     */
    @FunctionalInterface
    private interface RowWriter<T> {
        void write(Validated<T> v, Validated<T> stored, boolean found, boolean writeValues) throws IOException;
    }

    /**
     * Handles the comparison logic common to all element types: without comparison, rows are written right away;
     * with comparison, pre-computation values are stored, then matched by id with the post-computation ones.
     * Elements only present in the pre-computation validation are written by {@link #writeStoredData()}.
     */
    private final class ElementWriter<T> {

        private final String name;
        private final Function<T, String> idGetter;
        private final Function<String, T> emptyFactory;
        private final RowWriter<T> rowWriter;
        private final Map<String, Validated<T>> storedData = new HashMap<>();

        private ElementWriter(String name, Function<T, String> idGetter, Function<String, T> emptyFactory, RowWriter<T> rowWriter) {
            this.name = name;
            this.idGetter = idGetter;
            this.emptyFactory = emptyFactory;
            this.rowWriter = rowWriter;
        }

        private Validated<T> createEmpty(String id) {
            return new Validated<>(emptyFactory.apply(id), false);
        }

        private void write(Validated<T> v) throws IOException {
            Objects.requireNonNull(v);
            String id = idGetter.apply(v.data());
            if (compareResults) {
                if (preLoadflowValidationCompleted) {
                    boolean found = storedData.containsKey(id);
                    Validated<T> stored = found ? storedData.get(id) : createEmpty(id);
                    rowWriter.write(v, stored, found, true);
                    storedData.remove(id);
                } else {
                    storedData.put(id, v);
                }
            } else {
                rowWriter.write(v, createEmpty(id), false, true);
            }
        }

        private void writeStoredData() {
            storedData.values().forEach(stored -> {
                String id = idGetter.apply(stored.data());
                try {
                    rowWriter.write(createEmpty(id), stored, true, false);
                } catch (IOException e) {
                    LOGGER.error("Error writing data of {} {}: {}", name, id, e.getMessage());
                }
            });
            storedData.clear();
        }
    }

    @Override
    public void close() throws IOException {
        formatter.close();
    }

}
