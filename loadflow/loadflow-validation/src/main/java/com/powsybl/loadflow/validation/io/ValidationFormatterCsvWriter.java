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
import com.powsybl.loadflow.validation.ValidationType;
import com.powsybl.loadflow.validation.data.ValidationResult;

import java.io.IOException;
import java.io.Writer;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 *
 * @author Massimo Ferraro {@literal <massimo.ferraro@techrain.it>}
 */
public class ValidationFormatterCsvWriter extends AbstractValidationFormatterWriter {

    private final boolean verbose;

    public ValidationFormatterCsvWriter(String id, Class<? extends TableFormatterFactory> formatterFactoryClass,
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

    public ValidationFormatterCsvWriter(String id, Class<? extends TableFormatterFactory> formatterFactoryClass,
                                   Writer writer, boolean verbose, ValidationType validationType, boolean compareResults) {
        this(id, formatterFactoryClass, TableFormatterConfig.load(), writer, verbose, validationType, compareResults);
    }

    @Override
    protected Column[] getColumns() {
        List<? extends ValidationColumn<?>> columns = getValidationColumns().columns(verbose);
        List<Column> tableColumns = new ArrayList<>();
        tableColumns.add(new Column("id"));
        columns.forEach(column -> tableColumns.add(new Column(column.name())));
        if (compareResults) {
            columns.forEach(column -> tableColumns.add(new Column(column.name() + POST_COMPUTATION_SUFFIX)));
        }
        return tableColumns.toArray(new Column[0]);
    }

    @Override
    protected <T> void writeRow(ValidationColumns<T> columns, ValidationResult<T> v, ValidationResult<T> stored, boolean found, boolean writeValues) throws IOException {
        List<ValidationColumn<T>> rowColumns = columns.columns(verbose);
        formatter.writeCell(columns.id(v.data()));
        if (compareResults) {
            writeCells(rowColumns, stored, found);
        }
        writeCells(rowColumns, v, writeValues);
    }

    private <T> void writeCells(List<ValidationColumn<T>> columns, ValidationResult<T> result, boolean writeValues) throws IOException {
        if (writeValues) {
            for (ValidationColumn<T> column : columns) {
                formatter = column.write(formatter, result);
            }
        } else {
            formatter = formatter.writeEmptyCells(columns.size());
        }
    }

}
