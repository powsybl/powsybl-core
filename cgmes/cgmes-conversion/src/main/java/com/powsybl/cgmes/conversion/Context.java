/**
 * Copyright (c) 2019, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */

package com.powsybl.cgmes.conversion;

import com.powsybl.cgmes.conversion.Conversion.Config;
import com.powsybl.cgmes.conversion.elements.TerminalConversion;
import com.powsybl.cgmes.conversion.elements.dc.DCMapping;
import com.powsybl.cgmes.conversion.naming.NamingStrategy;
import com.powsybl.cgmes.extensions.CgmesTapChangers;
import com.powsybl.cgmes.model.CgmesModel;
import com.powsybl.cgmes.model.CgmesNames;
import com.powsybl.cgmes.model.PowerFlow;
import com.powsybl.commons.report.ReportNode;
import com.powsybl.iidm.network.*;
import com.powsybl.triplestore.api.PropertyBag;
import com.powsybl.triplestore.api.PropertyBags;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * @author Luma Zamarreño {@literal <zamarrenolm at aia.es>}
 */
public class Context {

    public Context(CgmesModel cgmes, Config config, Network network) {
        this(cgmes, config, network, ReportNode.NO_OP);
    }

    public Context(CgmesModel cgmes, Config config, Network network, ReportNode reportNode) {
        this.cgmes = Objects.requireNonNull(cgmes);
        this.config = Objects.requireNonNull(config);
        this.network = Objects.requireNonNull(network);
        pushReportNode(Objects.requireNonNull(reportNode));

        // Even if the CGMES model is node-breaker,
        // we could decide to ignore the connectivity nodes and
        // create buses directly from topological nodes,
        // the configuration says if we are performing the conversion
        // based on existing node-breaker info
        nodeBreaker = cgmes.isNodeBreaker() && !config.importNodeBreakerAsBusBreaker();

        namingStrategy = config.getNamingStrategy();
        cgmesBoundary = new CgmesBoundary(cgmes);
        nodeContainerMapping = new NodeContainerMapping(this);
        terminalMapping = new TerminalMapping();
        limitsMapping = new LimitsMapping(this);
        regulatingControlMapping = new RegulatingControlMapping(this);
        nodeMapping = new NodeMapping(this);
        dcMapping = new DCMapping(this);

        cachedGroupedTransformerEnds = new HashMap<>();
        cachedGroupedRatioTapChangers = new HashMap<>();
        cachedGroupedRatioTapChangerTablePoints = new HashMap<>();
        cachedGroupedPhaseTapChangers = new HashMap<>();
        cachedGroupedPhaseTapChangerTablePoints = new HashMap<>();
        cachedGroupedShuntCompensatorPoints = new HashMap<>();
        cachedGroupedReactiveCapabilityCurveData = new HashMap<>();

        buildCaches();

        cgmesTerminals = new HashMap<>();
        cgmesDcTerminals = new HashMap<>();
        ratioTapChangers = new HashMap<>();
        phaseTapChangers = new HashMap<>();
        regulatingControls = new HashMap<>();
        operationalLimits = new HashMap<>();
        generatingUnits = new HashMap<>();
        equivalentInjections = new HashMap<>();
        svVoltages = new HashMap<>();
        switches = new HashMap<>();
    }

    public CgmesModel cgmes() {
        return cgmes;
    }

    public Network network() {
        return network;
    }

    public Config config() {
        return config;
    }

    public boolean nodeBreaker() {
        return nodeBreaker;
    }

    public NamingStrategy namingStrategy() {
        return namingStrategy;
    }

    public TerminalMapping terminalMapping() {
        return terminalMapping;
    }

    public void convertedTerminal(String terminalId, Terminal t, int n, PowerFlow f) {
        // Record the mapping between CGMES and IIDM terminals
        terminalMapping().add(terminalId, t, n);
        // Update the power flow at terminal. Check that IIDM allows setting it
        if (f.defined() && setPQAllowed(t)) {
            t.setP(f.p());
            t.setQ(f.q());
        }
    }

    public void convertedTerminalWithOnlyEq(String terminalId, Terminal t, int n) {
        // Record the mapping between CGMES and IIDM terminals
        terminalMapping().add(terminalId, t, n);
    }

    private boolean setPQAllowed(Terminal t) {
        return t.getConnectable().getType() != IdentifiableType.BUSBAR_SECTION;
    }

    public NodeMapping nodeMapping() {
        return nodeMapping;
    }

    public NodeContainerMapping nodeContainerMapping() {
        return nodeContainerMapping;
    }

    public DCMapping dcMapping() {
        return dcMapping;
    }

    public CgmesBoundary boundary() {
        return cgmesBoundary;
    }

    public LimitsMapping limitsMapping() {
        return limitsMapping;
    }

    public RegulatingControlMapping regulatingControlMapping() {
        return regulatingControlMapping;
    }

    public static String boundaryVoltageLevelId(String nodeId) {
        Objects.requireNonNull(nodeId);
        return nodeId + "_VL";
    }

    public static String boundarySubstationId(String nodeId) {
        Objects.requireNonNull(nodeId);
        return nodeId + "_S";
    }

    private void buildCaches() {
        buildCache(cachedGroupedTransformerEnds, cgmes().transformerEnds(), CgmesNames.POWER_TRANSFORMER);
        buildCache(cachedGroupedRatioTapChangers, cgmes().ratioTapChangers(), CgmesNames.POWER_TRANSFORMER);
        buildCache(cachedGroupedRatioTapChangerTablePoints, cgmes().ratioTapChangerTablePoints(), CgmesNames.RATIO_TAP_CHANGER_TABLE);
        buildCache(cachedGroupedPhaseTapChangers, cgmes().phaseTapChangers(), CgmesNames.POWER_TRANSFORMER);
        buildCache(cachedGroupedPhaseTapChangerTablePoints, cgmes().phaseTapChangerTablePoints(), CgmesNames.PHASE_TAP_CHANGER_TABLE);
        buildCache(cachedGroupedShuntCompensatorPoints, cgmes().nonlinearShuntCompensatorPoints(), "Shunt");
        buildCache(cachedGroupedReactiveCapabilityCurveData, cgmes().reactiveCapabilityCurveData(), "ReactiveCapabilityCurve");
    }

    private void buildCache(Map<String, PropertyBags> cache, PropertyBags ps, String groupName) {
        ps.forEach(p -> {
            String groupId = p.getId(groupName);
            cache.computeIfAbsent(groupId, b -> new PropertyBags()).add(p);
        });
    }

    public PropertyBags transformerEnds(String transformerId) {
        return cachedGroupedTransformerEnds.getOrDefault(transformerId, new PropertyBags());
    }

    public PropertyBags ratioTapChangers(String transformerId) {
        return cachedGroupedRatioTapChangers.getOrDefault(transformerId, new PropertyBags());
    }

    public PropertyBags ratioTapChangerTablePoints(String tableId) {
        return cachedGroupedRatioTapChangerTablePoints.getOrDefault(tableId, new PropertyBags());
    }

    public PropertyBags phaseTapChangers(String transformerId) {
        return cachedGroupedPhaseTapChangers.getOrDefault(transformerId, new PropertyBags());
    }

    public PropertyBags phaseTapChangerTablePoints(String tableId) {
        return cachedGroupedPhaseTapChangerTablePoints.getOrDefault(tableId, new PropertyBags());
    }

    public PropertyBags nonlinearShuntCompensatorPoints(String shuntId) {
        return cachedGroupedShuntCompensatorPoints.getOrDefault(shuntId, new PropertyBags());
    }

    public PropertyBags reactiveCapabilityCurveData(String curveId) {
        return cachedGroupedReactiveCapabilityCurveData.getOrDefault(curveId, new PropertyBags());
    }

    public void buildUpdateCache() {
        buildUpdateCache(cgmesTerminals, cgmes.terminals(), CgmesNames.TERMINAL);
        buildUpdateCache(cgmesDcTerminals, cgmes.dcTerminals(), CgmesNames.DC_TERMINAL);
        buildUpdateCache(ratioTapChangers, cgmes.ratioTapChangers(), CgmesNames.RATIO_TAP_CHANGER);
        buildUpdateCache(phaseTapChangers, cgmes.phaseTapChangers(), CgmesNames.PHASE_TAP_CHANGER);
        buildUpdateCache(regulatingControls, cgmes.regulatingControls(), CgmesNames.REGULATING_CONTROL);
        buildUpdateCache(operationalLimits, cgmes.operationalLimits(), CgmesNames.OPERATIONAL_LIMIT);
        buildUpdateCache(generatingUnits, cgmes.generatingUnits(), CgmesNames.GENERATING_UNIT);
        buildUpdateCache(equivalentInjections, cgmes.equivalentInjections(), CgmesNames.EQUIVALENT_INJECTION);
        buildUpdateCache(svVoltages, cgmes.svVoltages(), CgmesNames.TOPOLOGICAL_NODE);
        buildUpdateCache(switches, cgmes.switches(), CgmesNames.SWITCH);
        if (config.updateOnlyObjectsInFiles()) {
            buildUpdateScope();
        }
    }

    // The elements of the cached objects: by id or alias, else by a reference in a property, a tap changer or a limits group
    private void buildUpdateScope() {
        Set<String> notFoundControls = addToUpdateScope(List.of(regulatingControls));
        Set<String> notFoundUnits = addToUpdateScope(List.of(generatingUnits));
        Set<String> notFoundInjections = addToUpdateScope(List.of(equivalentInjections));
        Set<String> notFoundOthers = addToUpdateScope(List.of(cgmesTerminals, cgmesDcTerminals, ratioTapChangers, phaseTapChangers,
                operationalLimits, switches));
        cgmesTerminals.keySet().stream()
                .map(id -> network.getIdentifiable(TerminalConversion.fictitiousSwitchId(id)))
                .filter(Objects::nonNull)
                .forEach(updateScope::add);
        if (!notFoundControls.isEmpty() || !notFoundUnits.isEmpty() || !notFoundInjections.isEmpty()) {
            // Only these types refer to a regulating control, a generating unit or an equivalent injection
            Stream.<Stream<? extends Identifiable<?>>>of(network.getGeneratorStream(), network.getShuntCompensatorStream(),
                    network.getStaticVarCompensatorStream(), network.getBoundaryLineStream(),
                    network.getTwoWindingsTransformerStream(), network.getThreeWindingsTransformerStream())
                .flatMap(identifiables -> identifiables)
                .filter(identifiable -> notFoundControls.contains(identifiable.getProperty(Conversion.PROPERTY_REGULATING_CONTROL))
                    || notFoundUnits.contains(identifiable.getProperty(Conversion.PROPERTY_GENERATING_UNIT))
                    || notFoundInjections.contains(identifiable.getProperty(Conversion.PROPERTY_EQUIVALENT_INJECTION))
                    || !notFoundControls.isEmpty() && tapChangerReferences(identifiable).anyMatch(notFoundControls::contains))
                .forEach(updateScope::add);
        }
        if (!notFoundOthers.isEmpty()) {
            network.getIdentifiables().forEach(identifiable -> {
                if (cgmesReferences(identifiable).anyMatch(notFoundOthers::contains)) {
                    updateScope.add(identifiable);
                }
            });
        }
    }

    // Adds the identifiables of the ids of the caches to the update scope, and returns the ids that are not in the network
    private Set<String> addToUpdateScope(List<Map<String, PropertyBag>> caches) {
        Set<String> notFound = new HashSet<>();
        caches.forEach(cache -> cache.keySet().forEach(id -> {
            Identifiable<?> identifiable = network.getIdentifiable(id);
            if (identifiable != null) {
                updateScope.add(identifiable);
            } else {
                notFound.add(id);
            }
        }));
        return notFound;
    }

    private static Stream<String> tapChangerReferences(Identifiable<?> identifiable) {
        return identifiable.getExtensionByName(CgmesTapChangers.NAME) instanceof CgmesTapChangers<?> tapChangers
                ? tapChangers.getTapChangers().stream()
                    .flatMap(tapChanger -> Stream.of(tapChanger.getId(), tapChanger.getControlId()))
                    .filter(Objects::nonNull)
                : Stream.empty();
    }

    private static Stream<String> cgmesReferences(Identifiable<?> identifiable) {
        Stream<String> propertyValues = Stream.concat(Stream.<PropertiesHolder>of(identifiable), limitsGroups(identifiable))
                .flatMap(holder -> holder.getPropertyNames().stream().map(holder::getProperty))
                .flatMap(value -> Arrays.stream(value.split(";")));
        return Stream.concat(propertyValues, tapChangerReferences(identifiable));
    }

    private static Stream<OperationalLimitsGroup> limitsGroups(Identifiable<?> identifiable) {
        return switch (identifiable) {
            case Branch<?> branch ->
                Stream.concat(branch.getOperationalLimitsGroups1().stream(), branch.getOperationalLimitsGroups2().stream());
            case ThreeWindingsTransformer t3w -> t3w.getLegStream().flatMap(leg -> leg.getOperationalLimitsGroups().stream());
            case FlowsLimitsHolder holder -> holder.getOperationalLimitsGroups().stream();
            default -> Stream.empty();
        };
    }

    /**
     * The elements to update when the update is only for the objects in the files: the elements of the cached objects
     * and the elements of the given ids.
     */
    public Set<Identifiable<?>> updateScope(Collection<String> ids) {
        Set<Identifiable<?>> scope = new LinkedHashSet<>(updateScope);
        ids.stream().map(network::getIdentifiable).filter(Objects::nonNull).forEach(scope::add);
        return scope;
    }

    private static void buildUpdateCache(Map<String, PropertyBag> cache, PropertyBags cgmesPropertyBags, String tagId) {
        cgmesPropertyBags.forEach(p -> {
            String id = p.getId(tagId);
            cache.put(id, p);
        });
    }

    public PropertyBag cgmesTerminal(String id) {
        return cgmesTerminals.get(id);
    }

    public PropertyBag cgmesDcTerminal(String id) {
        return cgmesDcTerminals.get(id);
    }

    public PropertyBag ratioTapChanger(String id) {
        return ratioTapChangers.get(id);
    }

    public PropertyBag phaseTapChanger(String id) {
        return phaseTapChangers.get(id);
    }

    public PropertyBag regulatingControl(String id) {
        return regulatingControls.get(id);
    }

    public PropertyBag operationalLimit(String id) {
        return operationalLimits.get(id);
    }

    public PropertyBag generatingUnit(String id) {
        return generatingUnits.get(id);
    }

    public PropertyBag equivalentInjection(String id) {
        return equivalentInjections.get(id);
    }

    public PropertyBag svVoltage(String id) {
        return svVoltages.get(id);
    }

    public PropertyBag cgmesSwitch(String id) {
        return switches.get(id);
    }

    // Handling issues found during conversion

    public ReportNode getReportNode() {
        return network.getReportNodeContext().getReportNode();
    }

    public void pushReportNode(ReportNode node) {
        network.getReportNodeContext().pushReportNode(node);
    }

    public ReportNode popReportNode() {
        return network.getReportNodeContext().popReportNode();
    }

    private enum ConversionIssueCategory {
        INVALID("Invalid"),
        IGNORED("Ignored"),
        MISSING("Missing"),
        FIXED("Fixed"),
        PENDING("Pending");

        ConversionIssueCategory(String description) {
            this.description = description;
        }

        @Override
        public String toString() {
            return description;
        }

        private final String description;
    }

    public void invalid(String what, String reason) {
        handleIssue(ConversionIssueCategory.INVALID, what, reason);
    }

    public void invalid(String what, Supplier<String> reason) {
        handleIssue(ConversionIssueCategory.INVALID, what, reason);
    }

    public void ignored(String what, String reason) {
        handleIssue(ConversionIssueCategory.IGNORED, what, reason);
    }

    public void ignored(String what, Supplier<String> reason) {
        handleIssue(ConversionIssueCategory.IGNORED, what, reason);
    }

    public void pending(String what, Supplier<String> reason) {
        handleIssue(ConversionIssueCategory.PENDING, what, reason);
    }

    public void fixed(String what, String reason) {
        handleIssue(ConversionIssueCategory.FIXED, what, reason);
    }

    public void fixed(String what, Supplier<String> reason) {
        handleIssue(ConversionIssueCategory.FIXED, what, reason);
    }

    public void fixed(String what, String reason, double wrong, double fixed) {
        Supplier<String> reason1 = () -> String.format("%s. Wrong %.4f, was fixed to %.4f", reason, wrong, fixed);
        handleIssue(ConversionIssueCategory.FIXED, what, reason1);
    }

    public void missing(String what) {
        String reason1 = "";
        handleIssue(ConversionIssueCategory.MISSING, what, reason1);
    }

    public void missing(String what, Supplier<String> reason) {
        handleIssue(ConversionIssueCategory.MISSING, what, reason);
    }

    public void missing(String what, double defaultValue) {
        Supplier<String> reason1 = () -> String.format("Using default value %.4f", defaultValue);
        handleIssue(ConversionIssueCategory.MISSING, what, reason1);
    }

    private void handleIssue(ConversionIssueCategory category, String what, String reason) {
        handleIssue(category, what, () -> reason);
    }

    private void handleIssue(ConversionIssueCategory category, String what, Supplier<String> reason) {
        logIssue(category, what, reason);
    }

    private static void logIssue(ConversionIssueCategory category, String what, Supplier<String> reason) {
        if (LOG.isWarnEnabled()) {
            String r = reason.get();
            if (r.isEmpty()) {
                LOG.warn("{}: {}", category, what);
            } else {
                LOG.warn("{}: {}. Reason: {}", category, what, r);
            }
        }
    }

    private final CgmesModel cgmes;
    private final Network network;
    private final Config config;

    private final boolean nodeBreaker;
    private final NamingStrategy namingStrategy;
    private final NodeContainerMapping nodeContainerMapping;
    private final CgmesBoundary cgmesBoundary;
    private final TerminalMapping terminalMapping;
    private final NodeMapping nodeMapping;
    private final LimitsMapping limitsMapping;
    private final RegulatingControlMapping regulatingControlMapping;
    private final DCMapping dcMapping;

    private final Map<String, PropertyBags> cachedGroupedTransformerEnds;
    private final Map<String, PropertyBags> cachedGroupedRatioTapChangers;
    private final Map<String, PropertyBags> cachedGroupedRatioTapChangerTablePoints;
    private final Map<String, PropertyBags> cachedGroupedPhaseTapChangers;
    private final Map<String, PropertyBags> cachedGroupedPhaseTapChangerTablePoints;
    private final Map<String, PropertyBags> cachedGroupedShuntCompensatorPoints;
    private final Map<String, PropertyBags> cachedGroupedReactiveCapabilityCurveData;

    private final Map<String, PropertyBag> cgmesTerminals;
    private final Map<String, PropertyBag> cgmesDcTerminals;
    private final Map<String, PropertyBag> ratioTapChangers;
    private final Map<String, PropertyBag> phaseTapChangers;
    private final Map<String, PropertyBag> regulatingControls;
    private final Map<String, PropertyBag> operationalLimits;
    private final Map<String, PropertyBag> generatingUnits;
    private final Map<String, PropertyBag> equivalentInjections;
    private final Map<String, PropertyBag> svVoltages;
    private final Map<String, PropertyBag> switches;
    private final Set<Identifiable<?>> updateScope = new LinkedHashSet<>();
    private static final Logger LOG = LoggerFactory.getLogger(Context.class);
}
