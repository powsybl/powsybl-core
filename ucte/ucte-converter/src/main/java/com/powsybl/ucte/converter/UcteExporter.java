/**
 * Copyright (c) 2019, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.ucte.converter;

import com.google.auto.service.AutoService;
import com.powsybl.commons.PowsyblException;
import com.powsybl.commons.config.PlatformConfig;
import com.powsybl.commons.datasource.DataSource;
import com.powsybl.commons.datasource.DataSourceUtil;
import com.powsybl.commons.parameters.ConfiguredParameter;
import com.powsybl.commons.parameters.Parameter;
import com.powsybl.commons.parameters.ParameterDefaultValueConfig;
import com.powsybl.commons.parameters.ParameterType;
import com.powsybl.commons.report.ReportNode;
import com.powsybl.iidm.network.*;
import com.powsybl.iidm.network.extensions.SlackTerminal;
import com.powsybl.iidm.network.regulation.RegulationMode;
import com.powsybl.ucte.converter.util.UcteConverterConstants;
import com.powsybl.ucte.converter.util.UcteConverterHelper;
import com.powsybl.ucte.converter.util.UcteExporterReports;
import com.powsybl.ucte.network.*;
import com.powsybl.ucte.network.io.UcteWriter;
import org.apache.commons.math3.complex.Complex;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.ZonedDateTime;
import java.util.*;
import java.util.function.DoublePredicate;
import java.util.function.ToDoubleFunction;
import java.util.stream.Collectors;

import static com.powsybl.ucte.converter.util.UcteConverterConstants.*;
import static com.powsybl.ucte.converter.util.UcteConverterHelper.*;

/**
 * @author Abdelsalem HEDHILI  {@literal <abdelsalem.hedhili at rte-france.com>}
 * @author Mathieu BAGUE {@literal <mathieu.bague at rte-france.com>}
 */
@AutoService(Exporter.class)
public class UcteExporter implements Exporter {

    private static final Logger LOGGER = LoggerFactory.getLogger(UcteExporter.class);

    public static final String NAMING_STRATEGY = "ucte.export.naming-strategy";

    public static final String COMBINE_PHASE_ANGLE_REGULATION = "ucte.export.combine-phase-angle-regulation";

    public static final String POST_PROCESSORS = "ucte.export.post-processors";

    private static final Parameter NAMING_STRATEGY_PARAMETER
            = new Parameter(NAMING_STRATEGY, ParameterType.STRING, "Default naming strategy for UCTE codes conversion", "Default");

    private static final Parameter COMBINE_PHASE_ANGLE_REGULATION_PARAMETER
            = new Parameter(COMBINE_PHASE_ANGLE_REGULATION, ParameterType.BOOLEAN, "Combine phase and angle regulation", false);

    private static final Parameter POST_PROCESSORS_PARAMETER
            = new Parameter(POST_PROCESSORS, ParameterType.STRING_LIST, "Post processors", Collections.emptyList());

    private static final List<Parameter> STATIC_PARAMETERS = List.of(NAMING_STRATEGY_PARAMETER, COMBINE_PHASE_ANGLE_REGULATION_PARAMETER, POST_PROCESSORS_PARAMETER);

    private final ParameterDefaultValueConfig defaultValueConfig;

    public UcteExporter() {
        this(PlatformConfig.defaultConfig());
    }

    public UcteExporter(PlatformConfig platformConfig) {
        defaultValueConfig = new ParameterDefaultValueConfig(platformConfig);
    }

    @Override
    public String getFormat() {
        return UCTE_FORMAT;
    }

    @Override
    public String getComment() {
        return "IIDM to UCTE converter";
    }

    @Override
    public void export(Network network, Properties parameters, DataSource dataSource, ReportNode reportNode) {
        if (network == null) {
            throw new IllegalArgumentException("network is null");
        }

        String namingStrategyName = Parameter.readString(getFormat(), parameters, NAMING_STRATEGY_PARAMETER, defaultValueConfig);
        // a new instance is requested from the ServiceLoader for each export, instead of caching and
        // reusing one across exports, so that concurrent exports don't share (and corrupt) the same
        // NamingStrategy's internal id-mapping state
        List<NamingStrategy> namingStrategies = ServiceLoader.load(NamingStrategy.class, UcteExporter.class.getClassLoader())
                .stream()
                .map(ServiceLoader.Provider::get)
                .toList();
        NamingStrategy namingStrategy = findNamingStrategy(namingStrategyName, namingStrategies);
        namingStrategy.initializeNetwork(network, reportNode);
        boolean combinePhaseAngleRegulation = Parameter.readBoolean(getFormat(), parameters, COMBINE_PHASE_ANGLE_REGULATION_PARAMETER, defaultValueConfig);

        List<String> postProcessorNames = Parameter.readStringList(getFormat(), parameters, POST_PROCESSORS_PARAMETER, defaultValueConfig);
        // same as for naming strategies, new instances for each export so that post-processors may keep per-export state
        List<UcteExportPostProcessor> postProcessors = findPostProcessors(postProcessorNames,
                ServiceLoader.load(UcteExportPostProcessor.class, UcteExporter.class.getClassLoader())
                        .stream()
                        .map(ServiceLoader.Provider::get)
                        .toList());

        // convert IIDM Network to UcteNetwork
        UcteExporterContext context = new UcteExporterContext(namingStrategy, combinePhaseAngleRegulation, reportNode);
        UcteNetwork ucteNetwork = createUcteNetwork(network, context.withReportNode(UcteExporterReports.networkCreation(reportNode)));

        // apply post-processors modifications
        Map<UcteExportPostProcessor, UcteExporterContext> postProcessorContexts = new LinkedHashMap<>();
        for (UcteExportPostProcessor postProcessor : postProcessors) {
            UcteExporterContext postProcessorContext = context.withReportNode(UcteExporterReports.postProcessor(reportNode, postProcessor.getName()));
            postProcessor.process(network, ucteNetwork, postProcessorContext);
            postProcessorContexts.put(postProcessor, postProcessorContext);
        }
        // get post-processors UcteNode comparators, only once all post-processors have modified the UCTE network
        Comparator<UcteNode> nodeComparator = postProcessorContexts.entrySet().stream()
                .map(e -> e.getKey().getNodeComparator(network, ucteNetwork, e.getValue()))
                .flatMap(Optional::stream)
                .reduce(Comparator::thenComparing)
                .orElse(Comparator.naturalOrder());

        // write - the node sorting within each country is performed by the writer using the UcteNode comparator
        try (OutputStream os = dataSource.newOutputStream(null, UCT_LOWERCASE, false);
             BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(os, StandardCharsets.UTF_8))) {
            new UcteWriter(ucteNetwork, nodeComparator).write(writer);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }

        UcteExporterReports.fileWritten(reportNode, DataSourceUtil.getFileName(dataSource.getBaseName(), null, UCT_LOWERCASE));
    }

    @Override
    public List<Parameter> getParameters() {
        return ConfiguredParameter.load(STATIC_PARAMETERS, getFormat(), defaultValueConfig);
    }

    private static boolean isYNode(Bus bus) {
        return bus.getId().startsWith("YNODE_");
        // TODO(UCTETransformerAtBoundary) Some YNodes could have an id that does not follow this naming convention
        // We could check if this is a bus that has only the following connectable equipment:
        // - A low-impedance line to an XNode
        // - A transformer
        // If it is connected this way, we could conclude it is a YNode
    }

    static boolean isBoundaryLineYNode(BoundaryLine boundaryLine) {
        return isYNode(boundaryLine.getTerminal().getBusBreakerView().getConnectableBus());
    }

    private static boolean isTransformerYNode(TwoWindingsTransformer twoWindingsTransformer) {
        Bus bus1 = twoWindingsTransformer.getTerminal1().getBusBreakerView().getConnectableBus();
        Bus bus2 = twoWindingsTransformer.getTerminal2().getBusBreakerView().getConnectableBus();
        return isYNode(bus1) || isYNode(bus2);
    }

    /**
     * Convert an IIDM network to an UCTE network
     *
     * @param network the IIDM network to convert
     * @param context the export context, holding the naming strategy to generate UCTE nodes name and elements name
     * @return the UcteNetwork corresponding to the IIDM network
     */
    private static UcteNetwork createUcteNetwork(Network network, UcteExporterContext context) {

        if (network.getShuntCompensatorCount() > 0 ||
            network.getStaticVarCompensatorCount() > 0 ||
            network.getBatteryCount() > 0 ||
            network.getLccConverterStationCount() > 0 ||
            network.getVscConverterStationCount() > 0 ||
            network.getHvdcLineCount() > 0 ||
            network.getThreeWindingsTransformerCount() > 0) {

            throw new UcteException("This network contains unsupported equipments");
        }

        ReportNode reportNode = context.getReportNode();

        UcteNetwork ucteNetwork = new UcteNetworkImpl();
        ucteNetwork.setVersion(UcteFormatVersion.SECOND);

        UcteExporterContext busesAndSwitchesContext = context.withReportNode(UcteExporterReports.busesAndSwitches(reportNode));
        network.getVoltageLevelStream()
                .filter(context.getNamingStrategy().getExportedVoltageLevels()::isExported)
                .forEach(voltageLevel -> {
                    voltageLevel.getBusBreakerView().getBuses().forEach(bus -> {
                        if (isYNode(bus)) {
                            LOGGER.warn("Ignoring YNode {}", bus.getId());
                        } else {
                            convertBus(ucteNetwork, bus, busesAndSwitchesContext);
                        }
                    });
                    voltageLevel.getBusBreakerView().getSwitches().forEach(sw -> convertSwitch(ucteNetwork, sw, busesAndSwitchesContext));
                });

        UcteExporterContext boundaryLinesContext = context.withReportNode(UcteExporterReports.boundaryLines(reportNode));
        network.getBoundaryLines(BoundaryLineFilter.UNPAIRED).forEach(boundaryLine -> convertBoundaryLine(ucteNetwork, boundaryLine, boundaryLinesContext));

        UcteExporterContext linesContext = context.withReportNode(UcteExporterReports.lines(reportNode));
        network.getLines().forEach(line -> convertLine(ucteNetwork, line, linesContext));

        UcteExporterContext tieLinesContext = context.withReportNode(UcteExporterReports.tieLines(reportNode));
        network.getTieLines().forEach(tieLine -> convertTieLine(ucteNetwork, tieLine, tieLinesContext));

        UcteExporterContext transformersContext = context.withReportNode(UcteExporterReports.transformers(reportNode));
        network.getTwoWindingsTransformers().forEach(transformer -> convertTwoWindingsTransformer(ucteNetwork, transformer, transformersContext));

        ucteNetwork.getComments().add("Generated by powsybl, " + ZonedDateTime.now());
        ucteNetwork.getComments().add("Case date: " + network.getCaseDate());
        return ucteNetwork;
    }

    /**
     * Create a {@link UcteNode} object from the bus and add it to the {@link UcteNetwork}.
     *
     * @param ucteNetwork the target network in ucte
     * @param bus the bus to convert to UCTE
     * @param context the context used to store temporary data during the conversion
     */
    private static void convertBus(UcteNetwork ucteNetwork, Bus bus, UcteExporterContext context) {
        LOGGER.trace("Converting bus {}", bus.getId());

        UcteNodeCode ucteNodeCode = context.getNamingStrategy().getUcteNodeCode(bus);
        String geographicalName = bus.getProperty(GEOGRAPHICAL_NAME_PROPERTY_KEY, null);

        // FIXME(mathbagu): how to initialize active/reactive load and generation: 0 vs NaN vs DEFAULT_MAX_POWER?
        UcteNode ucteNode = new UcteNode(
                ucteNodeCode,
                geographicalName,
                getStatus(bus),
                UcteNodeTypeCode.PQ,
                Double.NaN,
                0,
                0,
                0,
                0,
                Double.NaN,
                Double.NaN,
                Double.NaN,
                Double.NaN,
                Double.NaN,
                Double.NaN,
                Double.NaN,
                Double.NaN,
                null
        );
        ucteNetwork.addNode(ucteNode);

        convertLoads(ucteNode, bus);
        convertGenerators(ucteNode, bus, context.getReportNode());

        if (isSlackBus(bus)) {
            ucteNode.setTypeCode(UcteNodeTypeCode.UT);
        }
    }

    /**
     * Initialize the power consumption fields from the loads connected to the specified bus.
     *
     * @param ucteNode The UCTE node to fill
     * @param bus The bus the loads are connected to
     */
    private static void convertLoads(UcteNode ucteNode, Bus bus) {
        double activeLoad = 0.0;
        double reactiveLoad = 0.0;
        for (Load load : bus.getLoads()) {
            activeLoad += load.getP0();
            reactiveLoad += load.getQ0();
        }
        ucteNode.setActiveLoad(activeLoad);
        ucteNode.setReactiveLoad(reactiveLoad);
    }

    /**
     * Initialize the power generation fields from the generators connected to the specified bus. If there are several
     * generators, their injections are aggregated (see {@code docs/grid_exchange_formats/ucte/export.md}).
     *
     * @param ucteNode The UCTE node to fill
     * @param bus The bus the generators are connected to
     * @param reportNode The report node used to report aggregation issues
     */
    private static void convertGenerators(UcteNode ucteNode, Bus bus, ReportNode reportNode) {
        double activePowerGeneration = -0.0;
        double reactivePowerGeneration = -0.0;
        UcteNodeTypeCode nodeType = UcteNodeTypeCode.PQ;
        double voltageReference = selectVoltageReference(bus, reportNode);
        for (Generator generator : bus.getGenerators()) {
            if (!Double.isNaN(generator.getTargetP())) {
                activePowerGeneration += generator.getTargetP();
            }
            if (!Double.isNaN(generator.getLocalTargetQ())) {
                reactivePowerGeneration += generator.getLocalTargetQ();
            }
            if (generator.isRegulatingWithMode(RegulationMode.VOLTAGE) && !Double.isNaN(voltageReference)) {
                nodeType = UcteNodeTypeCode.PU;
            }
        }
        ucteNode.setActivePowerGeneration(activePowerGeneration != 0 ? -activePowerGeneration : 0);
        ucteNode.setReactivePowerGeneration(reactivePowerGeneration != 0 ? -reactivePowerGeneration : 0);
        ucteNode.setVoltageReference(voltageReference);
        ucteNode.setPowerPlantType(aggregatePowerPlantType(bus, reportNode));
        ucteNode.setTypeCode(nodeType);
        setNodePowerGenerationLimits(ucteNode,
                aggregateLimit(Generator::getMinP, UcteExporter::isMinLimitInbounds, "minP", bus, reportNode),
                aggregateLimit(Generator::getMaxP, UcteExporter::isMaxLimitInbounds, "maxP", bus, reportNode),
                aggregateLimit(UcteExporter::ownMinReactiveLimit, UcteExporter::isMinLimitInbounds, "minQ", bus, reportNode),
                aggregateLimit(UcteExporter::ownMaxReactiveLimit, UcteExporter::isMaxLimitInbounds, "maxQ", bus, reportNode));
    }

    /**
     * @return the minimum reactive limit of the generator, evaluated at its own target active power
     */
    private static double ownMinReactiveLimit(Generator generator) {
        return generator.getReactiveLimits().getMinQ(getGenTargetP(generator));
    }

    /**
     * @return the maximum reactive limit of the generator, evaluated at its own target active power
     */
    private static double ownMaxReactiveLimit(Generator generator) {
        return generator.getReactiveLimits().getMaxQ(getGenTargetP(generator));
    }

    /**
     * Aggregate one generator power limit over all the generators of a bus. If any generator has no limit (value out
     * of bounds), the aggregated limit is "no limit". Otherwise it is the sum of the limits; if the sum is itself out
     * of bounds, a warning is reported.
     *
     * @return the aggregated limit, or NaN if the limit must be left undefined
     */
    private static double aggregateLimit(ToDoubleFunction<Generator> limit,
                                         DoublePredicate isInbounds,
                                         String limitName,
                                         Bus bus,
                                         ReportNode reportNode) {
        if (bus.getGeneratorStream().findAny().isEmpty()) {
            return Double.NaN;
        }
        double sum = -0.0;
        for (Generator generator : bus.getGenerators()) {
            double value = limit.applyAsDouble(generator);
            if (!isInbounds.test(value)) {
                return Double.NaN;
            }
            sum += value;
        }
        if (!isInbounds.test(sum)) {
            UcteExporterReports.aggregatedPowerLimitOutOfBounds(reportNode, bus.getId(), limitName, sum);
            return Double.NaN;
        }
        return sum;
    }

    /**
     * @return the common power plant type of the generators, type F if they differ, or null if there is no generator
     */
    private static UctePowerPlantType aggregatePowerPlantType(Bus bus, ReportNode reportNode) {
        Set<UctePowerPlantType> types = bus.getGeneratorStream()
                                                  .map(UcteExporter::energySourceToUctePowerPlantType)
                                                  .collect(Collectors.toSet());
        if (types.size() > 1) {
            UcteExporterReports.mixedPowerPlantTypes(reportNode, bus.getId());
            return UctePowerPlantType.F;
        }
        return types.stream().findFirst().orElse(null);
    }

    /**
     * If provided generator power limits are permissible, set the ucteNode corresponding active and reactive power
     * generation limits. Max limit is valid if it is lower than {@code 9999} and min limit is valid if it is greater
     * than {@code -9999}. See {@link UcteConverterConstants#DEFAULT_POWER_LIMIT} that defines the special "no value" in
     * UCTE import. Invalid values are simply not exported (cell left empty in the export file)
     *
     * @param ucteNode an exported node
     * @param minP min active power
     * @param maxP max active power
     * @param minQ min reactive power
     * @param maxQ max reactive power
     */
    private static void setNodePowerGenerationLimits(UcteNode ucteNode,
                                                     double minP,
                                                     double maxP,
                                                     double minQ,
                                                     double maxQ) {
        if (isMinLimitInbounds(minP)) {
            ucteNode.setMinimumPermissibleActivePowerGeneration(-minP);
        }
        if (isMaxLimitInbounds(maxP)) {
            ucteNode.setMaximumPermissibleActivePowerGeneration(-maxP);
        }
        if (isMinLimitInbounds(minQ)) {
            ucteNode.setMinimumPermissibleReactivePowerGeneration(-minQ);
        }
        if (isMaxLimitInbounds(maxQ)) {
            ucteNode.setMaximumPermissibleReactivePowerGeneration(-maxQ);
        }
    }

    /**
     * Create a {@link UcteNode} object from a BoundaryLine and add it to the {@link UcteNetwork}.
     *
     * @param ucteNetwork The target network in ucte
     * @param boundaryLine The boundaryLine used to create the XNode
     * @param context The context used to store temporary data during the conversion
     */
    private static void convertXNode(UcteNetwork ucteNetwork, BoundaryLine boundaryLine, UcteExporterContext context) {
        UcteNodeCode xnodeCode = context.getNamingStrategy().getUcteNodeCode(boundaryLine);
        String geographicalName = boundaryLine.getProperty(GEOGRAPHICAL_NAME_PROPERTY_KEY, null);

        UcteNodeStatus ucteNodeStatus = getXnodeStatus(boundaryLine);
        UcteNode ucteNode = convertXNode(ucteNetwork, xnodeCode, geographicalName, ucteNodeStatus);
        ucteNode.setActiveLoad(boundaryLine.getP0());
        ucteNode.setReactiveLoad(boundaryLine.getQ0());
        if (boundaryLine.getGeneration() != null) {
            applyGenerationToUcteNode(boundaryLine.getGeneration(), ucteNode);
        }
    }

    /**
     * Given a non-null {@link BoundaryLine.Generation} from the original boundary line, apply it to the exported
     * {@link UcteNode}.
     *
     * @param generation The {@link BoundaryLine.Generation} associated to the {@link BoundaryLine} at the origin of
     *                   {@code ucteNode}
     * @param ucteNode   an {@link UcteNode} to export
     */
    private static void applyGenerationToUcteNode(BoundaryLine.Generation generation, UcteNode ucteNode) {
        double generatorTargetP = generation.getTargetP();
        ucteNode.setActivePowerGeneration(getOrZero(-generatorTargetP));
        ucteNode.setReactivePowerGeneration(getOrZero(-generation.getLocalTargetQ()));
        if (generation.isRegulatingWithMode(RegulationMode.VOLTAGE)) {
            ucteNode.setTypeCode(UcteNodeTypeCode.PU);
            ucteNode.setVoltageReference(generation.getLocalTargetV());
            double minP = generation.getMinP();
            double maxP = generation.getMaxP();
            double minQ = generation.getReactiveLimits().getMinQ(generation.getTargetP());
            double maxQ = generation.getReactiveLimits().getMaxQ(generation.getTargetP());
            setNodePowerGenerationLimits(ucteNode, minP, maxP, minQ, maxQ);
        }
    }

    /**
     * Generator min power limits must be strictly greater than -9999 (see
     * {@link UcteConverterConstants#DEFAULT_POWER_LIMIT}). Values that are out of bounds must be ignored and exported
     * blank.
     *
     * @param value a generator min power limit
     * @return whether this min power limit should be exported
     */
    private static boolean isMinLimitInbounds(double value) {
        return value > -DEFAULT_POWER_LIMIT;
    }

    /**
     * Generator max power limits must be strictly smaller than 9999 (see
     * {@link UcteConverterConstants#DEFAULT_POWER_LIMIT}). Values that are out of bounds must be ignored and exported
     * blank.
     *
     * @param value a generator max power limit
     * @return whether this max power limit should be exported
     */
    private static boolean isMaxLimitInbounds(double value) {
        return value < DEFAULT_POWER_LIMIT;
    }

    /**
     * Create a {@link UcteNode} object from a TieLine and add it to the {@link UcteNetwork}.
     *
     * @param ucteNetwork The target network in ucte
     * @param tieLine The TieLine used to create the XNode
     * @param context The context used to store temporary data during the conversion
     */
    private static void convertXNode(UcteNetwork ucteNetwork, TieLine tieLine, UcteExporterContext context) {
        UcteNodeCode xnodeCode = context.getNamingStrategy().getUcteNodeCode(tieLine.getPairingKey());
        String geographicalName = mergedProperty(tieLine.getBoundaryLine1(), tieLine.getBoundaryLine2(), GEOGRAPHICAL_NAME_PROPERTY_KEY);
        UcteNodeStatus ucteNodeStatus = getXnodeStatus(mergedProperty(tieLine.getBoundaryLine1(), tieLine.getBoundaryLine2(), STATUS_PROPERTY_KEY + "_XNode"));
        convertXNode(ucteNetwork, xnodeCode, geographicalName, ucteNodeStatus);
    }

    /**
     * Create a {@link UcteNode} object from a {@link UcteNodeCode} object and an optional geographical name and add it to the {@link UcteNetwork}.
     * @param ucteNetwork The target network in ucte
     * @param xnodeCode The UCTE code of the XNode
     * @param geographicalName The geographical name of the XNode
     * @param ucteNodeStatus The UcteNodeStatus of the XNode
     * @return the UcteNode
     */
    private static UcteNode convertXNode(UcteNetwork ucteNetwork, UcteNodeCode xnodeCode, String geographicalName, UcteNodeStatus ucteNodeStatus) {
        if (xnodeCode.getUcteCountryCode() != UcteCountryCode.XX) {
            throw new UcteException("Invalid xnode code: " + xnodeCode);
        }

        UcteNode ucteNode = new UcteNode(
                xnodeCode,
                geographicalName,
                ucteNodeStatus,
                UcteNodeTypeCode.PQ,
                Double.NaN,
                0,
                0,
                0,
                0,
                Double.NaN,
                Double.NaN,
                Double.NaN,
                Double.NaN,
                Double.NaN,
                Double.NaN,
                Double.NaN,
                Double.NaN,
                null
        );
        ucteNetwork.addNode(ucteNode);

        return ucteNode;
    }

    /**
     * Convert a switch to an {@link UcteLine}. Busbar couplers are UCTE lines with resistance, reactance and susceptance set to 0.
     *
     * @param ucteNetwork The target network in ucte
     * @param sw The switch to convert to a busbar coupler
     * @param context The context used to store temporary data during the conversion
     */
    private static void convertSwitch(UcteNetwork ucteNetwork, Switch sw, UcteExporterContext context) {
        LOGGER.trace("Converting switch {}", sw.getId());

        UcteElementId ucteElementId = context.getNamingStrategy().getUcteElementId(sw);
        UcteElementStatus status = getStatus(sw);
        String elementName = sw.getProperty(ELEMENT_NAME_PROPERTY_KEY, null);

        UcteLine ucteLine = new UcteLine(ucteElementId, status, 0, 0, 0, null, elementName);
        ucteNetwork.addLine(ucteLine);

        setSwitchCurrentLimit(ucteLine, sw, context);
    }

    /**
     * Convert {@link Line} and {@link TieLine} objects to {@link UcteLine} object and it to the network.
     *
     * @param ucteNetwork The target network in ucte
     * @param line The line to convert to {@link UcteLine}
     * @param context The context used to store temporary data during the conversion
     */
    private static void convertLine(UcteNetwork ucteNetwork, Line line, UcteExporterContext context) {
        LOGGER.trace("Converting line {}", line.getId());

        UcteElementId lineId = context.getNamingStrategy().getUcteElementId(line);
        UcteElementStatus status = getStatus(line);
        String elementName = line.getProperty(ELEMENT_NAME_PROPERTY_KEY, null);

        UcteLine ucteLine = new UcteLine(
                lineId,
                status,
                line.getR(),
                line.getX(),
                line.getB1() + line.getB2(),
                getPermanentLimit(line),
                elementName);
        ucteNetwork.addLine(ucteLine);
    }

    /**
     * Convert a {@link TieLine} to two {@link UcteLine} connected by a Xnode. Add the two {@link UcteLine} and the {@link UcteNode} to the network.
     *
     * @param ucteNetwork The target UcteNetwork
     * @param tieLine The TieLine object to convert
     * @param context The context used to store temporary data during the conversion
     */
    private static void convertTieLine(UcteNetwork ucteNetwork, TieLine tieLine, UcteExporterContext context) {
        LOGGER.trace("Converting TieLine {}", tieLine.getId());

        // Create XNode
        convertXNode(ucteNetwork, tieLine, context);

        // Create boundary line 1
        BoundaryLine boundaryLine1 = tieLine.getBoundaryLine1();
        UcteElementId ucteElementId1 = context.getNamingStrategy().getUcteElementId(boundaryLine1.getId());
        String elementName1 = boundaryLine1.getProperty(ELEMENT_NAME_PROPERTY_KEY, null);
        UcteElementStatus status1 = getStatusHalf(tieLine, TwoSides.ONE);
        UcteLine ucteLine1 = new UcteLine(
                ucteElementId1,
                status1,
                boundaryLine1.getR(),
                boundaryLine1.getX(),
                boundaryLine1.getB(),
                tieLine.getBoundaryLine1().getCurrentLimits().map(l -> (int) l.getPermanentLimit()).orElse(null),
                elementName1);
        ucteNetwork.addLine(ucteLine1);

        // Create boundary line2
        BoundaryLine boundaryLine2 = tieLine.getBoundaryLine2();
        UcteElementId ucteElementId2 = context.getNamingStrategy().getUcteElementId(boundaryLine2.getId());
        String elementName2 = boundaryLine2.getProperty(ELEMENT_NAME_PROPERTY_KEY, null);
        UcteElementStatus status2 = getStatusHalf(tieLine, TwoSides.TWO);
        UcteLine ucteLine2 = new UcteLine(
                ucteElementId2,
                status2,
                boundaryLine2.getR(),
                boundaryLine2.getX(),
                boundaryLine2.getB(),
                tieLine.getBoundaryLine2().getCurrentLimits().map(l -> (int) l.getPermanentLimit()).orElse(null),
                elementName2);
        ucteNetwork.addLine(ucteLine2);
    }

    /**
     * Convert a {@link BoundaryLine} object to an {@link UcteNode} and a {@link UcteLine} objects.
     *
     * @param ucteNetwork The target network in ucte
     * @param boundaryLine The boundaryLine to convert to UCTE
     * @param context The context used to store temporary data during the conversion
     */
    private static void convertBoundaryLine(UcteNetwork ucteNetwork, BoundaryLine boundaryLine, UcteExporterContext context) {
        LOGGER.trace("Converting BoundaryLine {}", boundaryLine.getId());

        // Create XNode
        convertXNode(ucteNetwork, boundaryLine, context);

        // Always create the XNode,
        // But do not export the boundary line if it was related to a YNode
        // The corresponding transformer will be connected to the XNode
        if (isBoundaryLineYNode(boundaryLine)) {
            LOGGER.warn("Ignoring BoundaryLine at YNode in the export {}", boundaryLine.getId());
            return;
        }

        // Create line
        UcteElementId elementId = context.getNamingStrategy().getUcteElementId(boundaryLine);
        String elementName = boundaryLine.getProperty(ELEMENT_NAME_PROPERTY_KEY, null);
        UcteElementStatus ucteElementStatus = getStatus(boundaryLine);

        UcteLine ucteLine = new UcteLine(
                elementId,
                ucteElementStatus,
                boundaryLine.getR(),
                boundaryLine.getX(),
                boundaryLine.getB(),
                boundaryLine.getCurrentLimits().map(l -> (int) l.getPermanentLimit()).orElse(null),
                elementName);
        ucteNetwork.addLine(ucteLine);
    }

    private static String mergedProperty(Identifiable<?> identifiable1, Identifiable<?> identifiable2, String key) {
        String value;
        String value1 = Objects.requireNonNullElse(identifiable1.getProperty(key, ""), "");
        String value2 = Objects.requireNonNullElse(identifiable2.getProperty(key, ""), "");
        if (value1.equals(value2)) {
            value = value1;
        } else if (value1.isEmpty()) {
            value = value2;
            LOGGER.debug("Inconsistencies of property '{}' between both sides of merged line. Side 1 is empty, keeping side 2 value '{}'", key, value2);
        } else if (value2.isEmpty()) {
            value = value1;
            LOGGER.debug("Inconsistencies of property '{}' between both sides of merged line. Side 2 is empty, keeping side 1 value '{}'", key, value1);
        } else {
            // Inconsistent values, declare the result value empty
            value = "";
            LOGGER.debug("Inconsistencies of property '{}' between both sides of merged line. '{}' on side 1 and '{}' on side 2. Ignoring the property on the merged line",
                    key,
                    value1,
                    value2);
        }
        return value;
    }

    private static UcteNodeStatus getXnodeStatus(Identifiable<?> identifiable) {
        return getXnodeStatus(identifiable.getProperty(STATUS_PROPERTY_KEY + "_XNode"));
    }

    private static UcteNodeStatus getXnodeStatus(String statusNode) {
        UcteNodeStatus ucteNodeStatus = UcteNodeStatus.REAL;
        if (statusNode != null && statusNode.equals(UcteNodeStatus.EQUIVALENT.toString())) {
            ucteNodeStatus = UcteNodeStatus.EQUIVALENT;
        }
        return ucteNodeStatus;
    }

    private static UcteNodeStatus getStatus(Identifiable<?> identifiable) {
        if (identifiable.isFictitious()) {
            return UcteNodeStatus.EQUIVALENT;
        } else {
            return UcteNodeStatus.REAL;
        }
    }

    private static UcteElementStatus getStatus(Branch<?> branch) {
        if (branch.isFictitious()) {
            if (branch.getTerminal1().isConnected() && branch.getTerminal2().isConnected()) {
                return UcteElementStatus.EQUIVALENT_ELEMENT_IN_OPERATION;
            } else {
                return UcteElementStatus.EQUIVALENT_ELEMENT_OUT_OF_OPERATION;
            }
        } else {
            if (branch.getTerminal1().isConnected() && branch.getTerminal2().isConnected()) {
                return UcteElementStatus.REAL_ELEMENT_IN_OPERATION;
            } else {
                return UcteElementStatus.REAL_ELEMENT_OUT_OF_OPERATION;
            }
        }
    }

    private static UcteElementStatus getStatusHalf(TieLine tieLine, TwoSides side) {
        if (tieLine.getBoundaryLine(side).isFictitious()) {
            if (tieLine.getBoundaryLine(side).getTerminal().isConnected()) {
                return UcteElementStatus.EQUIVALENT_ELEMENT_IN_OPERATION;
            } else {
                return UcteElementStatus.EQUIVALENT_ELEMENT_OUT_OF_OPERATION;
            }
        } else {
            if (tieLine.getBoundaryLine(side).getTerminal().isConnected()) {
                return UcteElementStatus.REAL_ELEMENT_IN_OPERATION;
            } else {
                return UcteElementStatus.REAL_ELEMENT_OUT_OF_OPERATION;
            }
        }
    }

    private static UcteElementStatus getStatus(BoundaryLine boundaryLine) {
        if (Boolean.parseBoolean(boundaryLine.getProperty(IS_COUPLER_PROPERTY_KEY, "false"))) {
            if (boundaryLine.getTerminal().isConnected()) {
                return UcteElementStatus.BUSBAR_COUPLER_IN_OPERATION;
            } else {
                return UcteElementStatus.BUSBAR_COUPLER_OUT_OF_OPERATION;
            }
        }

        if (boundaryLine.isFictitious()) {
            if (boundaryLine.getTerminal().isConnected()) {
                return UcteElementStatus.EQUIVALENT_ELEMENT_IN_OPERATION;
            } else {
                return UcteElementStatus.EQUIVALENT_ELEMENT_OUT_OF_OPERATION;
            }
        } else {
            if (boundaryLine.getTerminal().isConnected()) {
                return UcteElementStatus.REAL_ELEMENT_IN_OPERATION;
            } else {
                return UcteElementStatus.REAL_ELEMENT_OUT_OF_OPERATION;
            }
        }
    }

    private static UcteElementStatus getStatus(Switch switchEl) {
        if (switchEl.isOpen()) {
            return UcteElementStatus.BUSBAR_COUPLER_OUT_OF_OPERATION;
        } else {
            return UcteElementStatus.BUSBAR_COUPLER_IN_OPERATION;
        }
    }

    private static boolean isSlackBus(Bus bus) {
        VoltageLevel vl = bus.getVoltageLevel();
        SlackTerminal slackTerminal = vl.getExtension(SlackTerminal.class);
        if (slackTerminal != null) {
            Terminal terminal = slackTerminal.getTerminal();
            return terminal.getBusBreakerView().getBus() == bus;
        }
        return false;
    }

    /**
     * Converts the {@link TwoWindingsTransformer} into a {@link UcteTransformer} and adds it to the ucteNetwork.
     * Also creates the adds the linked {@link UcteRegulation}
     *
     * @param ucteNetwork The target UcteNetwork
     * @param twoWindingsTransformer The two windings transformer we want to convert
     * @param context The context used to store temporary data during the conversion
     */
    private static void convertTwoWindingsTransformer(UcteNetwork ucteNetwork, TwoWindingsTransformer twoWindingsTransformer, UcteExporterContext context) {
        if (isTransformerYNode(twoWindingsTransformer)) {
            LOGGER.info("Transformer at boundary is exported {}", twoWindingsTransformer.getId());
            // The transformer element id contains references to the original UCTE nodes
            // (Inner node inside network and boundary XNode)
            // We can export it as a regular transformer
        }

        UcteElementId elementId = context.getNamingStrategy().getUcteElementId(twoWindingsTransformer);
        UcteElementStatus status = getStatus(twoWindingsTransformer);
        String elementName = twoWindingsTransformer.getProperty(ELEMENT_NAME_PROPERTY_KEY, null);

        double nominalPower = extractNominalPowerFromTransformer(twoWindingsTransformer, context);

        UcteTransformer ucteTransformer = new UcteTransformer(
                elementId,
                status,
                twoWindingsTransformer.getR(),
                twoWindingsTransformer.getX(),
                twoWindingsTransformer.getB(),
                getPermanentLimit(twoWindingsTransformer),
                elementName,
                twoWindingsTransformer.getRatedU2(),
                twoWindingsTransformer.getRatedU1(),
                nominalPower,
                twoWindingsTransformer.getG());
        ucteNetwork.addTransformer(ucteTransformer);

        convertRegulation(ucteNetwork, elementId, twoWindingsTransformer, context);
    }

    /**
     * Extract a nominal power value from the provided transformer. It should be present in the dedicated
     * {@link TwoWindingsTransformer} as the {@code ratedS} field. For retro-compatibility, if ratedS is {@code NaN},
     * also look in the {@code nomimalPower} property (now deprecated).
     * <br>
     * If both are absent, return default value {@code 99999} and log + report a warning
     * @param twoWindingsTransformer a transformer
     * @return The nominal power of the transformer
     */
    private static double extractNominalPowerFromTransformer(TwoWindingsTransformer twoWindingsTransformer,
                                                             UcteExporterContext context) {
        if (!Double.isNaN(twoWindingsTransformer.getRatedS())) {
            return twoWindingsTransformer.getRatedS();
        }
        String legacyNominalPowerProperty = twoWindingsTransformer.getProperty(NOMINAL_POWER_KEY, null);
        if (legacyNominalPowerProperty != null) {
            double legacyNominalPower = Double.parseDouble(legacyNominalPowerProperty);
            if (!Double.isNaN(legacyNominalPower)) {
                return legacyNominalPower;
            }
        }
        LOGGER.warn("Transformer {}: No nominal power provided. Defaulting to {}",
                twoWindingsTransformer.getId(),
                NOMINAL_POWER_NOVALUE);
        UcteExporterReports.nominalPowerMissing(context.getReportNode(),
                twoWindingsTransformer.getId(),
                NOMINAL_POWER_NOVALUE);
        return NOMINAL_POWER_NOVALUE;
    }

    /**
     * Creates and adds to the ucteNetwork the {@link UcteRegulation} linked to the TwoWindingsTransformer.
     * <li>{@link RatioTapChanger} into {@link UctePhaseRegulation}</li>
     * <li>{@link PhaseTapChanger} into {@link UcteAngleRegulation}</li>
     *
     * @param ucteNetwork The target UcteNetwork
     * @param ucteElementId The UcteElementId corresponding to the TwoWindingsTransformer
     * @param twoWindingsTransformer The TwoWindingTransformer we want to convert
     * @param context The context used to store temporary data during the conversion
     */
    private static void convertRegulation(UcteNetwork ucteNetwork, UcteElementId ucteElementId, TwoWindingsTransformer twoWindingsTransformer, UcteExporterContext context) {
        UctePhaseRegulation uctePhaseRegulation = twoWindingsTransformer.getOptionalRatioTapChanger()
                .filter(rtc -> hasSeveralSteps(rtc, twoWindingsTransformer.getId(), "ratio tap changer", context.getReportNode()))
                .map(rtc -> convertRatioTapChanger(twoWindingsTransformer, context.getReportNode())).orElse(null);
        UcteAngleRegulation ucteAngleRegulation = twoWindingsTransformer.getOptionalPhaseTapChanger()
                .filter(ptc -> hasSeveralSteps(ptc, twoWindingsTransformer.getId(), "phase tap changer", context.getReportNode()))
                .map(ptc -> convertPhaseTapChanger(twoWindingsTransformer, context.withCombinePhaseAngleRegulation(), context.getReportNode())).orElse(null);
        if (uctePhaseRegulation != null || ucteAngleRegulation != null) {
            ucteNetwork.addRegulation(new UcteRegulation(ucteElementId, uctePhaseRegulation, ucteAngleRegulation));
        }
    }

    /**
     * UCTE-DEF has no constant-step model for a single tap (n = 0 is read back as an incomplete regulation), so such a
     * tap changer is not exported, and reported.
     */
    private static boolean hasSeveralSteps(TapChanger<?, ?, ?, ?> tapChanger, String equipmentId, String tapChangerType,
                                           ReportNode reportNode) {
        if (tapChanger.getStepCount() > 1) {
            return true;
        }
        LOGGER.warn("Two windings transformer {}: {} with a single step not exported", equipmentId, tapChangerType);
        UcteExporterReports.singleStepTapChangerNotExported(reportNode, equipmentId, tapChangerType);
        return false;
    }

    /**
     * Creates the {@link UcteRegulation} linked to the twoWindingsTransformer
     *
     * @param twoWindingsTransformer The TwoWindingsTransformers containing the RatioTapChanger we want to convert
     * @param reportNode the reportNode used for functional logs
     * @return the UctePhaseRegulation needed to create a {@link UcteRegulation}
     * @see UcteConverterHelper#calculatePhaseDu(TwoWindingsTransformer)
     */
    private static UctePhaseRegulation convertRatioTapChanger(TwoWindingsTransformer twoWindingsTransformer, ReportNode reportNode) {
        LOGGER.trace("Converting iidm ratio tap changer of transformer {}", twoWindingsTransformer.getId());

        RatioTapChanger ratioTapChanger = twoWindingsTransformer.getRatioTapChanger();
        double du = calculatePhaseDu(twoWindingsTransformer);
        int neutralPosition = findNeutralTapPosition(ratioTapChanger);
        warnIfTapPositionRangeExtended(
                ratioTapChanger.getLowTapPosition(),
                ratioTapChanger.getHighTapPosition(),
                neutralPosition,
                twoWindingsTransformer.getId(),
                "ratio tap changer",
                reportNode
        );
        UcteConverterHelper.TapPositionRange range = computeTapPositionRange(
                ratioTapChanger.getLowTapPosition(), ratioTapChanger.getHighTapPosition(),
                ratioTapChanger.getTapPosition(), neutralPosition);
        checkRatioTapChangerDeviation(ratioTapChanger, du, neutralPosition, twoWindingsTransformer.getId(), reportNode);
        UctePhaseRegulation uctePhaseRegulation = new UctePhaseRegulation(
                du,
                range.n(),
                range.np(),
                Double.NaN);
        if (!Double.isNaN(ratioTapChanger.getRegulatingTargetV())) {
            uctePhaseRegulation.setU(ratioTapChanger.getRegulatingTargetV());
        }
        return uctePhaseRegulation;
    }

    /**
     * Determines the UcteAngleRegulationType and depending on it, creates the UcteAngleRegulation
     *
     * @param twoWindingsTransformer The TwoWindingsTransformers containing the PhaseTapChanger we want to convert
     * @param reportNode the reportNode used for functional logs
     * @return the UcteAngleRegulation needed to create a {@link UcteRegulation}
     * @see UcteAngleRegulation
     * @see UcteExporter#findRegulationType(TwoWindingsTransformer)
     */
    private static UcteAngleRegulation convertPhaseTapChanger(TwoWindingsTransformer twoWindingsTransformer,
                                                              boolean combinePhaseAngleRegulation,
                                                              ReportNode reportNode) {
        LOGGER.trace("Converting iidm Phase tap changer of transformer {}", twoWindingsTransformer.getId());
        PhaseTapChanger phaseTapChanger = twoWindingsTransformer.getPhaseTapChanger();
        int neutralPosition = findNeutralTapPosition(phaseTapChanger);
        warnIfTapPositionRangeExtended(
                phaseTapChanger.getLowTapPosition(),
                phaseTapChanger.getHighTapPosition(),
                neutralPosition,
                twoWindingsTransformer.getId(),
                "phase tap changer",
                reportNode
        );
        UcteConverterHelper.TapPositionRange range = computeTapPositionRange(
                phaseTapChanger.getLowTapPosition(),
                phaseTapChanger.getHighTapPosition(),
                phaseTapChanger.getTapPosition(),
                neutralPosition
        );
        UcteAngleRegulationType ucteAngleRegulationType = findRegulationType(twoWindingsTransformer);
        if (ucteAngleRegulationType == UcteAngleRegulationType.SYMM) {
            double du = calculateSymmAngleDu(twoWindingsTransformer);
            checkSymmAngleTapChangerDeviation(phaseTapChanger, du, neutralPosition, twoWindingsTransformer.getId(), reportNode);
            return new UcteAngleRegulation(du,
                    90,
                    range.n(),
                    range.np(),
                    calculateAngleP(twoWindingsTransformer),
                    ucteAngleRegulationType);
        } else {
            Complex duAndAngle = calculateAsymmAngleDuAndAngle(twoWindingsTransformer, combinePhaseAngleRegulation);
            double absDu = duAndAngle.abs();
            // a zero δu carries no angle information (and the argument of a zero complex is 0): as for the
            // equivalent SYMM regulation, theta is supposed to be 90° in that case
            double angle = absDu == 0 ? Math.PI / 2 : duAndAngle.getArgument();
            // the deviation check must use the geometric (pre-division) absDu: the actual IIDM tap steps march at
            // that value even when combinePhaseAngleRegulation divides absDu by the RTC's rho0 for the UCTE record
            double geometricAbsDu = calculateAsymmAngleDuAndAngle(twoWindingsTransformer, false).abs();
            checkAsymmAngleTapChangerDeviation(phaseTapChanger, geometricAbsDu, angle, neutralPosition, twoWindingsTransformer.getId(), reportNode);
            return new UcteAngleRegulation(absDu,
                    Math.toDegrees(angle),
                    range.n(),
                    range.np(),
                    calculateAngleP(twoWindingsTransformer),
                    ucteAngleRegulationType);
        }
    }

    /**
     * Logs a warning, and reports it, if the declared tap position range isn't symmetric around the neutral tap
     * position, i.e. if {@link UcteConverterHelper#computeTapPositionRange} had to extend it to stay symmetric.
     *
     * @param lowTapPosition  the tap changer's low tap position
     * @param highTapPosition the tap changer's high tap position
     * @param neutralPosition the neutral tap position, as found by {@code findNeutralTapPosition}
     * @param equipmentId     the id of the two windings transformer, used in the warning message
     * @param tapChangerType  type of the tap changer
     * @param reportNode      the reportNode used for functional logs
     */
    private static void warnIfTapPositionRangeExtended(int lowTapPosition,
                                                       int highTapPosition,
                                                       int neutralPosition,
                                                       String equipmentId,
                                                       String tapChangerType,
                                                       ReportNode reportNode) {
        int offsetLow = lowTapPosition - neutralPosition;
        int offsetHigh = highTapPosition - neutralPosition;
        if (offsetLow != -offsetHigh) {
            LOGGER.warn(
                    "Two windings transformer {}: tap position range extended on the shorter side to be centered on " +
                            "the neutral tap (low side spans {} positions, high side spans {})",
                    equipmentId,
                    Math.abs(offsetLow),
                    Math.abs(offsetHigh)
            );
            UcteExporterReports.tapPositionRangeExtended(reportNode,
                    equipmentId,
                    tapChangerType,
                    Math.abs(offsetLow),
                    Math.abs(offsetHigh));
        }
    }

    /**
     * @param twoWindingsTransformer The twoWindingsTransformer containing the PhaseTapChanger we want to convert
     * @return P (MW) of the angle regulation for the two windings transformer
     */
    private static double calculateAngleP(TwoWindingsTransformer twoWindingsTransformer) {
        return -twoWindingsTransformer.getPhaseTapChanger().getRegulationValue();
    }

    /**
     * Give the type of the UcteAngleRegulation
     *
     * @param twoWindingsTransformer containing the PhaseTapChanger we want to convert
     * @return The type of the UcteAngleRegulation
     */
    private static UcteAngleRegulationType findRegulationType(TwoWindingsTransformer twoWindingsTransformer) {
        if (isSymm(twoWindingsTransformer)) {
            return UcteAngleRegulationType.SYMM;
        } else {
            return UcteAngleRegulationType.ASYM;
        }
    }

    private static boolean isSymm(TwoWindingsTransformer twoWindingsTransformer) {
        PhaseTapChanger phaseTapChanger = twoWindingsTransformer.getPhaseTapChanger();
        boolean allAlphasZero = true;
        for (int i = phaseTapChanger.getLowTapPosition(); i <= phaseTapChanger.getHighTapPosition(); i++) {
            PhaseTapChangerStep step = phaseTapChanger.getStep(i);
            if (step.getRho() != 1) {
                return false;
            }
            allAlphasZero &= step.getAlpha() == 0;
        }
        // A regulation where every step is neutral (zero δu) cannot be told apart between SYMM and ASYM: both are
        // equivalent then. We keep ASYM, which is the most generic type, so that such a regulation imported from
        // an ASYM UCTE file round-trips unchanged.
        return !allAlphasZero;
    }

    private static void setSwitchCurrentLimit(UcteLine ucteLine, Switch sw, UcteExporterContext context) {
        boolean wasSet = false;
        if (sw.hasProperty(CURRENT_LIMIT_PROPERTY_KEY)) {
            try {
                ucteLine.setCurrentLimit(Integer.parseInt(sw.getProperty(CURRENT_LIMIT_PROPERTY_KEY)));
                wasSet = true;
            } catch (NumberFormatException e) {
                LOGGER.debug("Couldn't parse number '{}': {}",
                        sw.getProperty(CURRENT_LIMIT_PROPERTY_KEY),
                        e.getMessage());
            }
        }
        if (!wasSet) {
            ucteLine.setCurrentLimit(null);
            LOGGER.warn("Switch {}: No current limit provided", sw.getId());
            UcteExporterReports.switchCurrentLimitMissing(context.getReportNode(), sw.getId());
        }
    }

    private static UctePowerPlantType energySourceToUctePowerPlantType(Generator generator) {
        if (generator.hasProperty(POWER_PLANT_TYPE_PROPERTY_KEY)) {
            return UctePowerPlantType.valueOf(generator.getProperty(POWER_PLANT_TYPE_PROPERTY_KEY));
        }
        switch (generator.getEnergySource()) {
            case HYDRO:
                return UctePowerPlantType.H;
            case NUCLEAR:
                return UctePowerPlantType.N;
            case THERMAL:
                return UctePowerPlantType.C;
            case WIND:
                return UctePowerPlantType.W;
            default:
                return UctePowerPlantType.F;
        }
    }

    private static Integer getPermanentLimit(Branch<?> branch) {
        Optional<Double> permanentLimit1 = branch.getCurrentLimits1().map(CurrentLimits::getPermanentLimit);
        Optional<Double> permanentLimit2 = branch.getCurrentLimits2().map(CurrentLimits::getPermanentLimit);
        if (permanentLimit1.isPresent() && permanentLimit2.isPresent()) {
            return (int) Double.min(permanentLimit1.get(), permanentLimit2.get());
        } else {
            return permanentLimit1.map(Double::intValue).orElseGet(() -> permanentLimit2.isPresent() ? permanentLimit2.get().intValue() : null);
        }
    }

    static NamingStrategy findNamingStrategy(String name, List<NamingStrategy> namingStrategies) {
        Objects.requireNonNull(namingStrategies);

        if (namingStrategies.size() == 1 && name == null) {
            // no information to select the implementation but only one naming strategy, so we can use it by default
            // (that is the most common use case)
            return namingStrategies.getFirst();
        } else {
            if (namingStrategies.size() > 1 && name == null) {
                // several naming strategies and no information to select which one to choose, we can only throw
                // an exception
                List<String> namingStrategyNames = namingStrategies.stream().map(NamingStrategy::getName).toList();
                throw new PowsyblException("Several naming strategy implementations found (" + namingStrategyNames
                        + "), you must add properties to select the implementation");
            }
            return namingStrategies.stream()
                    .filter(ns -> ns.getName().equals(name))
                    .findFirst()
                    .orElseThrow(() -> new PowsyblException("NamingStrategy '" + name + "' not found"));
        }
    }

    static List<UcteExportPostProcessor> findPostProcessors(List<String> names, List<UcteExportPostProcessor> postProcessors) {
        return names.stream()
                .map(name -> postProcessors.stream()
                        .filter(pp -> pp.getName().equals(name))
                        .findFirst()
                        .orElseThrow(() -> new PowsyblException("UCTE export post-processor '" + name + "' not found")))
                .toList();
    }

}
