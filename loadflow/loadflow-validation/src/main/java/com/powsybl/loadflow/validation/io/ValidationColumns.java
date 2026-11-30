/**
 * Copyright (c) 2026, Artelys (http://www.artelys.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.loadflow.validation.io;

import com.powsybl.loadflow.validation.data.Validated;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;
import java.util.function.ToIntFunction;
import java.util.stream.Stream;

/**
 * The columns of a validation table for one element type: the columns always written, then the columns only written in
 * verbose mode. Both the single-line and the multiline writers are generated from it.
 *
 * @param <T> the type of the element data
 *
 * @author Damien Jeandemange {@literal <damien.jeandemange at artelys.com>}
 */
public final class ValidationColumns<T> {

    private final Function<T, String> idGetter;
    private final List<ValidationColumn<T>> columns;
    private final List<ValidationColumn<T>> verboseColumns;
    private final List<ValidationColumn<T>> singleLineColumns;
    private final List<ValidationColumn<T>> singleLineVerboseColumns;

    private ValidationColumns(Function<T, String> idGetter, List<ValidationColumn<T>> columns, List<ValidationColumn<T>> verboseOnlyColumns) {
        this.idGetter = Objects.requireNonNull(idGetter);
        this.columns = List.copyOf(columns);
        this.verboseColumns = Stream.concat(columns.stream(), verboseOnlyColumns.stream()).toList();
        this.singleLineColumns = this.columns.stream().filter(ValidationColumn::inSingleLineTable).toList();
        this.singleLineVerboseColumns = verboseColumns.stream().filter(ValidationColumn::inSingleLineTable).toList();
    }

    public String id(T data) {
        return idGetter.apply(data);
    }

    /**
     * Columns of the multiline table, in order.
     */
    public List<ValidationColumn<T>> multilineColumns(boolean verbose) {
        return verbose ? verboseColumns : columns;
    }

    /**
     * Columns of the single-line table, in order (without the id column).
     */
    public List<ValidationColumn<T>> singleLineColumns(boolean verbose) {
        return verbose ? singleLineVerboseColumns : singleLineColumns;
    }

    static <T> Builder<T> builder(Function<T, String> idGetter) {
        return new Builder<>(idGetter);
    }

    static final class Builder<T> {

        private final Function<T, String> idGetter;
        private final List<ValidationColumn<T>> columns = new ArrayList<>();
        private final List<ValidationColumn<T>> verboseOnlyColumns = new ArrayList<>();
        private boolean verbose = false;

        private Builder(Function<T, String> idGetter) {
            this.idGetter = idGetter;
        }

        /**
         * The columns added after this call are only written in verbose mode.
         */
        Builder<T> verbose() {
            verbose = true;
            return this;
        }

        Builder<T> doubleColumn(String name, ToDoubleFunction<T> getter) {
            return add(new ValidationColumn<>(name, true, (formatter, v) -> formatter.writeCell(getter.applyAsDouble(v.data()))));
        }

        /**
         * A column only written in the multiline table.
         */
        Builder<T> multilineOnlyDoubleColumn(String name, ToDoubleFunction<T> getter) {
            return add(new ValidationColumn<>(name, false, (formatter, v) -> formatter.writeCell(getter.applyAsDouble(v.data()))));
        }

        Builder<T> intColumn(String name, ToIntFunction<T> getter) {
            return add(new ValidationColumn<>(name, true, (formatter, v) -> formatter.writeCell(getter.applyAsInt(v.data()))));
        }

        Builder<T> booleanColumn(String name, Predicate<T> getter) {
            return add(new ValidationColumn<>(name, true, (formatter, v) -> formatter.writeCell(getter.test(v.data()))));
        }

        Builder<T> stringColumn(String name, Function<T, String> getter) {
            return add(new ValidationColumn<>(name, true, (formatter, v) -> formatter.writeCell(getter.apply(v.data()))));
        }

        /**
         * The validation result column, "success" or "fail".
         */
        Builder<T> validationColumn() {
            return add(new ValidationColumn<>(AbstractValidationFormatterWriter.VALIDATION, true, (formatter, v) -> formatter.writeCell(getValidated(v))));
        }

        ValidationColumns<T> build() {
            return new ValidationColumns<>(idGetter, columns, verboseOnlyColumns);
        }

        private Builder<T> add(ValidationColumn<T> column) {
            (verbose ? verboseOnlyColumns : columns).add(column);
            return this;
        }

        private static String getValidated(Validated<?> v) {
            return v.validated() ? AbstractValidationFormatterWriter.SUCCESS : AbstractValidationFormatterWriter.FAIL;
        }
    }
}
