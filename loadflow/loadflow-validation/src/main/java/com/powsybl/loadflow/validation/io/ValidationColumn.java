/**
 * Copyright (c) 2026, Artelys (http://www.artelys.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.loadflow.validation.io;

import com.powsybl.commons.io.table.TableFormatter;
import com.powsybl.loadflow.validation.data.Validated;

import java.io.IOException;
import java.util.Objects;

/**
 * A column of a validation table: its name and how to write the cell of a validated element.
 *
 * @param name               the column name (the "characteristic" in the multiline table)
 * @param inSingleLineTable  whether the column is written in the single-line table
 * @param cellWriter         writes the cell of a validated element
 * @param <T>                the type of the element data
 *
 * @author Damien Jeandemange {@literal <damien.jeandemange at artelys.com>}
 */
public record ValidationColumn<T>(String name, boolean inSingleLineTable, CellWriter<T> cellWriter) {

    /**
     * Writes the cell of a column for a validated element.
     */
    @FunctionalInterface
    public interface CellWriter<T> {
        TableFormatter write(TableFormatter formatter, Validated<T> validated) throws IOException;
    }

    public ValidationColumn {
        Objects.requireNonNull(name);
        Objects.requireNonNull(cellWriter);
    }

    public TableFormatter write(TableFormatter formatter, Validated<T> validated) throws IOException {
        return cellWriter.write(formatter, validated);
    }
}
