/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.iidm.network.util;

import com.powsybl.iidm.network.*;
import com.powsybl.iidm.network.regulation.*;
import org.jspecify.annotations.NonNull;

import java.util.List;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.powsybl.iidm.network.regulation.RegulationMode.REACTIVE_POWER;
import static com.powsybl.iidm.network.regulation.RegulationMode.VOLTAGE;
import static com.powsybl.iidm.network.regulation.RegulationMode.VOLTAGE_PER_REACTIVE_POWER;

/**
 * @author Matthieu SAUR {@literal <matthieu.saur at rte-france.com>}
 */
public final class VoltageRegulationUtils {
    private VoltageRegulationUtils() {
        /* This utility class should not be instantiated */
    }

    public static Set<RegulationMode> getSettableRegulationModes(Class<? extends VoltageRegulationHolder<?>> voltageRegulationHolder, boolean isTerminalSet, boolean regulating) {
        if (!regulating) {
            // When the regulation is not set, we ignore the terminal and return all the settable modes
            return Stream.concat(
                    getRemoteSettableRegulationModes(voltageRegulationHolder).stream(),
                    getLocalSettableRegulationModes(voltageRegulationHolder).stream())
                    .collect(Collectors.toSet());
        }
        return isTerminalSet ? getRemoteSettableRegulationModes(voltageRegulationHolder) : getLocalSettableRegulationModes(voltageRegulationHolder);
    }

    private static Set<RegulationMode> getRemoteSettableRegulationModes(Class<? extends VoltageRegulationHolder<?>> voltageRegulationHolder) {
        return switch (voltageRegulationHolder) {
            case Class<?> c when c == Battery.class -> Set.of(VOLTAGE, REACTIVE_POWER);
            case Class<?> c when c == Generator.class -> Set.of(VOLTAGE, REACTIVE_POWER); // REACTIVE_POWER_PER_ACTIVE_POWER not yet supported
            case Class<?> c when c == RatioTapChanger.class -> Set.of(VOLTAGE, REACTIVE_POWER);
            case Class<?> c when c == ShuntCompensator.class -> Set.of(VOLTAGE);
            case Class<?> c when c == StaticVarCompensator.class -> Set.of(VOLTAGE, REACTIVE_POWER, VOLTAGE_PER_REACTIVE_POWER);
            case Class<?> c when c == VscConverterStation.class -> Set.of(VOLTAGE, REACTIVE_POWER);
            case Class<?> c when c == VoltageSourceConverter.class -> Set.of(VOLTAGE, REACTIVE_POWER);
            default -> throwError(voltageRegulationHolder);
        };
    }

    private static Set<RegulationMode> getLocalSettableRegulationModes(Class<? extends VoltageRegulationHolder<?>> voltageRegulationHolder) {
        return switch (voltageRegulationHolder) {
            case Class<?> c when c == Battery.class -> Set.of(VOLTAGE);
            case Class<?> c when c == Generator.class -> Set.of(VOLTAGE); // REACTIVE_POWER_PER_ACTIVE_POWER not yet supported
            case Class<?> c when c == RatioTapChanger.class -> Set.of();
            case Class<?> c when c == ShuntCompensator.class -> Set.of(VOLTAGE);
            case Class<?> c when c == StaticVarCompensator.class -> Set.of(VOLTAGE, REACTIVE_POWER, VOLTAGE_PER_REACTIVE_POWER);
            case Class<?> c when c == VscConverterStation.class -> Set.of(VOLTAGE);
            case Class<?> c when c == VoltageSourceConverter.class -> Set.of(VOLTAGE);
            default -> throwError(voltageRegulationHolder);
        };
    }

    private static Set<RegulationMode> throwError(Class<? extends VoltageRegulationHolder<?>> voltageRegulationHolder) {
        throw new IllegalArgumentException(voltageRegulationHolder.getSimpleName() + " class cannot be used with VoltageRegulation");
    }

    public static <T extends VoltageRegulationHolderAdder<T>> void createSvcVoltageRegulationBackwardCompatibility(StaticVarCompensatorAdder adder,
                                                                                                                   RegulationMode regulationMode,
                                                                                                                   double targetV,
                                                                                                                   double targetQ,
                                                                                                                   Boolean regulating,
                                                                                                                   Terminal terminal) {
        if (regulationMode != null && regulating != null) {
            VoltageRegulationAdder<StaticVarCompensatorAdder> vrAdder = adder.newVoltageRegulation()
                .withMode(regulationMode);
            double targetValue = Double.NaN;
            if (regulationMode == VOLTAGE) {
                if (terminal != null) {
                    targetValue = targetV;
                } else {
                    adder.setLocalTargetV(targetV);
                }
                adder.setLocalTargetQ(targetQ);
            } else if (regulationMode == REACTIVE_POWER) {
                if (terminal != null) {
                    targetValue = targetQ;
                } else {
                    adder.setLocalTargetQ(targetQ);
                }
                adder.setLocalTargetV(targetV);
            }
            vrAdder.withTerminal(terminal)
                .withTargetValue(targetValue)
                .withRegulating(regulating)
                .add();
        } else {
            adder.newVoltageRegulation()
                .withMode(VOLTAGE)
                .withRegulating(false)
                .add();
            adder.setLocalTargetV(targetV);
            adder.setLocalTargetQ(targetQ);
        }
    }

    /**
     *
     * @param signToUseLoadConvention -> 1 if the targetQ is given in load sign convention, -1 if it is given in generator sign convention
     */
    private static <T extends VoltageRegulationHolderAdder<T>> void createVoltageRegulationBackwardCompatibility(VoltageRegulationHolderAdder<T> adder,
                                                                                                                 boolean withLocalTargetValue,
                                                                                                                 double targetV,
                                                                                                                 double localTargetV,
                                                                                                                 double targetQ,
                                                                                                                 Boolean voltageRegulatorOn,
                                                                                                                 Terminal terminal,
                                                                                                                 boolean isGeneratorCase,
                                                                                                                 int signToUseLoadConvention) {
        // VOLTAGE case
        if (Boolean.TRUE.equals(voltageRegulatorOn)) {
            VoltageRegulationAdder<T> vrAdder = adder.newVoltageRegulation()
                .withMode(RegulationMode.VOLTAGE);
            if (terminal != null) {
                vrAdder.withTargetValue(targetV)
                    .withTerminal(terminal);
                if (withLocalTargetValue) {
                    adder.setLocalTargetV(localTargetV);
                }
            } else {
                setLocalTargetV(adder, targetV, localTargetV);
            }
            vrAdder.add();
            adder.setLocalTargetQ(targetQ);
            // REMOTE VOLTAGE
        } else if (Boolean.FALSE.equals(voltageRegulatorOn) && !Double.isNaN(targetQ) && terminal != null) {
            if (isGeneratorCase) {
                // In IIDM versions <= 1.17, it was not possible to set the generator in remote reactive power
                // without using an extension (RemoteReactivePowerControl)
                // The VoltageRegulation object will be updated later if the extension is discovered.
                adder.newVoltageRegulation()
                        .withMode(VOLTAGE)
                        .withTargetValue(targetV)
                        .withTerminal(terminal)
                        .withRegulating(false)
                        .add();
                adder.setLocalTargetV(localTargetV);
                adder.setLocalTargetQ(targetQ);
            } else {
                adder.newVoltageRegulation()
                        .withMode(RegulationMode.REACTIVE_POWER)
                        .withTargetValue(signToUseLoadConvention * targetQ)
                        .withTerminal(terminal)
                        .add();
                adder.setLocalTargetV(targetV);
            }
        } else {
            setLocalTargetV(adder, targetV, localTargetV);
            adder.setLocalTargetQ(targetQ);
        }
    }

    private static <T extends VoltageRegulationHolderAdder<T>> void setLocalTargetV(VoltageRegulationHolderAdder<T> adder, double targetV, double localTargetV) {
        if (Double.isNaN(localTargetV) && !Double.isNaN(targetV)) {
            adder.setLocalTargetV(targetV);
        } else {
            adder.setLocalTargetV(localTargetV);
        }
    }

    public static <T extends VoltageRegulationHolderAdder<T>> void createGeneratorVoltageRegulationBackwardCompatibility(GeneratorAdder adder,
                                                                                                                         double targetV,
                                                                                                                         double localTargetV,
                                                                                                                         double targetQ,
                                                                                                                         Boolean voltageRegulatorOn,
                                                                                                                         Terminal terminal) {
        createVoltageRegulationBackwardCompatibility(adder, true, targetV, localTargetV, targetQ, voltageRegulatorOn, terminal, true, -1);
    }

    public static <T extends VoltageRegulationHolderAdder<T>> void createVoltageRegulationBackwardCompatibility(VoltageRegulationHolderAdder<T> adder,
                                                                                                                double targetV,
                                                                                                                double targetQ,
                                                                                                                Boolean voltageRegulatorOn,
                                                                                                                Terminal terminal) {
        createVoltageRegulationBackwardCompatibility(adder, false, targetV, targetV, targetQ, voltageRegulatorOn, terminal, false, 1);
    }

    public static <T extends VoltageRegulationHolderAdder<T>> void createVoltageRegulationBackwardCompatibilityForGeneratorConvention(VoltageRegulationHolderAdder<T> adder,
                                                                                                                                      double targetV,
                                                                                                                                      double targetQ,
                                                                                                                                      Boolean voltageRegulatorOn,
                                                                                                                                      Terminal terminal) {
        createVoltageRegulationBackwardCompatibility(adder, false, targetV, targetV, targetQ, voltageRegulatorOn, terminal, false, -1);
    }

    /**
     * Get the stream of all generators of the network controlling voltage at controlled bus.
     */
    public static Stream<Generator> getRegulatingGenerators(Network network, Bus controlledBus) {
        return getRegulating(network.getGeneratorStream(), controlledBus);
    }

    /**
     * Get the stream of all shunt compensators of the network controlling voltage at controlled bus.
     */
    public static Stream<ShuntCompensator> getRegulatingShuntCompensators(Network network, Bus controlledBus) {
        return getRegulating(network.getShuntCompensatorStream(), controlledBus);
    }

    private static @NonNull <T extends VoltageRegulationHolder<?>> Stream<T> getRegulating(Stream<T> voltageRegulationHolderStream, Bus controlledBus) {
        if (controlledBus != null) {
            return voltageRegulationHolderStream
                    .filter(holder -> holder.isRegulatingWithMode(RegulationMode.VOLTAGE))
                    .filter(holder -> holder.getRegulatingTerminal().getBusView().getBus() != null)
                    .filter(holder -> controlledBus.equals(holder.getRegulatingTerminal().getBusView().getBus()));
        } else {
            return Stream.empty();
        }
    }

    /**
     * A method to find an acceptable target voltage for a regulating element to be connected. Only generators and shunt
     * compensators are yet supported. As a first version, we don't consider heterogeneous voltage controls.
     *
     * @param controlledBus       the controlled bus of the regulating terminal of the regulating element
     * @param regulatingElementId the id of the regulating element
     * @return the targetV, or {@link OptionalDouble#empty()} if no acceptable targetV has been found
     */
    public static OptionalDouble getTargetVForRegulatingElement(Network network, Bus controlledBus, String regulatingElementId,
                                                                IdentifiableType identifiableType) {
        List<Double> targets = List.of();
        Stream<? extends VoltageRegulationHolder<?>> holderStream = switch (identifiableType) {
            case GENERATOR -> network.getGeneratorStream();
            case SHUNT_COMPENSATOR -> network.getShuntCompensatorStream();
            default -> null;
        };
        if (holderStream != null) {
            targets = getRegulating(holderStream, controlledBus)
                    .filter(h -> !((Identifiable<?>) h).getId().equals(regulatingElementId))
                    .map(VoltageRegulationHolder::getRegulatingTargetV)
                    .distinct().toList();
        }

        if (targets.size() != 1) {
            // it means that the network cannot give valuable information about targetV, this field has to be given in
            // the network modification.
            return OptionalDouble.empty();
        } else { // targets.size() == 1
            return OptionalDouble.of(targets.getFirst());
        }
    }

    public static boolean haveSameConnectableBus(Terminal regulatingTerminal, Terminal terminal) {
        return regulatingTerminal != null && regulatingTerminal.getVoltageLevel() != null
            && terminal != null && terminal.getVoltageLevel() != null
            && Objects.equals(regulatingTerminal.getBusBreakerView().getConnectableBus(), terminal.getBusBreakerView().getConnectableBus());
    }

    public static boolean isRegulating(VoltageRegulation voltageRegulation, Terminal terminal) {
        boolean isRemoteReactivePowerRegulating = voltageRegulation != null
            && (RegulationMode.REACTIVE_POWER.equals(voltageRegulation.getMode())
            || !haveSameConnectableBus(voltageRegulation.getTerminal(), terminal));

        return voltageRegulation != null
            && voltageRegulation.isRegulating()
            || isRemoteReactivePowerRegulating;
    }

    public static void buildVoltageRegulation(VoltageRegulationHolder<?> holder, boolean isLocalTerminal, double targetV, Terminal regulatingTerminal, boolean isRegulatingOn) {
        if (isLocalTerminal) {
            holder.setLocalTargetV(targetV);
            if (isRegulatingOn) {
                holder.newVoltageRegulation()
                    .withMode(RegulationMode.VOLTAGE)
                    .build();
            }
        } else {
            holder.newVoltageRegulation()
                .withMode(RegulationMode.VOLTAGE)
                .withTerminal(regulatingTerminal)
                .withTargetValue(targetV)
                .withRegulating(isRegulatingOn)
                .build();
        }
    }

    public static VoltageRegulationData buildVoltageRegulationData(Boolean voltageRegulatorOn, Double voltageSetpoint, Double reactivePowerSetpoint) {
        RegulationMode regulationMode;
        if (voltageRegulatorOn == null) {
            if (!Double.isNaN(voltageSetpoint)) {
                regulationMode = RegulationMode.VOLTAGE;
            } else if (!Double.isNaN(reactivePowerSetpoint)) {
                regulationMode = null;
            } else {
                regulationMode = RegulationMode.VOLTAGE;
            }
        } else {
            regulationMode = voltageRegulatorOn ? RegulationMode.VOLTAGE : null;
        }
        return new VoltageRegulationData(regulationMode, voltageSetpoint, reactivePowerSetpoint, Double.NaN);
    }

    public record VoltageRegulationData(RegulationMode regulationMode, double targetV, double targetQ, double targetValue) { }

    /**
     * Gives the result of {@link VoltageRegulationHolder#isWithMode(RegulationMode)} from values.
     * If the holder has no voltage regulation, the method returns true for the REACTIVE_POWER mode.
     *
     * @param withVoltageRegulation true if the holder has a voltage regulation
     * @param regulationMode the mode of the voltage regulation
     * @param mode the mode to check
     */
    public static boolean holderIsWithMode(boolean withVoltageRegulation, RegulationMode regulationMode, RegulationMode mode) {
        if (mode == null) {
            return false;
        }
        if (REACTIVE_POWER == mode && !withVoltageRegulation) {
            return true;
        }
        return withVoltageRegulation && mode == regulationMode;
    }

    /**
     * Gives the result of {@link VoltageRegulationHolder#isRegulatingWithMode(RegulationMode)} from values.
     * If the holder has no voltage regulation, the method returns true for the REACTIVE_POWER mode.
     *
     * @param withVoltageRegulation true if the holder has a voltage regulation
     * @param regulating the regulating status of the voltage regulation
     * @param regulationMode the mode of the voltage regulation
     * @param mode the mode to check
     */
    public static boolean holderIsRegulatingWithMode(boolean withVoltageRegulation, boolean regulating, RegulationMode regulationMode, RegulationMode mode) {
        if (REACTIVE_POWER == mode && !withVoltageRegulation) {
            return true;
        }
        return withVoltageRegulation && regulating && regulationMode == mode;
    }

    /**
     * Gives the result of {@link VoltageRegulationHolder#getRegulatingTargetV()} from values.
     * If the holder regulates in VOLTAGE or VOLTAGE_PER_REACTIVE_POWER mode with a regulating terminal, the method returns the target value.
     * If not, it returns the local target voltage.
     *
     * @param voltageMode true if the holder is with the VOLTAGE or the VOLTAGE_PER_REACTIVE_POWER mode
     * @param regulatingTerminal true if the voltage regulation has a regulating terminal
     * @param targetValue the target value of the voltage regulation
     * @param localTargetV the local target voltage of the holder
     */
    public static double holderRegulatingTargetV(boolean voltageMode, boolean regulatingTerminal, double targetValue, double localTargetV) {
        return voltageMode && regulatingTerminal ? targetValue : localTargetV;
    }

    /**
     * Gives the result of {@link VoltageRegulationHolder#getRegulatingTargetQ()} from values.
     * If the holder regulates in REACTIVE_POWER mode with a regulating terminal, the method returns the target value
     * in the sign convention of the holder. If not, it returns the local target reactive power.
     *
     * @param reactivePowerMode true if the holder is with the REACTIVE_POWER mode
     * @param regulatingTerminal true if the voltage regulation has a regulating terminal
     * @param targetValue the target value of the voltage regulation
     * @param localTargetQ the local target reactive power of the holder
     * @param signToUseLoadConvention the sign that {@link #getSignToUseLoadSignConvention(VoltageRegulationHolder)} gives for the holder
     */
    public static double holderRegulatingTargetQ(boolean reactivePowerMode, boolean regulatingTerminal, double targetValue, double localTargetQ,
                                                 int signToUseLoadConvention) {
        return reactivePowerMode && regulatingTerminal ? signToUseLoadConvention * targetValue : localTargetQ;
    }

    /**
     * Determines the sign convention to be used for the `targetValue` parameter when regulating in the REACTIVE_POWER mode.
     * The sign depends on the type of VoltageRegulationHolder.
     *
     * @param holder the VoltageRegulationHolder instance for which the sign convention is being determined.
     * @return -1 if the holder is an instance of Generator, VscConverterStation, or Battery,
     *         indicating the generator convention is used.
     *         Returns 1 for all other cases, indicating the load convention is used.
     */
    public static int getSignToUseLoadSignConvention(VoltageRegulationHolder<?> holder) {
        if (holder instanceof Generator || holder instanceof VscConverterStation || holder instanceof Battery) {
            return -1;
        }
        return 1;
    }
}
