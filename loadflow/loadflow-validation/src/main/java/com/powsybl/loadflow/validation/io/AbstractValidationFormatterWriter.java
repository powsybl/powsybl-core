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
import java.util.List;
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
    private final ElementWriter<BranchData> flowsWriter = new ElementWriter<>("branch", ValidationTableColumns.flows(), BranchData::createEmpty);
    private final ElementWriter<GeneratorData> generatorsWriter = new ElementWriter<>("generator", ValidationTableColumns.generators(), GeneratorData::createEmpty);
    private final ElementWriter<BusData> busesWriter = new ElementWriter<>("bus", ValidationTableColumns.buses(), BusData::createEmpty);
    private final ElementWriter<SvcData> svcsWriter = new ElementWriter<>("svc", ValidationTableColumns.svcs(), SvcData::createEmpty);
    private final ElementWriter<ShuntData> shuntsWriter = new ElementWriter<>("shunt", ValidationTableColumns.shunts(), ShuntData::createEmpty);
    private final ElementWriter<TransformerData> twtsWriter = new ElementWriter<>("twt", ValidationTableColumns.twts(() -> invalidString), TransformerData::createEmpty);
    private final ElementWriter<TwtData> twts3wWriter = new ElementWriter<>("t3wt", ValidationTableColumns.twts3w(), TwtData::createEmpty);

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

    /**
     * Names of the columns of the table (without the id column), depending on the validation type.
     */
    protected List<String> getColumnNames(boolean verbose) {
        return getElementWriter().columns.columns(verbose).stream().map(ValidationColumn::name).toList();
    }

    @Override
    public void writeBranch(ValidationResult<BranchData> validatedBranchData) throws IOException {
        flowsWriter.write(validatedBranchData);
    }

    @Override
    public void writeGenerator(ValidationResult<GeneratorData> validatedGeneratorData) throws IOException {
        generatorsWriter.write(validatedGeneratorData);
    }

    @Override
    public void writeBus(ValidationResult<BusData> validatedBusData) throws IOException {
        busesWriter.write(validatedBusData);
    }

    @Override
    public void writeSvc(ValidationResult<SvcData> validatedSvcData) throws IOException {
        svcsWriter.write(validatedSvcData);
    }

    @Override
    public void writeShunt(ValidationResult<ShuntData> validatedShuntData) throws IOException {
        shuntsWriter.write(validatedShuntData);
    }

    @Override
    public void writeT2wt(ValidationResult<TransformerData> validatedT2wtData) throws IOException {
        twtsWriter.write(validatedT2wtData);
    }

    @Override
    public void writeT3wt(ValidationResult<TwtData> validatedTwtData) throws IOException {
        twts3wWriter.write(validatedTwtData);
    }

    /**
     * Writes one element: current values {@code v}, compared with the values {@code stored} from the pre-computation validation.
     *
     * @param found       whether stored values were found for this element (otherwise {@code stored} is an empty placeholder)
     * @param writeValues whether current values are available (otherwise {@code v} is an empty placeholder)
     */
    protected abstract <T> void writeRow(ValidationColumns<T> columns, ValidationResult<T> v, ValidationResult<T> stored, boolean found, boolean writeValues) throws IOException;

    @Override
    public void setValidationCompleted() {
        if (!preLoadflowValidationCompleted) {
            preLoadflowValidationCompleted = true;
            return;
        }
        getElementWriter().writeStoredData();
    }

    private ElementWriter<?> getElementWriter() {
        return switch (validationType) {
            case FLOWS -> flowsWriter;
            case GENERATORS -> generatorsWriter;
            case BUSES -> busesWriter;
            case SVCS -> svcsWriter;
            case SHUNTS -> shuntsWriter;
            case TWTS -> twtsWriter;
            case TWTS3W -> twts3wWriter;
        };
    }

    /**
     * Handles the comparison logic common to all element types: without comparison, rows are written right away;
     * with comparison, pre-computation values are stored, then matched by id with the post-computation ones.
     * Elements only present in the pre-computation validation are written by {@link #writeStoredData()}.
     */
    private final class ElementWriter<T> {

        private final String name;
        private final ValidationColumns<T> columns;
        private final Function<String, T> emptyFactory;
        private final Map<String, ValidationResult<T>> storedData = new HashMap<>();

        private ElementWriter(String name, ValidationColumns<T> columns, Function<String, T> emptyFactory) {
            this.name = name;
            this.columns = columns;
            this.emptyFactory = emptyFactory;
        }

        private ValidationResult<T> createEmpty(String id) {
            return new ValidationResult<>(emptyFactory.apply(id), false);
        }

        private void write(ValidationResult<T> v) throws IOException {
            Objects.requireNonNull(v);
            String id = columns.id(v.data());
            if (compareResults) {
                if (preLoadflowValidationCompleted) {
                    boolean found = storedData.containsKey(id);
                    ValidationResult<T> stored = found ? storedData.get(id) : createEmpty(id);
                    writeRow(columns, v, stored, found, true);
                    storedData.remove(id);
                } else {
                    storedData.put(id, v);
                }
            } else {
                writeRow(columns, v, createEmpty(id), false, true);
            }
        }

        private void writeStoredData() {
            storedData.values().forEach(stored -> {
                String id = columns.id(stored.data());
                try {
                    writeRow(columns, createEmpty(id), stored, true, false);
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
