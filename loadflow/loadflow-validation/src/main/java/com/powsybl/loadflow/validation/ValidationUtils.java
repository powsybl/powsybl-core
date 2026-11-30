/**
 * Copyright (c) 2017-2018, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.loadflow.validation;

import com.powsybl.commons.config.ConfigurationException;
import com.powsybl.iidm.network.Bus;
import com.powsybl.iidm.network.Identifiable;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.Terminal;
import com.powsybl.loadflow.validation.data.Validated;
import com.powsybl.loadflow.validation.io.ValidationWriter;
import com.powsybl.loadflow.validation.io.ValidationWriterFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 *
 * @author Massimo Ferraro {@literal <massimo.ferraro@techrain.eu>}
 * @author Samir Romdhani {@literal <samir.romdhani at rte-france.com>}
 */
public final class ValidationUtils {

    public static final String VALIDATION_ERROR = "validation error";
    public static final String VALIDATION_WARNING = "validation warning";

    private ValidationUtils() {
    }

    public static ValidationWriter createValidationWriter(String id, ValidationConfig config, Writer writer, ValidationType validationType) {
        Objects.requireNonNull(id);
        Objects.requireNonNull(config);
        Objects.requireNonNull(writer);
        Objects.requireNonNull(validationType);
        try {
            ValidationWriterFactory factory = config.getValidationOutputWriter().getValidationWriterFactory().getDeclaredConstructor().newInstance();
            return factory.create(id, config.getTableFormatterFactory(), writer, config.isVerbose(), validationType, config.isCompareResults());
        } catch (InstantiationException | IllegalAccessException | InvocationTargetException | NoSuchMethodException e) {
            throw new ConfigurationException(e);
        }
    }

    public static boolean areNaN(ValidationConfig config, float... values) {
        Objects.requireNonNull(config);
        if (config.areOkMissingValues()) {
            return false;
        }
        boolean areNaN = false;
        for (float value : values) {
            if (Float.isNaN(value)) {
                areNaN = true;
                break;
            }
        }
        return areNaN;
    }

    public static boolean areNaN(ValidationConfig config, double... values) {
        Objects.requireNonNull(config);
        if (config.areOkMissingValues()) {
            return false;
        }
        boolean areNaN = false;
        for (double value : values) {
            if (Double.isNaN(value)) {
                areNaN = true;
                break;
            }
        }
        return areNaN;
    }

    public static boolean boundedWithin(double lowerBound, double upperBound, double value, double margin) {
        if (Double.isNaN(value)
                || Double.isNaN(lowerBound) && Double.isNaN(upperBound)) {
            return false;
        }
        if (Double.isNaN(lowerBound)) {
            return value - margin <= upperBound;
        }
        if (Double.isNaN(upperBound)) {
            return value + margin >= lowerBound;
        }
        return value + margin >= lowerBound && value - margin <= upperBound;
    }

    public static boolean isMainComponent(ValidationConfig config, boolean mainComponent) {
        Objects.requireNonNull(config);
        return !config.isCheckMainComponentOnly() || mainComponent;
    }

    public record TerminalState(double v, boolean connected, boolean mainComponent) { }

    public static TerminalState getTerminalState(Terminal terminal) {
        Objects.requireNonNull(terminal);
        Bus bus = terminal.getBusView().getBus();
        Bus connectableBus = terminal.getBusView().getConnectableBus();
        boolean connected = bus != null;
        boolean connectableMainComponent = connectableBus != null && connectableBus.isInMainConnectedComponent();
        boolean mainComponent = connected ? bus.isInMainConnectedComponent() : connectableMainComponent;
        double v = connected ? bus.getV() : Double.NaN;
        return new TerminalState(v, connected, mainComponent);
    }

    public static boolean isNaNOrZero(double value, double threshold) {
        return Double.isNaN(value) || Math.abs(value) <= threshold;
    }

    public static boolean isOutsideTolerance(double actual, double expected, double threshold) {
        return Math.abs(actual - expected) > threshold;
    }

    public static boolean isOutsideOrAtTolerance(double actual, double expected, double threshold) {
        return Math.abs(actual - expected) >= threshold;
    }

    public static boolean isConnectedAndMainComponent(boolean connected, boolean mainComponent, ValidationConfig config) {
        Objects.requireNonNull(config);
        return connected && isMainComponent(config, mainComponent);
    }

    /**
     * Checks an element (or a whole network), writing the results with the given validation writer.
     */
    @FunctionalInterface
    interface Check<E> {
        boolean check(E element, ValidationConfig config, ValidationWriter writer);
    }

    @FunctionalInterface
    interface ValidatedWriter<T> {
        void write(Validated<T> validated) throws IOException;
    }

    static boolean check(Network network, ValidationConfig config, Path file, ValidationType type, Check<Network> check) throws IOException {
        Objects.requireNonNull(network);
        Objects.requireNonNull(config);
        Objects.requireNonNull(file);
        try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            return check(network, config, writer, type, check);
        }
    }

    static boolean check(Network network, ValidationConfig config, Writer writer, ValidationType type, Check<Network> check) {
        return check(network, Network::getId, config, writer, type, check);
    }

    /**
     * Checks an element, writing the results to {@code writer} in a table identified by the element id.
     */
    static <E> boolean check(E element, Function<E, String> idGetter, ValidationConfig config, Writer writer, ValidationType type, Check<E> check) {
        Objects.requireNonNull(element);
        Objects.requireNonNull(config);
        Objects.requireNonNull(writer);
        try (ValidationWriter validationWriter = createValidationWriter(idGetter.apply(element), config, writer, type)) {
            return check.check(element, config, validationWriter);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Checks all the elements, sorted by id. All the elements are checked, even after a failure.
     */
    static <E extends Identifiable<?>> boolean checkAll(Stream<E> elements, Predicate<E> check) {
        return elements.sorted(Comparator.comparing(Identifiable::getId))
                .map(check::test)
                .reduce(Boolean::logicalAnd)
                .orElse(true);
    }

    /**
     * Writes a validation result, rethrowing an {@link IOException} as an {@link UncheckedIOException}.
     */
    static <T> void write(ValidatedWriter<T> writer, Validated<T> validated) {
        try {
            writer.write(validated);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

}
