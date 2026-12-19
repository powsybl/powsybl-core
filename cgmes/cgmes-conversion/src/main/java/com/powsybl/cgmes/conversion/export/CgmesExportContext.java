/**
 * Copyright (c) 2020, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.conversion.export;

import com.fasterxml.uuid.Generators;
import com.powsybl.cgmes.conversion.CgmesExport.ExportParameters;
import com.powsybl.cgmes.conversion.export.CgmesRecords.GeographicalRegionEq;
import com.powsybl.cgmes.conversion.export.CgmesRecords.SubGeographicalRegionEq;
import com.powsybl.cgmes.conversion.naming.CgmesObjectReference;
import com.powsybl.cgmes.conversion.naming.IdentityNamingStrategy;
import com.powsybl.cgmes.conversion.naming.NamingStrategy;
import com.powsybl.cgmes.conversion.naming.NamingStrategyFactory;
import com.powsybl.cgmes.extensions.*;
import com.powsybl.cgmes.model.*;
import com.powsybl.cgmes.model.statement.CgmesStatement;
import com.powsybl.commons.PowsyblException;
import com.powsybl.commons.report.ReportNode;
import com.powsybl.iidm.network.*;
import com.powsybl.iidm.network.Identifiable;
import com.powsybl.iidm.network.events.NetworkEvent;
import com.powsybl.triplestore.api.PropertyBag;
import org.apache.commons.lang3.tuple.Pair;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.ZonedDateTime;
import java.util.*;
import java.util.stream.Collectors;

import static com.powsybl.cgmes.conversion.Conversion.*;
import static com.powsybl.cgmes.conversion.export.CgmesExportUtil.hasDifferentTNsAtBothEnds;
import static com.powsybl.cgmes.conversion.naming.CgmesObjectReference.Part.*;
import static com.powsybl.cgmes.conversion.naming.CgmesObjectReference.ref;

/**
 * @author Miora Ralambotiana {@literal <miora.ralambotiana at rte-france.com>}
 */
public class CgmesExportContext {

    private static final String DEFAULT_REGION = "default region";

    private CgmesNamespace.Cim cim = CgmesNamespace.CIM_16;
    private CgmesTopologyKind topologyKind = CgmesTopologyKind.NODE_BREAKER;
    private ZonedDateTime scenarioTime = ZonedDateTime.now();
    private ZonedDateTime modelCreated = null;
    private ReportNode reportNode = ReportNode.NO_OP;
    private String businessProcess = DEFAULT_BUSINESS_PROCESS;
    private NamingStrategy namingStrategy = new IdentityNamingStrategy();
    private String modelingAuthoritySet = null;
    private String modelDescription = null;
    private String modelVersion = null;
    private String boundaryEqId = null;
    private String boundaryTpId = null;
    private List<String> profiles = null;
    private String baseName = null;
    public static final boolean CGM_EXPORT_VALUE = false;
    public static final boolean EXPORT_BOUNDARY_POWER_FLOWS_DEFAULT_VALUE = true;
    public static final boolean EXPORT_POWER_FLOWS_FOR_SWITCHES_DEFAULT_VALUE = true;
    public static final boolean EXPORT_TRANSFORMERS_WITH_HIGHEST_VOLTAGE_AT_END1_DEFAULT_VALUE = false;
    public static final boolean ENCODE_IDS_DEFAULT_VALUE = true;
    public static final boolean EXPORT_LOAD_FLOW_STATUS_DEFAULT_VALUE = true;
    public static final boolean EXPORT_ALL_LIMITS_GROUP_DEFAULT_VALUE = true;
    public static final boolean EXPORT_GENERATORS_IN_LOCAL_REGULATION_MODE_DEFAULT_VALUE = false;
    // From QoCDC 3.3.1 rules IGMConvergence, KirchhoffsFirstLaw, ... that refer to SV_INJECTION_LIMIT=0.1
    public static final double MAX_P_MISMATCH_CONVERGED_DEFAULT_VALUE = 0.1;
    public static final double MAX_Q_MISMATCH_CONVERGED_DEFAULT_VALUE = 0.1;
    public static final double POWER_TRANSFORMER_END_RATED_S_DEFAULT_VALUE = 100.0;
    public static final boolean EXPORT_SV_INJECTIONS_FOR_SLACKS_DEFAULT_VALUE = true;
    public static final String DEFAULT_MODELING_AUTHORITY_SET_VALUE = "powsybl.org";
    public static final UUID DEFAULT_UUID_NAMESPACE = Generators.nameBasedGenerator().generate(DEFAULT_MODELING_AUTHORITY_SET_VALUE);
    public static final String DEFAULT_BUSINESS_PROCESS = "1D";
    public static final boolean UPDATE_DEPENDENCIES_DEFAULT_VALUE = true;

    private boolean exportBoundaryPowerFlows = EXPORT_BOUNDARY_POWER_FLOWS_DEFAULT_VALUE;
    private boolean exportFlowsForSwitches = EXPORT_POWER_FLOWS_FOR_SWITCHES_DEFAULT_VALUE;
    private boolean exportTransformersWithHighestVoltageAtEnd1 = EXPORT_TRANSFORMERS_WITH_HIGHEST_VOLTAGE_AT_END1_DEFAULT_VALUE;
    private boolean exportLoadFlowStatus = EXPORT_LOAD_FLOW_STATUS_DEFAULT_VALUE;
    private boolean exportAllLimitsGroup = EXPORT_ALL_LIMITS_GROUP_DEFAULT_VALUE;
    private boolean exportGeneratorsInLocalRegulationMode = EXPORT_GENERATORS_IN_LOCAL_REGULATION_MODE_DEFAULT_VALUE;
    private double maxPMismatchConverged = MAX_P_MISMATCH_CONVERGED_DEFAULT_VALUE;
    private double maxQMismatchConverged = MAX_Q_MISMATCH_CONVERGED_DEFAULT_VALUE;
    private boolean isExportSvInjectionsForSlacks = EXPORT_SV_INJECTIONS_FOR_SLACKS_DEFAULT_VALUE;
    private boolean updateDependencies = UPDATE_DEPENDENCIES_DEFAULT_VALUE;
    private boolean exportEquipment = false;
    private Collection<Identifiable<?>> sshExportedIdentifiables;
    private List<CgmesStatement> sshStatements;
    private List<NetworkEvent> sshDifferenceEvents;
    private List<CgmesStatement> sshDifferenceReverseStatements;
    private List<CgmesStatement> sshDifferenceForwardStatements;
    private SshExportedIdentifiables.UnsupportedChangeBehavior sshDifferenceUnsupportedChangeBehavior;
    private List<NetworkEvent> eqDifferenceEvents;
    private SshExportedIdentifiables.UnsupportedChangeBehavior eqDifferenceUnsupportedChangeBehavior;
    private boolean encodeIds = ENCODE_IDS_DEFAULT_VALUE;
    private final Map<Double, BaseVoltageSource> baseVoltageMapping = new HashMap<>();
    private final Map<String, GeographicalRegionEq> regionsById = new HashMap<>();
    private final Map<String, SubGeographicalRegionEq> subRegionsById = new HashMap<>();
    private final Map<String, String> substationsSubRegion = new HashMap<>();
    private final Map<String, String> fictitiousContainers = new HashMap<>();
    private final Map<String, Bus> topologicalNodes = new HashMap<>();
    private final ReferenceDataProvider referenceDataProvider;
    private String cgmExportWithTp;

    public String getFictitiousContainerFor(Identifiable<?> id) {
        return fictitiousContainers.get(id.getId());
    }

    public void setFictitiousContainerFor(Identifiable<?> id, String containerId) {
        fictitiousContainers.put(id.getId(), containerId);
    }

    /**
     * Creates an export context that is not bound to any network.
     *
     * @deprecated Use {@link #CgmesExportContext(Network)} instead.
     *             Building a context without parameters is no longer supported:
     *             all constructors will require at least the network being exported.
     */
    @Deprecated(since = "7.4.0", forRemoval = true)
    public CgmesExportContext() {
        referenceDataProvider = null;
    }

    public CgmesExportContext(Network network) {
        this(network, null, NamingStrategyFactory.create(NamingStrategyFactory.IDENTITY, DEFAULT_UUID_NAMESPACE));
    }

    public CgmesExportContext(Network network, ReferenceDataProvider referenceDataProvider) {
        this(network, referenceDataProvider, NamingStrategyFactory.create(NamingStrategyFactory.IDENTITY, DEFAULT_UUID_NAMESPACE));
    }

    public CgmesExportContext(Network network, UUID uuidNamespace) {
        this(network, null, NamingStrategyFactory.create(NamingStrategyFactory.IDENTITY, uuidNamespace));
    }

    public CgmesExportContext(Network network, ReferenceDataProvider referenceDataProvider, UUID uuidNamespace) {
        this(network, referenceDataProvider, NamingStrategyFactory.create(NamingStrategyFactory.IDENTITY, uuidNamespace));
    }

    public CgmesExportContext(Network network, ReferenceDataProvider referenceDataProvider, NamingStrategy namingStrategy) {
        this(network, referenceDataProvider, namingStrategy, ReportNode.NO_OP, null);
    }

    public CgmesExportContext(Network network, ReferenceDataProvider referenceDataProvider,
                              NamingStrategy namingStrategy, ReportNode reportNode, ExportParameters exportParameters) {
        setReportNode(reportNode);
        this.referenceDataProvider = referenceDataProvider;
        this.namingStrategy = namingStrategy;
        scenarioTime = network.getCaseDate();
        addParameters(exportParameters);
        computeCimVersion(exportParameters, network);
        computeTopologyKind(exportParameters, network);
        computeModelingAuthoritySet(exportParameters, referenceDataProvider);
        computeBoundaryIds(exportParameters, network);
        computeSubstationMapping(network);
        computeBaseVoltageMapping(network);
    }

    private void addParameters(ExportParameters exportParameters) {
        if (exportParameters != null) {
            setExportBoundaryPowerFlows(exportParameters.exportBoundaryPowerFlows());
            setExportFlowsForSwitches(exportParameters.exportFlowsForSwitches());
            setExportTransformersWithHighestVoltageAtEnd1(exportParameters.exportTransformersWithHighestVoltageAtEnd1());
            setExportLoadFlowStatus(exportParameters.exportLoadFlowStatus());
            setExportAllLimitsGroup(exportParameters.exportAllLimitsGroup());
            setExportGeneratorsInLocalRegulationMode(exportParameters.exportGeneratorsInLocalRegulationMode());
            setMaxPMismatchConverged(exportParameters.maxPMismatchConverged());
            setMaxQMismatchConverged(exportParameters.maxQMismatchConverged());
            setExportSvInjectionsForSlacks(exportParameters.exportSvInjectionsForSlacks());
            setEncodeIds(exportParameters.encodeIds());
            setBusinessProcess(exportParameters.businessProcess());
            setModelDescription(exportParameters.modelDescription());
            setModelVersion(exportParameters.modelVersion());
            setProfiles(exportParameters.profiles());
            setBaseName(exportParameters.baseName());
            setUpdateDependencies(exportParameters.updateDependencies());
            setCgmExportWithTp(exportParameters.cgmExportWithTp());
        }
    }

    private void computeCimVersion(ExportParameters exportParameters, Network network) {
        if (exportParameters != null && exportParameters.cimVersion() != null) {
            setCimVersion(Integer.parseInt(exportParameters.cimVersion()));
        } else if (network.getExtension(CimCharacteristics.class) != null) {
            setCimVersion(network.getExtension(CimCharacteristics.class).getCimVersion());
        }
    }

    private void computeTopologyKind(ExportParameters exportParameters, Network network) {
        if (exportParameters != null && exportParameters.topologyKind() != null) {
            setTopologyKind(Enum.valueOf(CgmesTopologyKind.class, exportParameters.topologyKind()));
        } else if (network.getExtension(CimCharacteristics.class) != null) {
            setTopologyKind(network.getExtension(CimCharacteristics.class).getTopologyKind());
        } else {
            CgmesTopologyKind topologyKindForExport = detectNetworkTopologyKind(network);
            if (topologyKindForExport == CgmesTopologyKind.MIXED_TOPOLOGY) {
                if (getCimVersion() == 16) {
                    topologyKindForExport = CgmesTopologyKind.BUS_BRANCH;
                } else {
                    topologyKindForExport = CgmesTopologyKind.NODE_BREAKER;
                }
            }
            setTopologyKind(topologyKindForExport);
        }
    }

    private CgmesTopologyKind detectNetworkTopologyKind(Network network) {
        long nodeBreakerVoltageLevelsCount = network.getVoltageLevelStream()
                .filter(vl -> vl.getTopologyKind() == TopologyKind.NODE_BREAKER)
                .count();
        long busBreakerVoltageLevelsCount = network.getVoltageLevelStream()
                .filter(vl -> vl.getTopologyKind() == TopologyKind.BUS_BREAKER)
                .count();

        if (nodeBreakerVoltageLevelsCount > 0 && busBreakerVoltageLevelsCount == 0) {
            return CgmesTopologyKind.NODE_BREAKER;
        } else if (nodeBreakerVoltageLevelsCount == 0 && busBreakerVoltageLevelsCount > 0) {
            return CgmesTopologyKind.BUS_BRANCH;
        } else {
            return CgmesTopologyKind.MIXED_TOPOLOGY;
        }
    }

    private void computeModelingAuthoritySet(ExportParameters exportParameters, ReferenceDataProvider referenceDataProvider) {
        if (exportParameters != null && exportParameters.modelingAuthoritySet() != null) {
            setModelingAuthoritySet(exportParameters.modelingAuthoritySet());
        } else if (referenceDataProvider != null) {
            PropertyBag sourcingActor = referenceDataProvider.getSourcingActor();
            if (sourcingActor.containsKey("masUri")) {
                setModelingAuthoritySet(sourcingActor.get("masUri"));
            }
        }
    }

    private void computeBoundaryIds(ExportParameters exportParameters, Network network) {
        // Boundary EQ id
        if (exportParameters != null && exportParameters.boundaryEqId() != null) {
            setBoundaryEqId(exportParameters.boundaryEqId());
        } else if (referenceDataProvider != null && referenceDataProvider.getEquipmentBoundaryId() != null) {
            setBoundaryEqId(referenceDataProvider.getEquipmentBoundaryId());
        } else if (network.hasProperty(PROPERTY_EQ_BD_ID)) {
            setBoundaryEqId(network.getProperty(PROPERTY_EQ_BD_ID));
        }

        // Boundary TP id
        if (exportParameters != null && exportParameters.boundaryTpId() != null) {
            setBoundaryTpId(exportParameters.boundaryTpId());
        } else if (referenceDataProvider != null && referenceDataProvider.getTopologyBoundaryId() != null) {
            setBoundaryTpId(referenceDataProvider.getTopologyBoundaryId());
        } else if (network.hasProperty(PROPERTY_TP_BD_ID)) {
            setBoundaryTpId(network.getProperty(PROPERTY_TP_BD_ID));
        }
    }

    public ReferenceDataProvider getReferenceDataProvider() {
        return referenceDataProvider;
    }

    private void computeSubstationMapping(Network network) {
        // A GeographicalRegion corresponding to the sourcing actor may be defined in the reference data.
        GeographicalRegionEq regionRef = null;
        if (referenceDataProvider != null && referenceDataProvider.getSourcingActorRegion() != null) {
            Pair<String, String> sourcingActorRegion = referenceDataProvider.getSourcingActorRegion();
            regionRef = new GeographicalRegionEq(sourcingActorRegion.getLeft(), sourcingActorRegion.getRight());
        }
        for (Substation substation : network.getSubstations()) {
            GeographicalRegionEq region = getOrCreateRegion(substation, regionRef);
            String subRegionId = getOrCreateSubRegion(substation, region);
            substationsSubRegion.put(substation.getId(), subRegionId);
        }
    }

    private GeographicalRegionEq getOrCreateRegion(Substation substation, GeographicalRegionEq regionRef) {
        String regionId;
        GeographicalRegionEq region;
        String defaultRegionName = substation.hasProperty(PROPERTY_REGION_NAME) ?
                substation.getProperty(PROPERTY_REGION_NAME) :
                substation.getCountry().map(Country::name).orElse(DEFAULT_REGION);

        if (substation.hasProperty(PROPERTY_REGION_ID)) {
            regionId = namingStrategy.getCgmesIdFromProperty(substation, PROPERTY_REGION_ID);
            region = new GeographicalRegionEq(regionId, defaultRegionName);
        } else if (regionRef != null) {
            regionId = regionRef.rdfId();
            region = regionRef;
        } else {
            regionId = namingStrategy.getCgmesId(ref(defaultRegionName), GEOGRAPHICAL_REGION);
            region = new GeographicalRegionEq(regionId, defaultRegionName);
        }

        // Note that if regionId matches the one from the reference data,
        // it won't be added here (it has already been added with source BOUNDARY)
        // and as a result won't be in the EQ export (as intended since it's in the EQBD).
        return regionsById.computeIfAbsent(regionId, k -> region);
    }

    private String getOrCreateSubRegion(Substation substation, GeographicalRegionEq region) {
        Set<String> geoTags = substation.getGeographicalTags();
        String subRegionName = geoTags.size() == 1 ? geoTags.iterator().next() : region.name();
        String subRegionId = substation.hasProperty(PROPERTY_SUB_REGION_ID) ?
                namingStrategy.getCgmesIdFromProperty(substation, PROPERTY_SUB_REGION_ID) :
                namingStrategy.getCgmesId(ref(subRegionName), SUB_GEOGRAPHICAL_REGION);
        subRegionsById.computeIfAbsent(subRegionId, k -> new SubGeographicalRegionEq(subRegionId, subRegionName, region.rdfId()));

        return subRegionId;
    }

    private void computeBaseVoltageMapping(Network network) {
        DecimalFormatSymbols customSymbols = new DecimalFormatSymbols();
        customSymbols.setDecimalSeparator('.');
        DecimalFormat noTrailingZerosFormat = new DecimalFormat("0.##", customSymbols);

        // Retrieve reference BaseVoltage mapping stored in the dedicated extension.
        // This may not match exactly the base voltages used in the network.
        BaseVoltageMapping bvMappingExtension = network.getExtension(BaseVoltageMapping.class);
        Map<Double, BaseVoltageMapping.BaseVoltageSource> referenceBvMapping = bvMappingExtension == null ?
            new HashMap<>() :
            bvMappingExtension.getBaseVoltages();

        // Create the mapping (nominalV/id/source) for this network's base voltages.
        network.getVoltageLevelStream()
            .map(VoltageLevel::getNominalV)
            .distinct()
            .forEach(nominalV -> createVoltageLevelMapping(referenceBvMapping, nominalV, noTrailingZerosFormat));
    }

    private void createVoltageLevelMapping(Map<Double, BaseVoltageMapping.BaseVoltageSource> referenceBvMapping, Double nominalV,
                                           DecimalFormat noTrailingZerosFormat) {
        BaseVoltageSource bvSource;
        // If it exists in the extension, keep it.
        if (referenceBvMapping.containsKey(nominalV)) {
            BaseVoltageMapping.BaseVoltageSource referenceBvSource = referenceBvMapping.get(nominalV);
            bvSource = new BaseVoltageSource(nominalV, referenceBvSource.getId(), referenceBvSource.getSource());
        } else {
            // Try to retrieve the BaseVoltage id from reference data.
            String baseVoltageId = null;
            Source source = null;
            if (referenceDataProvider != null) {
                baseVoltageId = referenceDataProvider.getBaseVoltage(nominalV);
                source = Source.BOUNDARY;
            }
            if (baseVoltageId == null) {
                // If not in the reference data, create a new unique id.
                CgmesObjectReference vref = ref(noTrailingZerosFormat.format(nominalV));
                baseVoltageId = namingStrategy.getCgmesId(vref, BASE_VOLTAGE);
                source = Source.IGM;
            }
            bvSource = new BaseVoltageSource(nominalV, baseVoltageId, source);
        }
        baseVoltageMapping.put(nominalV, bvSource);
    }

    public boolean isExportEquipment() {
        return exportEquipment;
    }

    public CgmesExportContext setExportEquipment(boolean exportEquipment) {
        this.exportEquipment = exportEquipment;
        return this;
    }

    /**
     * If true, the SSH export only writes the SSH data of the exported identifiables, or the objects of the SSH statements.
     * If false (the default), it writes the SSH data of all the network.
     * It is true when the exported identifiables or the SSH statements are set.
     */
    public boolean isPartialSshExport() {
        return sshExportedIdentifiables != null || sshStatements != null;
    }

    /**
     * The statements whose objects the partial SSH export writes, made by any tool.
     * The list is empty if they are not set.
     */
    public List<CgmesStatement> getSshStatements() {
        return hasSshStatements() ? sshStatements : List.of();
    }

    boolean hasSshStatements() {
        return sshStatements != null;
    }

    /**
     * Set the statements whose objects the SSH export writes, and make the SSH export partial.
     * The export groups them with {@link com.powsybl.cgmes.model.statement.CgmesObject#fromStatements}.
     * The context keeps a copy of the collection, in the same order.
     *
     * @throws PowsyblException if another input of the changes is set
     */
    public CgmesExportContext setSshStatements(Collection<CgmesStatement> sshStatements) {
        checkOnlyOneSshInput(sshExportedIdentifiables != null || isSshDifferenceExport());
        this.sshStatements = List.copyOf(Objects.requireNonNull(sshStatements));
        return this;
    }

    private static void checkOnlyOneSshInput(boolean otherInputIsSet) {
        if (otherInputIsSet) {
            throw new PowsyblException("The context has more than one input of the SSH changes: set only one of them");
        }
    }

    /**
     * The identifiables whose SSH data is exported in a partial SSH export.
     * The collection is empty if the export is not partial.
     */
    public Collection<Identifiable<?>> getSshExportedIdentifiables() {
        return sshExportedIdentifiables != null ? sshExportedIdentifiables : List.of();
    }

    /**
     * Set the identifiables whose SSH data is exported, and make the SSH export partial.
     * The context keeps a copy of the collection, in the same order.
     *
     * @throws PowsyblException if another input of the changes is set
     */
    public CgmesExportContext setSshExportedIdentifiables(Collection<? extends Identifiable<?>> sshExportedIdentifiables) {
        checkOnlyOneSshInput(sshStatements != null || isSshDifferenceExport());
        this.sshExportedIdentifiables = List.copyOf(Objects.requireNonNull(sshExportedIdentifiables));
        return this;
    }

    /**
     * If true, the SSH export writes a difference model: the SSH data before and after the recorded changes.
     * It is true when the events or the statements of the difference are set.
     */
    public boolean isSshDifferenceExport() {
        return sshDifferenceEvents != null || hasSshDifferenceStatements();
    }

    boolean hasSshDifferenceStatements() {
        return sshDifferenceForwardStatements != null;
    }

    /**
     * The reverse statements of an SSH difference export. The list is empty if they are not set.
     */
    public List<CgmesStatement> getSshDifferenceReverseStatements() {
        return hasSshDifferenceStatements() ? sshDifferenceReverseStatements : List.of();
    }

    /**
     * The forward statements of an SSH difference export. The list is empty if they are not set.
     */
    public List<CgmesStatement> getSshDifferenceForwardStatements() {
        return hasSshDifferenceStatements() ? sshDifferenceForwardStatements : List.of();
    }

    /**
     * Set the reverse and forward statements of an SSH difference export, made by any tool, and make the SSH export a difference model.
     * The statements need no class. The export takes the class and the other values of each object from the network:
     * the class of each subject is the class of its object in the partial SSH export of the network, with a default context.
     * The context keeps a copy of the statements, in the same order.
     *
     * @param behavior what to do with a subject that the difference cannot write
     * @throws PowsyblException if another input of the changes is set
     */
    public CgmesExportContext setSshDifferenceStatements(Collection<CgmesStatement> reverse, Collection<CgmesStatement> forward,
                                                         SshExportedIdentifiables.UnsupportedChangeBehavior behavior) {
        checkOnlyOneSshInput(sshExportedIdentifiables != null || sshStatements != null || sshDifferenceEvents != null);
        this.sshDifferenceReverseStatements = List.copyOf(Objects.requireNonNull(reverse));
        this.sshDifferenceForwardStatements = List.copyOf(Objects.requireNonNull(forward));
        this.sshDifferenceUnsupportedChangeBehavior = Objects.requireNonNull(behavior);
        return this;
    }

    /**
     * The recorded events of an SSH difference export. The list is empty if the export is not a difference.
     */
    public List<NetworkEvent> getSshDifferenceEvents() {
        return sshDifferenceEvents != null ? sshDifferenceEvents : List.of();
    }

    /**
     * What an SSH difference export does with a change that it cannot write, or null if the export is not a difference.
     */
    public SshExportedIdentifiables.UnsupportedChangeBehavior getSshDifferenceUnsupportedChangeBehavior() {
        return sshDifferenceUnsupportedChangeBehavior;
    }

    /**
     * Set the recorded events of an SSH difference export, and make the SSH export a difference model.
     * The export selects the changed identifiables with {@link SshExportedIdentifiables#fromEvents},
     * and it takes the values before the changes from the old values of the events.
     * The context keeps a copy of the events, in the same order. The SSH export ignores the changes that an EQ difference supports.
     *
     * @param events the recorded events, for example of a {@link com.powsybl.iidm.network.NetworkEventRecorder}
     * @param behavior what to do with a change that no difference can write
     * @throws PowsyblException if another input of the changes is set
     */
    public CgmesExportContext setSshDifferenceEvents(Collection<NetworkEvent> events, SshExportedIdentifiables.UnsupportedChangeBehavior behavior) {
        checkOnlyOneSshInput(sshExportedIdentifiables != null || sshStatements != null || hasSshDifferenceStatements());
        this.sshDifferenceEvents = List.copyOf(Objects.requireNonNull(events));
        this.sshDifferenceUnsupportedChangeBehavior = Objects.requireNonNull(behavior);
        return this;
    }

    /**
     * If true, the EQ export writes a difference model: the EQ data before and after the recorded changes.
     * It is true when the events of the difference are set.
     */
    public boolean isEqDifferenceExport() {
        return eqDifferenceEvents != null;
    }

    /**
     * The recorded events of an EQ difference export. The list is empty if the export is not a difference.
     */
    public List<NetworkEvent> getEqDifferenceEvents() {
        return eqDifferenceEvents != null ? eqDifferenceEvents : List.of();
    }

    /**
     * What an EQ difference export does with a change that it cannot write, or null if the export is not a difference.
     */
    public SshExportedIdentifiables.UnsupportedChangeBehavior getEqDifferenceUnsupportedChangeBehavior() {
        return eqDifferenceUnsupportedChangeBehavior;
    }

    /**
     * Set the recorded events of an EQ difference export, and make the EQ export a difference model.
     * The export selects the changed identifiables with {@link EqExportedIdentifiables#fromEvents},
     * and it takes the values before the changes from the old values of the events.
     * The context keeps a copy of the events, in the same order. The EQ export ignores the changes that an SSH difference supports.
     *
     * @param events the recorded events, for example of a {@link com.powsybl.iidm.network.NetworkEventRecorder}
     * @param behavior what to do with a change that no difference can write
     */
    public CgmesExportContext setEqDifferenceEvents(Collection<NetworkEvent> events, SshExportedIdentifiables.UnsupportedChangeBehavior behavior) {
        this.eqDifferenceEvents = List.copyOf(Objects.requireNonNull(events));
        this.eqDifferenceUnsupportedChangeBehavior = Objects.requireNonNull(behavior);
        return this;
    }

    public boolean isExportedEquipment(Identifiable<?> c) {
        boolean ignored = false;
        if (c instanceof Load load) {
            ignored = load.isFictitious()
                    || isCim16BusBranchExport() && CgmesNames.STATION_SUPPLY.equals(CgmesExportUtil.loadClassName(load));
        } else if (c instanceof Switch sw) {
            ignored = sw.isFictitious() && "true".equals(sw.getProperty(PROPERTY_IS_CREATED_FOR_DISCONNECTED_TERMINAL))
                    || isCim16BusBranchExport() && sw.getProperty(PROPERTY_CGMES_ORIGINAL_CLASS, "").equals("GroundDisconnector")
                    || isBusBranchExport() && !sw.isRetained()
                    || isBusBranchExport() && !hasDifferentTNsAtBothEnds(sw);
        }
        return !ignored;
    }

    public int getCimVersion() {
        return cim.getVersion();
    }

    public CgmesExportContext setCimVersion(int cimVersion) {
        cim = CgmesNamespace.getCim(cimVersion);
        return this;
    }

    public CgmesTopologyKind getTopologyKind() {
        return topologyKind;
    }

    public CgmesExportContext setTopologyKind(CgmesTopologyKind topologyKind) {
        this.topologyKind = Objects.requireNonNull(topologyKind);
        return this;
    }

    public ZonedDateTime getScenarioTime() {
        return scenarioTime;
    }

    public CgmesExportContext setScenarioTime(ZonedDateTime scenarioTime) {
        this.scenarioTime = Objects.requireNonNull(scenarioTime);
        return this;
    }

    /**
     * Get the creation time written in the header of the exported models.
     * If it is null, the header contains the time of the export.
     */
    public ZonedDateTime getModelCreated() {
        return modelCreated;
    }

    /**
     * Set the creation time written in the header of the exported models.
     * If it is null, the header contains the time of the export.
     */
    public CgmesExportContext setModelCreated(ZonedDateTime modelCreated) {
        this.modelCreated = modelCreated;
        return this;
    }

    public boolean exportBoundaryPowerFlows() {
        return exportBoundaryPowerFlows;
    }

    public CgmesExportContext setExportBoundaryPowerFlows(boolean exportBoundaryPowerFlows) {
        this.exportBoundaryPowerFlows = exportBoundaryPowerFlows;
        return this;
    }

    public boolean exportFlowsForSwitches() {
        return exportFlowsForSwitches;
    }

    public CgmesExportContext setExportFlowsForSwitches(boolean exportFlowsForSwitches) {
        this.exportFlowsForSwitches = exportFlowsForSwitches;
        return this;
    }

    public boolean exportTransformersWithHighestVoltageAtEnd1() {
        return exportTransformersWithHighestVoltageAtEnd1;
    }

    public CgmesExportContext setExportTransformersWithHighestVoltageAtEnd1(boolean exportTransformersWithHighestVoltageAtEnd1) {
        this.exportTransformersWithHighestVoltageAtEnd1 = exportTransformersWithHighestVoltageAtEnd1;
        return this;
    }

    public boolean isExportLoadFlowStatus() {
        return exportLoadFlowStatus;
    }

    public CgmesExportContext setExportLoadFlowStatus(boolean exportLoadFlowStatus) {
        this.exportLoadFlowStatus = exportLoadFlowStatus;
        return this;
    }

    public boolean isExportAllLimitsGroup() {
        return exportAllLimitsGroup;
    }

    public CgmesExportContext setExportAllLimitsGroup(boolean exportAllLimitsGroup) {
        this.exportAllLimitsGroup = exportAllLimitsGroup;
        return this;
    }

    public boolean isExportGeneratorsInLocalRegulationMode() {
        return exportGeneratorsInLocalRegulationMode;
    }

    public CgmesExportContext setExportGeneratorsInLocalRegulationMode(boolean exportGeneratorsInLocalRegulationMode) {
        this.exportGeneratorsInLocalRegulationMode = exportGeneratorsInLocalRegulationMode;
        return this;
    }

    public double getMaxPMismatchConverged() {
        return maxPMismatchConverged;
    }

    public CgmesExportContext setMaxPMismatchConverged(double maxPMismatchConverged) {
        this.maxPMismatchConverged = maxPMismatchConverged;
        return this;
    }

    public double getMaxQMismatchConverged() {
        return maxQMismatchConverged;
    }

    public CgmesExportContext setMaxQMismatchConverged(double maxQMismatchConverged) {
        this.maxQMismatchConverged = maxQMismatchConverged;
        return this;
    }

    public boolean isExportSvInjectionsForSlacks() {
        return isExportSvInjectionsForSlacks;
    }

    public CgmesExportContext setExportSvInjectionsForSlacks(boolean exportSvInjectionsForSlacks) {
        this.isExportSvInjectionsForSlacks = exportSvInjectionsForSlacks;
        return this;
    }

    public String encode(String id) {
        if (encodeIds) {
            return URLEncoder.encode(id, StandardCharsets.UTF_8);
        }
        return id;
    }

    public CgmesExportContext setEncodeIds(boolean encodeIds) {
        this.encodeIds = encodeIds;
        return this;
    }

    public CgmesNamespace.Cim getCim() {
        return cim;
    }

    public NamingStrategy getNamingStrategy() {
        return namingStrategy;
    }

    public CgmesExportContext setNamingStrategy(NamingStrategy namingStrategy) {
        this.namingStrategy = Objects.requireNonNull(namingStrategy);
        return this;
    }

    public Set<BaseVoltageSource> getBaseVoltageSources() {
        return new HashSet<>(baseVoltageMapping.values());
    }

    public String getBaseVoltageIdFromNominalV(double nominalV) {
        return baseVoltageMapping.get(nominalV).id();
    }

    protected Set<GeographicalRegionEq> getRegions() {
        return new HashSet<>(regionsById.values());
    }

    protected Set<SubGeographicalRegionEq> getSubRegions() {
        return new HashSet<>(subRegionsById.values());
    }

    protected String getSubstationSubRegion(String substationId) {
        return substationsSubRegion.get(substationId);
    }

    public CgmesExportContext setReportNode(ReportNode reportNode) {
        this.reportNode = reportNode;
        return this;
    }

    public ReportNode getReportNode() {
        return this.reportNode;
    }

    public void putTopologicalNode(String tn, Bus bus) {
        topologicalNodes.put(tn, bus);
    }

    public boolean containsTopologicalNode(String tn) {
        return topologicalNodes.containsKey(tn);
    }

    public Map<String, Bus> getTopologicalNodes(Network network) {
        if (topologicalNodes.isEmpty()) {
            return network.getBusBreakerView().getBusStream().collect(Collectors.toMap(b -> namingStrategy.getCgmesId(b), b -> b));
        }
        return Collections.unmodifiableMap(topologicalNodes);
    }

    /**
     * The business process related to the export, used to get a unique ID for EQ, TP, SSH and SV FullModel.
     */
    public String getBusinessProcess() {
        return businessProcess;
    }

    public CgmesExportContext setBusinessProcess(String businessProcess) {
        this.businessProcess = businessProcess;
        return this;
    }

    public String getModelingAuthoritySet() {
        return modelingAuthoritySet;
    }

    public CgmesExportContext setModelingAuthoritySet(String modelingAuthoritySet) {
        this.modelingAuthoritySet = modelingAuthoritySet;
        return this;
    }

    public String getModelDescription() {
        return modelDescription;
    }

    public CgmesExportContext setModelDescription(String modelDescription) {
        this.modelDescription = modelDescription;
        return this;
    }

    public String getModelVersion() {
        return modelVersion;
    }

    public CgmesExportContext setModelVersion(String modelVersion) {
        this.modelVersion = modelVersion;
        return this;
    }

    public String getBoundaryEqId() {
        return boundaryEqId;
    }

    public CgmesExportContext setBoundaryEqId(String boundaryEqId) {
        this.boundaryEqId = boundaryEqId;
        return this;
    }

    public String getBoundaryTpId() {
        return boundaryTpId;
    }

    public CgmesExportContext setBoundaryTpId(String boundaryTpId) {
        this.boundaryTpId = boundaryTpId;
        return this;
    }

    public List<String> getProfiles() {
        return profiles;
    }

    public CgmesExportContext setProfiles(List<String> profiles) {
        this.profiles = profiles;
        return this;
    }

    public boolean isCim16BusBranchExport() {
        return getCimVersion() == 16 && isBusBranchExport();
    }

    public boolean isBusBranchExport() {
        return getTopologyKind() == CgmesTopologyKind.BUS_BRANCH;
    }

    public String getBaseName() {
        return baseName;
    }

    public CgmesExportContext setBaseName(String baseName) {
        this.baseName = baseName;
        return this;
    }

    public CgmesExportContext setUpdateDependencies(boolean updateDependencies) {
        this.updateDependencies = updateDependencies;
        return this;
    }

    public boolean updateDependencies() {
        return updateDependencies;
    }

    /**
     * Sets the CGM quick export parameter allowing to export the TP profile, either for all IGMs or for the CGM.
     *
     * @param cgmExportWithTp "IGM" or "CGM" to export the TP profile, empty otherwise
     */
    public CgmesExportContext setCgmExportWithTp(String cgmExportWithTp) {
        this.cgmExportWithTp = cgmExportWithTp;
        return this;
    }

    /**
     * Indicates whether the CGM quick export should export the TP profile, either for all IGMs or for the CGM.
     */
    public String getCgmExportWithTp() {
        return cgmExportWithTp;
    }

    record BaseVoltageSource(Double nominalV, String id, Source source) { }
}

