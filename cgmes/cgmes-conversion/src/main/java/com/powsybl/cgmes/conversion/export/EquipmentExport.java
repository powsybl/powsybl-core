/**
 * Copyright (c) 2021, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.conversion.export;

import com.powsybl.cgmes.conversion.CgmesExport;
import com.powsybl.cgmes.conversion.CgmesReports;
import com.powsybl.cgmes.conversion.elements.dc.DCEquipment;
import com.powsybl.cgmes.conversion.naming.NamingStrategy;
import com.powsybl.cgmes.extensions.Source;
import com.powsybl.cgmes.model.CgmesMetadataModel;
import com.powsybl.cgmes.model.CgmesNames;
import com.powsybl.cgmes.model.CgmesSubset;
import com.powsybl.cgmes.model.statement.CgmesDifference;
import com.powsybl.cgmes.model.statement.CgmesObject;
import com.powsybl.cgmes.model.statement.CgmesObjectChange;
import com.powsybl.cgmes.model.statement.CgmesObjectSink;
import com.powsybl.cgmes.model.statement.CgmesProperty;
import com.powsybl.cgmes.model.statement.DeferredCgmesObjectSink;
import com.powsybl.commons.PowsyblException;
import com.powsybl.commons.exceptions.UncheckedXmlStreamException;
import com.powsybl.iidm.network.*;
import com.powsybl.iidm.network.Identifiable;
import com.powsybl.iidm.network.events.NetworkEvent;
import com.powsybl.iidm.network.regulation.RegulationMode;
import com.powsybl.iidm.network.regulation.VoltageRegulationHolder;
import com.powsybl.math.graph.TraverseResult;
import com.powsybl.triplestore.api.PropertyBags;
import org.apache.commons.lang3.tuple.Pair;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;
import java.util.*;
import java.util.function.ToDoubleFunction;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.powsybl.cgmes.conversion.Conversion.*;
import static com.powsybl.cgmes.conversion.elements.transformers.AbstractTransformerConversion.getClosestNeutralStep;
import static com.powsybl.cgmes.conversion.elements.transformers.AbstractTransformerConversion.getNormalStep;
import static com.powsybl.cgmes.conversion.export.CgmesExportUtil.*;
import static com.powsybl.cgmes.conversion.naming.CgmesObjectReference.Part.*;
import static com.powsybl.cgmes.conversion.naming.CgmesObjectReference.ref;
import static com.powsybl.cgmes.conversion.naming.CgmesObjectReference.refTyped;

/**
 * Export an IIDM network to CGMES Equipment profile.
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 * @author Luma Zamarreño {@literal <zamarrenolm at aia.es>}
 */
public final class EquipmentExport {

    private static final Logger LOG = LoggerFactory.getLogger(EquipmentExport.class);
    /**
     * The pointer to the documentation of the content of an EQ difference.
     */
    public static final String EQ_DIFFERENCE_DOC = "See the section \"EQ difference export\" "
        + "of the CGMES export documentation (docs/grid_exchange_formats/cgmes/export.md).";
    private static final Set<String> LIMIT_VALUE_CLASSES = Set.of(CgmesNames.CURRENT_LIMIT, CgmesNames.ACTIVE_POWER_LIMIT, CgmesNames.APPARENT_POWER_LIMIT);

    private final Network network;
    private final EquipmentWriter writer;
    private final CgmesExportContext context;
    private final Map<String, String> mapNodeKey2NodeId;
    private final Set<String> regulatingControlsWritten;
    private final Set<String> generatingUnitsWritten;
    private final Set<String> exportedLimitTypes;
    private final Map<String, String> loadGroupsByLoadClass;
    private final Map<AcDcConverter<?>, DCConverterUnit> dcConvertersToUnit;

    /**
     * Create an EquipmentExport instance for writing the CGMES Equipment profile.
     *
     * @param network The IIDM {@link Network} to export.
     * @param writer The {@link XMLStreamWriter} to serialize the CGMES Equipment profile.
     * @param context The {@link CgmesExportContext} containing the export context.
     */
    public EquipmentExport(Network network, EquipmentWriter writer, CgmesExportContext context) {
        this.network = network;
        this.writer = writer;
        this.context = context;
        mapNodeKey2NodeId = new HashMap<>();
        regulatingControlsWritten = new HashSet<>();
        generatingUnitsWritten = new HashSet<>();
        exportedLimitTypes = new HashSet<>();
        loadGroupsByLoadClass = new HashMap<>();
        dcConvertersToUnit = new HashMap<>();
    }

    /**
     * Write the CGMES Equipment profile. Default metadata are used.
     */
    public void write() {
        CgmesMetadataModel model = CgmesExport.initializeModelForExport(
                network, CgmesSubset.EQUIPMENT, context, true, false);
        write(model);
    }

    /**
     * Write the CGMES Equipment profile for the given model.
     *
     * @param model The {@link CgmesMetadataModel} containing the metadata.
     */
    public void write(CgmesMetadataModel model) {
        try {
            writer.writeRdfRoot();
            writer.writeModelDescription(network, model);

            // Write connectivity
            writeConnectivityNodes();
            writeTerminals();
            writeSwitches();

            // Write containers
            writeGeographicalRegions();
            writeSubGeographicalRegions();
            writeSubstations();
            writeBaseVoltages();
            writeVoltageLevels();
            writeLoadAreas();
            writeControlAreas();

            // Write equipments
            writeBusbarSections();
            writeLoads();
            writeFictitiousInjections();
            writeGenerators();
            writeBatteries();
            writeShuntCompensators();
            writeStaticVarCompensators();
            writeLines();
            writeTwoWindingsTransformers();
            writeThreeWindingsTransformers();
            writeBoundaryLines();

            // Write HVDC
            writeHvdcLines();
            writeDcConverterUnits();
            writeDcNodes();
            writeDcSwitches();
            writeDcGrounds();
            writeDcLineSegments();
            writeAcDcConverters();

            writer.writeEndDocument();

            clear();
        } catch (XMLStreamException e) {
            throw new UncheckedXmlStreamException(e);
        }
    }

    /**
     * Write the EQ file of the network. The header contains the metadata of the given model.
     * If the context has the events of an EQ difference, the file is a difference model of the recorded changes,
     * and the given model is its header: set its id, its superseded model and its dependencies before the call.
     * Else the file is a full model.
     */
    public static void write(Network network, XMLStreamWriter writer, CgmesExportContext context, CgmesMetadataModel model) {
        EquipmentWriter eqWriter = new EquipmentWriter(writer, context);
        if (context.isEqDifferenceExport()) {
            // The difference is calculated before the header is written, so a failure writes nothing
            CgmesDifference difference = exportDifference(network, context);
            try {
                eqWriter.writeDifference(network, model, difference);
            } catch (XMLStreamException e) {
                throw new UncheckedXmlStreamException(e);
            }
        } else {
            new EquipmentExport(network, eqWriter, context).write(model);
        }
    }

    /**
     * Get the difference of the EQ data of the recorded changes of the context, without the XML of the file.
     * {@link #write(Network, XMLStreamWriter, CgmesExportContext, CgmesMetadataModel)} writes this difference.
     * <ul>
     *     <li>The changed identifiables are the ones of {@link EqExportedIdentifiables#fromEvents}.</li>
     *     <li>For each EQ object of these identifiables, the reverse is the object before the changes,
     *     calculated from the old values of the events, and the forward is the object of the network now.</li>
     *     <li>An object that is the same before and after the changes ({@link CgmesObject#sameAs}) is not in the difference.</li>
     *     <li>A new duration of a temporary limit removes the limit value of the old duration and adds the limit value of the new duration.
     *     It adds the limit type of the new duration if no other limit value has it,
     *     and removes the limit type of the old duration if no other limit value has it.</li>
     *     <li>An identifiable is not supported if an old value that it needs is unknown,
     *     if a limit value changes its name, or if the changes add or remove another object. The behavior of the context
     *     tells what to do with it: fail, or leave it out of the difference.</li>
     * </ul>
     *
     * @throws PowsyblException if the context has no events of an EQ difference, or with
     * {@link SshExportedIdentifiables.UnsupportedChangeBehavior#FAIL}, at the first unsupported change
     */
    public static CgmesDifference exportDifference(Network network, CgmesExportContext context) {
        if (!context.isEqDifferenceExport()) {
            throw new PowsyblException("The context has no events of an EQ difference");
        }
        List<NetworkEvent> events = context.getEqDifferenceEvents();
        SshExportedIdentifiables.UnsupportedChangeBehavior behavior = context.getEqDifferenceUnsupportedChangeBehavior();
        Set<Identifiable<?>> identifiables = EqExportedIdentifiables.fromEvents(network, events, behavior, context);
        EqOldValues oldValues = EqOldValues.of(network, events);
        DifferenceObjects objects = differenceObjects(network, identifiables, context, oldValues);
        if (objects == null) {
            // Check each identifiable alone to find the unsupported ones
            List<Identifiable<?>> supported = identifiables.stream()
                .filter(identifiable -> isSupportedInDifference(network, identifiable, context, oldValues, behavior))
                .toList();
            objects = differenceObjects(network, supported, context, oldValues);
            if (objects == null) {
                throw new PowsyblException("The objects of the EQ difference before and after the changes are not a supported change");
            }
        }
        return new CgmesDifference(changes(network, objects, context));
    }

    /**
     * The EQ objects of a set of identifiables before and after the changes, by subject.
     */
    private record DifferenceObjects(Map<String, CgmesObject> reverse, Map<String, CgmesObject> forward) {
    }

    // The EQ objects before and after the changes, or null if they are not a supported change
    private static DifferenceObjects differenceObjects(Network network, Collection<? extends Identifiable<?>> identifiables,
                                                       CgmesExportContext context, EqOldValues oldValues) {
        DifferenceObjects objects = null;
        try {
            Map<String, CgmesObject> reverse = objectsBySubject(network, identifiables, context, oldValues);
            Map<String, CgmesObject> forward = objectsBySubject(network, identifiables, context, EqOldValues.NONE);
            objects = objectsDifferReason(reverse, forward) == null ? new DifferenceObjects(reverse, forward) : null;
        } catch (SshOldValues.UnknownOldValueException e) {
            // The identifiables are checked one by one
        }
        return objects;
    }

    // Why the objects before and after the changes are not a supported change, or null if they are
    private static String objectsDifferReason(Map<String, CgmesObject> reverse, Map<String, CgmesObject> forward) {
        String reason = null;
        Set<String> subjects = new LinkedHashSet<>(reverse.keySet());
        subjects.addAll(forward.keySet());
        for (String subject : subjects) {
            CgmesObject before = reverse.get(subject);
            CgmesObject after = forward.get(subject);
            CgmesObject cgmesObject = before != null ? before : after;
            if (reason == null && before != null && after != null && !Objects.equals(name(before), name(after))) {
                reason = "the changes change the name of the " + cgmesObject.type() + " " + subject;
            } else if (reason == null && (before == null || after == null)
                && !LIMIT_VALUE_CLASSES.contains(cgmesObject.type()) && !CgmesNames.OPERATIONAL_LIMIT_TYPE.equals(cgmesObject.type())) {
                reason = "the changes add or remove the " + cgmesObject.type() + " " + subject;
            }
        }
        Map<String, Long> limitValuesBefore = limitValuesBySet(reverse);
        Map<String, Long> limitValuesAfter = limitValuesBySet(forward);
        if (reason == null && !limitValuesBefore.equals(limitValuesAfter)) {
            reason = "the changes add or remove a limit value: before the changes " + limitValuesBefore + ", after the changes " + limitValuesAfter;
        }
        return reason;
    }

    private static String name(CgmesObject cgmesObject) {
        return propertyObject(cgmesObject, CgmesNames.IDENTIFIED_OBJECT_NAME);
    }

    private static String propertyObject(CgmesObject cgmesObject, String predicate) {
        return cgmesObject.properties().stream()
            .filter(property -> property.predicate().equals(predicate))
            .map(CgmesProperty::object)
            .findFirst()
            .orElse(null);
    }

    /**
     * The number of limit values of each limit set and class.
     */
    private static Map<String, Long> limitValuesBySet(Map<String, CgmesObject> objects) {
        return objects.values().stream()
            .filter(cgmesObject -> LIMIT_VALUE_CLASSES.contains(cgmesObject.type()))
            .collect(Collectors.groupingBy(cgmesObject -> cgmesObject.type() + " of " + propertyObject(cgmesObject, CgmesNames.OPERATIONAL_LIMIT_OPERATIONAL_LIMIT_SET),
                TreeMap::new, Collectors.counting()));
    }

    /**
     * True if the difference can contain the given identifiable. Else, fail or log a warning, as the given behavior tells.
     */
    private static boolean isSupportedInDifference(Network network, Identifiable<?> identifiable, CgmesExportContext context, EqOldValues oldValues,
                                                   SshExportedIdentifiables.UnsupportedChangeBehavior behavior) {
        List<Identifiable<?>> identifiables = List.of(identifiable);
        String reason;
        try {
            reason = objectsDifferReason(objectsBySubject(network, identifiables, context, oldValues),
                objectsBySubject(network, identifiables, context, EqOldValues.NONE));
        } catch (SshOldValues.UnknownOldValueException e) {
            reason = e.getMessage();
        }
        if (reason != null) {
            String message = "Change can not be exported to an EQ difference: " + reason + ". Identifiable: " + identifiable.getId() + ". " + EQ_DIFFERENCE_DOC;
            if (behavior == SshExportedIdentifiables.UnsupportedChangeBehavior.FAIL) {
                throw new PowsyblException(message);
            }
            LOG.warn("{}", message);
        }
        return reason == null;
    }

    /**
     * The EQ objects that an EQ difference can change, of the given identifiables, by subject, in the order of the export.
     */
    private static Map<String, CgmesObject> objectsBySubject(Network network, Collection<? extends Identifiable<?>> identifiables,
                                                             CgmesExportContext context, EqOldValues oldValues) {
        DeferredCgmesObjectSink sink = new DeferredCgmesObjectSink();
        try {
            exportObjects(network, identifiables, sink, context, oldValues);
        } catch (XMLStreamException e) {
            throw new UncheckedXmlStreamException(e);
        }
        Map<String, CgmesObject> objects = new LinkedHashMap<>();
        sink.getObjects().forEach(cgmesObject -> objects.put(cgmesObject.subject(), cgmesObject));
        return objects;
    }

    // The changed and added objects in the order of the export, then the removed objects
    private static List<CgmesObjectChange> changes(Network network, DifferenceObjects objects, CgmesExportContext context) {
        List<CgmesObject> added = objects.forward().values().stream().filter(o -> !objects.reverse().containsKey(o.subject())).toList();
        List<CgmesObject> removed = objects.reverse().values().stream().filter(o -> !objects.forward().containsKey(o.subject())).toList();
        Set<String> otherLimitTypes = Set.of();
        if (Stream.concat(added.stream(), removed.stream()).anyMatch(o -> CgmesNames.OPERATIONAL_LIMIT_TYPE.equals(o.type()))) {
            Set<String> changedSubjects = new HashSet<>(objects.reverse().keySet());
            changedSubjects.addAll(objects.forward().keySet());
            otherLimitTypes = limitTypesOfOtherLimitValues(network, changedSubjects, context);
        }
        List<CgmesObjectChange> changes = new ArrayList<>();
        for (CgmesObject forward : objects.forward().values()) {
            CgmesObject reverse = objects.reverse().get(forward.subject());
            if (reverse != null && !reverse.sameAs(forward)) {
                changes.add(new CgmesObjectChange(reverse, forward));
            } else if (reverse == null && !otherLimitTypes.contains(toRdfAbout(forward.subject(), context))) {
                changes.add(CgmesObjectChange.addition(withMasterResourceId(forward, context)));
            }
        }
        for (CgmesObject reverse : removed) {
            if (!otherLimitTypes.contains(toRdfAbout(reverse.subject(), context))) {
                changes.add(CgmesObjectChange.removal(withMasterResourceId(reverse, context)));
            }
        }
        return changes;
    }

    /**
     * The references to the limit types of the limit values of the network that are not in the given subjects.
     */
    private static Set<String> limitTypesOfOtherLimitValues(Network network, Set<String> subjects, CgmesExportContext context) {
        List<Identifiable<?>> holders = new ArrayList<>();
        network.getLines().forEach(holders::add);
        network.getBoundaryLines(BoundaryLineFilter.ALL).forEach(holders::add);
        network.getTwoWindingsTransformers().forEach(holders::add);
        network.getThreeWindingsTransformers().forEach(holders::add);
        Map<String, CgmesObject> objects = objectsBySubject(network, holders, context, EqOldValues.NONE);
        return objects.values().stream()
            .filter(cgmesObject -> LIMIT_VALUE_CLASSES.contains(cgmesObject.type()) && !subjects.contains(cgmesObject.subject()))
            .map(cgmesObject -> propertyObject(cgmesObject, CgmesNames.OPERATIONAL_LIMIT_OPERATIONAL_LIMIT_TYPE))
            .collect(Collectors.toSet());
    }

    /**
     * The given object with its mRID in CGMES 3, as the EQ export writes an object that it creates.
     * The EQ difference adds and removes an object in this form.
     */
    public static CgmesObject withMasterResourceId(CgmesObject cgmesObject, CgmesExportContext context) {
        CgmesObject withMasterResourceId = cgmesObject;
        if (context.getCim().getVersion() >= 100) {
            List<CgmesProperty> properties = new ArrayList<>();
            properties.add(new CgmesProperty(CgmesNames.MRID, toMasterResourceId(cgmesObject.subject(), context), false));
            properties.addAll(cgmesObject.properties());
            withMasterResourceId = new CgmesObject(cgmesObject.subject(), cgmesObject.type(), properties);
        }
        return withMasterResourceId;
    }

    private void writeConnectivityNodes() throws XMLStreamException {
        // ConnectivityNodes are:
        // - always exported, preferably from nodes if present or buses otherwise in case of a node-breaker export
        // - exported from buses in case of a CIM 100 bus-branch export
        // - never exported in case of a CIM 16 bus-branch export
        if (!context.isCim16BusBranchExport()) {
            for (VoltageLevel vl : network.getVoltageLevels()) {
                String cgmesVlId = context.getNamingStrategy().getCgmesId(vl);
                if (vl.getTopologyKind() == TopologyKind.NODE_BREAKER && !context.isBusBranchExport()) {
                    writeConnectivityNodesFromNodes(vl, cgmesVlId);
                } else {
                    writeConnectivityNodesFromBuses(vl, cgmesVlId);
                }
            }
        }
    }

    private String buildNodeKey(VoltageLevel vl, int node) {
        return vl.getId() + "_" + node;
    }

    private String buildNodeKey(Bus bus) {
        return bus.getId();
    }

    private void writeConnectivityNodesFromNodes(VoltageLevel vl, String cgmesVlId) throws XMLStreamException {
        // Write IIDM node to CGMES ConnectivityNode.
        // Note that multiple adjacent IIDM nodes are exported to the same CGMES ConnectivityNode.
        for (List<Integer> nodes : getVoltageLevelAdjacencies(vl.getNodeBreakerView())) {
            String nodeId = context.getNamingStrategy().getCgmesId(refTyped(vl), ref(nodes.getFirst()), CONNECTIVITY_NODE);
            String nodeName = String.valueOf(nodes.getFirst());
            CgmesRecords.ConnectivityNodeEq node = new CgmesRecords.ConnectivityNodeEq(nodeId, nodeName, cgmesVlId);
            writer.writeConnectivityNode(node);
            for (Integer nodeNumber : nodes) {
                mapNodeKey2NodeId.put(buildNodeKey(vl, nodeNumber), nodeId);
            }
        }
    }

    private void writeConnectivityNodesFromBuses(VoltageLevel vl, String cgmesVlId) throws XMLStreamException {
        // Write IIDM bus to CGMES ConnectivityNode.
        for (Bus bus : vl.getBusBreakerView().getBuses()) {
            String nodeId = context.getNamingStrategy().getCgmesId(refTyped(bus), Part.CONNECTIVITY_NODE);
            String nodeName = bus.getNameOrId();
            CgmesRecords.ConnectivityNodeEq node = new CgmesRecords.ConnectivityNodeEq(nodeId, nodeName, cgmesVlId);
            writer.writeConnectivityNode(node);
            mapNodeKey2NodeId.put(buildNodeKey(bus), nodeId);
        }
    }

    private void writeSwitches() throws XMLStreamException {
        // Write IIDM Switch to CGMES Switch or to the original CGMES branch
        // in case the switch comes from a zero impedance branch.
        for (Switch sw : network.getSwitches()) {
            if (context.isExportedEquipment(sw)) {
                VoltageLevel vl = sw.getVoltageLevel();
                String switchType = sw.getProperty(PROPERTY_CGMES_ORIGINAL_CLASS); // may be null
                // To ensure we do not violate rule SwitchTN1 of ENTSO-E QoCDC,
                // we only export as retained a switch if it will be exported with different TNs at both ends
                String rdfId = context.getNamingStrategy().getCgmesId(sw);
                String name = sw.getNameOrId();
                switch (switchType) {
                    case "ACLineSegment" -> {
                        String baseVoltageId = context.getBaseVoltageIdFromNominalV(vl.getNominalV());
                        CgmesRecords.ACLineSegmentEq line = new CgmesRecords.ACLineSegmentEq(
                            rdfId,
                            name,
                            0.0,
                            0.0,
                            0.0,
                            0.0,
                            baseVoltageId
                        );
                        writer.writeACLineSegment(line);
                    }
                    case "EquivalentBranch" -> {
                        String baseVoltageId = context.getBaseVoltageIdFromNominalV(vl.getNominalV());
                        CgmesRecords.EquivalentBranchEq branch = new CgmesRecords.EquivalentBranchEq(
                            rdfId,
                            name,
                            0.0,
                            0.0,
                            baseVoltageId
                        );
                        writer.writeEquivalentBranch(branch);
                    }
                    case "SeriesCompensator" -> {
                        String baseVoltageId = context.getBaseVoltageIdFromNominalV(vl.getNominalV());
                        CgmesRecords.SeriesCompensatorEq sc = new CgmesRecords.SeriesCompensatorEq(
                            rdfId,
                            name,
                            0.0,
                            0.0,
                            false,
                            0.0,
                            0.0,
                            baseVoltageId
                        );
                        writer.writeSeriesCompensator(sc);
                    }
                    case null, default -> {
                        String className = switchType != null ? switchType : CgmesExportUtil.switchClassname(sw.getKind());
                        boolean exportAsRetained = sw.isRetained() && hasDifferentTNsAtBothEnds(sw);
                        String cgmesVlId = context.getNamingStrategy().getCgmesId(vl);
                        CgmesRecords.SwitchEq switchEq = new CgmesRecords.SwitchEq(
                            className,
                            rdfId,
                            name,
                            sw.isOpen(),
                            exportAsRetained,
                            cgmesVlId
                        );
                        writer.writeSwitch(switchEq);
                    }
                }
            }
        }
    }

    private void writeGeographicalRegions() throws XMLStreamException {
        List<CgmesRecords.GeographicalRegionEq> regions = context.getRegions().stream()
            .sorted(Comparator.comparing(CgmesRecords.GeographicalRegionEq::rdfId))
            .toList();
        for (CgmesRecords.GeographicalRegionEq region : regions) {
            writer.writeGeographicalRegion(region);
        }
    }

    private void writeSubGeographicalRegions() throws XMLStreamException {
        for (CgmesRecords.SubGeographicalRegionEq subRegion : context.getSubRegions()) {
            writer.writeSubGeographicalRegion(subRegion);
        }
    }

    private void writeSubstations() throws XMLStreamException {
        for (Substation substation : network.getSubstations()) {
            CgmesRecords.SubstationEq substationEq = new CgmesRecords.SubstationEq(
                context.getNamingStrategy().getCgmesId(substation),
                substation.getNameOrId(),
                context.getSubstationSubRegion(substation.getId())
            );
            writer.writeSubstation(substationEq);
        }
    }

    private void writeBaseVoltages() throws XMLStreamException {
        List<CgmesExportContext.BaseVoltageSource> igmBaseVoltageSources = context.getBaseVoltageSources().stream()
            .filter(bvs -> bvs.source() == Source.IGM)
            .sorted(Comparator.comparing(CgmesExportContext.BaseVoltageSource::id))
            .toList();
        for (CgmesExportContext.BaseVoltageSource bv : igmBaseVoltageSources) {
            CgmesRecords.BaseVoltageEq baseVoltage = new CgmesRecords.BaseVoltageEq(bv.id(), bv.nominalV());
            writer.writeBaseVoltage(baseVoltage);
        }
    }

    private void writeVoltageLevels() throws XMLStreamException {
        String fictSubstationId = null;
        for (VoltageLevel voltageLevel : network.getVoltageLevels()) {
            double nominalV = voltageLevel.getNominalV();
            String baseVoltageId = context.getBaseVoltageIdFromNominalV(nominalV);
            Optional<String> substationId = voltageLevel.getSubstation().map(s -> context.getNamingStrategy().getCgmesId(s));
            if (substationId.isEmpty() && fictSubstationId == null) {
                // create a new fictitious substation inside this network
                fictSubstationId = writeFictitiousSubstationFor(network);
            }
            writer.writeVoltageLevel(voltageLevel(voltageLevel, substationId.orElse(fictSubstationId), baseVoltageId, context));
        }
    }

    private static CgmesRecords.VoltageLevelEq voltageLevel(VoltageLevel voltageLevel, String substationId, String baseVoltageId, CgmesExportContext context) {
        return voltageLevel(voltageLevel, substationId, baseVoltageId, context, EqOldValues.NONE);
    }

    private static CgmesRecords.VoltageLevelEq voltageLevel(VoltageLevel voltageLevel, String substationId, String baseVoltageId, CgmesExportContext context,
                                                            EqOldValues oldValues) {
        return new CgmesRecords.VoltageLevelEq(
            context.getNamingStrategy().getCgmesId(voltageLevel),
            voltageLevel.getNameOrId(),
            oldValues.getDouble(voltageLevel, "lowVoltageLimit", voltageLevel.getLowVoltageLimit()),
            oldValues.getDouble(voltageLevel, "highVoltageLimit", voltageLevel.getHighVoltageLimit()),
            substationId,
            baseVoltageId
        );
    }

    private void writeBusbarSections() throws XMLStreamException {
        for (BusbarSection bbs : network.getBusbarSections()) {
            CgmesRecords.BusbarSectionEq busbarSection = new CgmesRecords.BusbarSectionEq(
                context.getNamingStrategy().getCgmesId(bbs),
                bbs.getNameOrId(),
                context.getNamingStrategy().getCgmesId(bbs.getTerminal().getVoltageLevel()),
                context.getBaseVoltageIdFromNominalV(bbs.getTerminal().getVoltageLevel().getNominalV())
            );
            writer.writeBusbarSection(busbarSection);
        }
    }

    private void writeLoadAreas() throws XMLStreamException {
        // Write one load area and one sub load area for the whole network
        String loadAreaId = context.getNamingStrategy().getCgmesId(refTyped(network), LOAD_AREA);
        String subLoadAreaId = context.getNamingStrategy().getCgmesId(refTyped(network), SUB_LOAD_AREA);
        if (!context.isCim16BusBranchExport()) {
            String baseName = network.getNameOrId();
            CgmesRecords.LoadAreaEq loadArea = new CgmesRecords.LoadAreaEq(loadAreaId, baseName);
            writer.writeLoadArea(loadArea);

            CgmesRecords.SubLoadAreaEq subLoadArea = new CgmesRecords.SubLoadAreaEq(subLoadAreaId, baseName, loadAreaId);
            writer.writeSubLoadArea(subLoadArea);
        }
    }

    private void writeFictitiousInjections() throws XMLStreamException {
        for (VoltageLevel vl : network.getVoltageLevels()) {
            if (vl.getTopologyKind() == TopologyKind.NODE_BREAKER && !context.isBusBranchExport()) {
                writeNodeBreakerFictitiousInjections(vl);
            } else {
                writeBusBranchFictitiousInjections(vl);
            }
        }
    }

    private void writeNodeBreakerFictitiousInjections(VoltageLevel vl) throws XMLStreamException {
        VoltageLevel.NodeBreakerView nb = vl.getNodeBreakerView();
        for (int node : nb.getNodes()) {
            double p = nb.getFictitiousP0(node);
            double q = nb.getFictitiousQ0(node);
            if (p != 0.0 || q != 0.0) {
                String loadId = context.getNamingStrategy().getCgmesId(refTyped(vl), FICTITIOUS, ref("NCL"), ref(node));
                String loadName = vl.getNameOrId() + "_FICT_NCL_" + node;
                String terminalId = context.getNamingStrategy().getCgmesId(refTyped(vl), FICTITIOUS, TERMINAL, ref(node));
                String cnId = mapNodeKey2NodeId.get(buildNodeKey(vl, node));

                writeFictitiousInjection(p, loadId, loadName, terminalId, cnId, vl);
            }
        }
    }

    private void writeBusBranchFictitiousInjections(VoltageLevel vl) throws XMLStreamException {
        for (Bus b : vl.getBusBreakerView().getBuses()) {
            double p = b.getFictitiousP0();
            double q = b.getFictitiousQ0();
            if (p != 0.0 || q != 0.0) {
                String loadId = context.getNamingStrategy().getCgmesId(refTyped(b), FICTITIOUS, ref("NCL"));
                String loadName = b.getNameOrId() + "_FICT_NCL";
                String terminalId = context.getNamingStrategy().getCgmesId(refTyped(b), FICTITIOUS, TERMINAL);
                String cnId = mapNodeKey2NodeId.get(buildNodeKey(b));

                writeFictitiousInjection(p, loadId, loadName, terminalId, cnId, vl);
            }
        }
    }

    private void writeFictitiousInjection(double p, String loadId, String loadName, String terminalId, String cnId, VoltageLevel vl) throws XMLStreamException {
        String equipmentContainerId = context.getNamingStrategy().getCgmesId(vl);
        if (p <= 0) {
            CgmesRecords.EnergySourceEq energySource = new CgmesRecords.EnergySourceEq(loadId, loadName, equipmentContainerId);
            writer.writeEnergySource(energySource);
        } else {
            String loadGroup = getLoadGroup(CgmesNames.NONCONFORM_LOAD);
            CgmesRecords.EnergyConsumerEq energyConsumer = new CgmesRecords.EnergyConsumerEq(
                CgmesNames.NONCONFORM_LOAD,
                loadId,
                loadName,
                loadGroup,
                equipmentContainerId,
                null
            );
            writer.writeEnergyConsumer(energyConsumer);
        }

        CgmesRecords.TerminalEq terminal = new CgmesRecords.TerminalEq(terminalId, 1, loadId, cnId);
        writer.writeTerminal(terminal);
    }

    private void writeLoads() throws XMLStreamException {
        for (Load load : network.getLoads()) {
            if (context.isExportedEquipment(load)) {
                String className = CgmesExportUtil.loadClassName(load);
                String loadId = context.getNamingStrategy().getCgmesId(load);
                switch (className) {
                    case CgmesNames.ASYNCHRONOUS_MACHINE ->
                        writer.writeAsynchronousMachine(
                            new CgmesRecords.AsynchronousMachineEq(loadId, load.getNameOrId())
                        );
                    case CgmesNames.ENERGY_SOURCE -> {
                        CgmesRecords.EnergySourceEq energySource = new CgmesRecords.EnergySourceEq(
                            loadId,
                            load.getNameOrId(),
                            context.getNamingStrategy().getCgmesId(load.getTerminal().getVoltageLevel())
                        );
                        writer.writeEnergySource(energySource);
                    }
                    case CgmesNames.ENERGY_CONSUMER, CgmesNames.CONFORM_LOAD, CgmesNames.NONCONFORM_LOAD, CgmesNames.STATION_SUPPLY -> {
                        String loadGroup = getLoadGroup(className);
                        String loadResponseCharacteristicId = writeLoadResponseCharacteristic(load);
                        CgmesRecords.EnergyConsumerEq energyConsumer = new CgmesRecords.EnergyConsumerEq(
                            className,
                            loadId,
                            load.getNameOrId(),
                            loadGroup,
                            context.getNamingStrategy().getCgmesId(load.getTerminal().getVoltageLevel()),
                            loadResponseCharacteristicId
                        );
                        writer.writeEnergyConsumer(energyConsumer);
                    }
                    default -> throw new PowsyblException("Unexpected class name: " + className);
                }
            }
        }
    }

    private String getLoadGroup(String loadClassName) throws XMLStreamException {
        // Only ConformLoad and NonConformLoad belong to a LoadGroup
        if (!CgmesNames.CONFORM_LOAD.equals(loadClassName) && !CgmesNames.NONCONFORM_LOAD.equals(loadClassName)) {
            return null;
        }

        // Get or create load group for that load class
        if (!loadGroupsByLoadClass.containsKey(loadClassName)) {
            writeLoadGroup(loadClassName);
        }
        return loadGroupsByLoadClass.get(loadClassName);
    }

    private void writeLoadGroup(String loadClassName) throws XMLStreamException {
        boolean isConformLoad = CgmesNames.CONFORM_LOAD.equals(loadClassName);
        String groupClassName = isConformLoad ? CgmesNames.CONFORM_LOAD_GROUP : CgmesNames.NONCONFORM_LOAD_GROUP;
        String groupId = context.getNamingStrategy().getCgmesId(ref(loadClassName), LOAD_GROUP, ref(network));
        String groupName = isConformLoad ? "Conform loads" : "NonConform loads";
        String subLoadAreaId = context.getNamingStrategy().getCgmesId(refTyped(network), SUB_LOAD_AREA);
        CgmesRecords.LoadGroupEq loadGroupEq = new CgmesRecords.LoadGroupEq(
            groupClassName,
            groupId,
            groupName,
            subLoadAreaId
        );
        writer.writeLoadGroup(loadGroupEq);
        loadGroupsByLoadClass.put(loadClassName, groupId);
    }

    private String writeLoadResponseCharacteristic(Load load) throws XMLStreamException {
        Optional<LoadModel> optionalLoadModel = load.getModel();

        if (optionalLoadModel.isEmpty()) {
            return null;
        }
        String loadResponseId = context.getNamingStrategy().getCgmesId(refTyped(load), LOAD_RESPONSE_CHARACTERISTICS);
        String loadResponseName = "LRC_" + load.getNameOrId();
        if (optionalLoadModel.get().getType() == LoadModelType.EXPONENTIAL) {
            ExponentialLoadModel exponentialLoadModel = (ExponentialLoadModel) optionalLoadModel.get();
            boolean exponentModel = exponentialLoadModel.getNp() != 0 || exponentialLoadModel.getNq() != 0;
            CgmesRecords.LoadResponseCharacteristicEq loadResponseCharacteristic = new CgmesRecords.LoadResponseCharacteristicEq(
                loadResponseId,
                loadResponseName,
                exponentModel,
                exponentialLoadModel.getNp(),
                exponentialLoadModel.getNq(),
                0.0,
                0.0,
                0.0,
                0.0,
                0.0,
                0.0
            );
            writer.writeLoadResponseCharacteristic(loadResponseCharacteristic);
            return loadResponseId;
        } else if (optionalLoadModel.get().getType() == LoadModelType.ZIP) {
            ZipLoadModel zipLoadModel = (ZipLoadModel) optionalLoadModel.get();
            CgmesRecords.LoadResponseCharacteristicEq loadResponseCharacteristic = new CgmesRecords.LoadResponseCharacteristicEq(
                loadResponseId,
                loadResponseName,
                false,
                0.0,
                0.0,
                zipLoadModel.getC0p(),
                zipLoadModel.getC0q(),
                zipLoadModel.getC1p(),
                zipLoadModel.getC1q(),
                zipLoadModel.getC2p(),
                zipLoadModel.getC2q()
            );
            writer.writeLoadResponseCharacteristic(loadResponseCharacteristic);
            return loadResponseId;
        } else {
            return null;
        }
    }

    private void writeGenerators() throws XMLStreamException {
        // Multiple synchronous machines may be grouped in the same generating unit
        // We have to write each generating unit only once
        for (Generator generator : network.getGenerators()) {
            String cgmesOriginalClass = generator.getProperty(PROPERTY_CGMES_ORIGINAL_CLASS, CgmesNames.SYNCHRONOUS_MACHINE);
            String regulatingControlId;
            switch (cgmesOriginalClass) {
                case CgmesNames.EQUIVALENT_INJECTION:
                    String reactiveCapabilityCurveId = writeReactiveCapabilityCurve(generator);
                    String baseVoltageId = context.getBaseVoltageIdFromNominalV(generator.getTerminal().getVoltageLevel().getNominalV());
                    // Regulation capability is EQ data: it must not depend on the current regulating status
                    boolean regulationCapability = generator.getVoltageRegulation() != null;
                    CgmesRecords.EquivalentInjectionEq equivalentInjection = new CgmesRecords.EquivalentInjectionEq(
                        context.getNamingStrategy().getCgmesId(generator),
                        generator.getNameOrId(),
                        regulationCapability,
                        generator.getMaxP(),
                        getNullableMaxQ(generator),
                        generator.getMinP(),
                        getNullableMinQ(generator),
                        reactiveCapabilityCurveId,
                        baseVoltageId
                    );
                    writer.writeEquivalentInjection(equivalentInjection);
                    break;
                case CgmesNames.EXTERNAL_NETWORK_INJECTION:
                    regulatingControlId = writeRegulatingControl(generator);
                    CgmesRecords.ExternalNetworkInjectionEq externalNetworkInjection = new CgmesRecords.ExternalNetworkInjectionEq(
                        context.getNamingStrategy().getCgmesId(generator),
                        generator.getNameOrId(),
                        context.getNamingStrategy().getCgmesId(generator.getTerminal().getVoltageLevel()),
                        obtainGeneratorGovernorScd(generator),
                        generator.getMaxP(),
                        getMaxQ(generator),
                        generator.getMinP(),
                        getMinQ(generator),
                        regulatingControlId
                    );
                    writer.writeExternalNetworkInjection(externalNetworkInjection);
                    break;
                case CgmesNames.SYNCHRONOUS_MACHINE:
                    regulatingControlId = writeRegulatingControl(generator);
                    writeSynchronousMachine(generator, generator.getMinP(), generator.getMaxP(), generator.getTargetP(),
                        generator.getRatedS(), generator.getEnergySource(), regulatingControlId);
                    break;
                default:
                    throw new PowsyblException("Unexpected cgmes equipment " + cgmesOriginalClass);
            }
        }
    }

    private String writeRegulatingControl(Connectable<?> connectable) throws XMLStreamException {
        String regulatingControlId = null;
        if (connectable instanceof VoltageRegulationHolder<?> regulationHolder && regulationHolder.getVoltageRegulation() != null) {
            regulatingControlId = context.getNamingStrategy().getCgmesIdFromProperty(connectable, PROPERTY_REGULATING_CONTROL);
            Terminal regulatingTerminal = regulationHolder.getRegulatingTerminal();
            if (connectable instanceof Generator && context.isExportGeneratorsInLocalRegulationMode()) {
                regulatingTerminal = regulationHolder.getTerminal();
            }
            String regulatingTerminalId = getTerminalId(regulatingTerminal, context);
            String mode = getRegulatingControlMode(regulationHolder.getVoltageRegulation());
            if (!regulatingControlsWritten.contains(regulatingControlId)) {
                String regulatingControlName = "RC_" + connectable.getNameOrId();
                CgmesRecords.RegulatingControlEq regulatingControl = new CgmesRecords.RegulatingControlEq(
                    regulatingControlId,
                    regulatingControlName,
                    regulatingTerminalId,
                    mode
                );
                writer.writeRegulatingControl(regulatingControl);
                regulatingControlsWritten.add(regulatingControlId);
            }
        }
        return regulatingControlId;
    }

    private double obtainGeneratorGovernorScd(Generator generator) {
        String governorScd = generator.getProperty(PROPERTY_GOVERNOR_SCD);
        return governorScd == null ? 0.0 : Double.parseDouble(governorScd);
    }

    private void writeBatteries() throws XMLStreamException {
        // Multiple synchronous machines may be grouped in the same generating unit
        // We have to write each generating unit only once
        for (Battery battery : network.getBatteries()) {
            writeSynchronousMachine(battery, battery.getMinP(), battery.getMaxP(), battery.getTargetP(),
                Double.NaN, EnergySource.HYDRO, null);
        }
    }

    private <I extends ReactiveLimitsHolder & Injection<I>> void writeSynchronousMachine(I i,
                                                                                         double minP,
                                                                                         double maxP,
                                                                                         double targetP,
                                                                                         double ratedS,
                                                                                         EnergySource energySource,
                                                                                         String regulatingControlId)
        throws XMLStreamException {
        double defaultRatedS = computeDefaultRatedS(i, minP, maxP);

        String reactiveLimitsId = writeReactiveCapabilityCurve(i);
        String kind = obtainSynchronousMachineKind(i);
        String generatingUnitId = "condenser".equals(kind) ? null : context.getNamingStrategy().getCgmesIdFromProperty(i, PROPERTY_GENERATING_UNIT);

        CgmesRecords.SynchronousMachineEq synchronousMachine = new CgmesRecords.SynchronousMachineEq(
            context.getNamingStrategy().getCgmesId(i),
            i.getNameOrId(),
            getNullableMaxQ(i),
            getNullableMinQ(i),
            kind,
            Double.isNaN(ratedS) ? defaultRatedS : ratedS,
            reactiveLimitsId,
            generatingUnitId,
            regulatingControlId,
            context.getNamingStrategy().getCgmesId(i.getTerminal().getVoltageLevel())
        );
        writer.writeSynchronousMachine(synchronousMachine);

        if (generatingUnitId != null && !generatingUnitsWritten.contains(generatingUnitId)) {

            String hydroPowerPlantId = generatingUnitWriteHydroPowerPlantAndFossilFuel(i, energySource, generatingUnitId);
            String windGenUnitType = i.getProperty(PROPERTY_WIND_GEN_UNIT_TYPE, "onshore");  // considered onshore if property missing

            // We have not preserved the names of generating units
            // We name generating units based on the first machine found
            String generatingUnitName = "GU_" + i.getNameOrId();
            CgmesRecords.GeneratingUnitEq generatingUnit = new CgmesRecords.GeneratingUnitEq(
                generatingUnitClassName(energySource),
                generatingUnitId,
                generatingUnitName,
                targetP,
                maxP,
                minP,
                windGenUnitType,
                i.getTerminal().getVoltageLevel().getSubstation().map(s -> context.getNamingStrategy().getCgmesId(s)).orElse(null),
                hydroPowerPlantId
            );
            writer.writeGeneratingUnit(generatingUnit);
            generatingUnitsWritten.add(generatingUnitId);
        }
    }

    private <I extends ReactiveLimitsHolder & Injection<I>> String writeReactiveCapabilityCurve(I i) throws XMLStreamException {
        String reactiveLimitsId = null;
        if (i.getReactiveLimits().getKind().equals(ReactiveLimitsKind.CURVE)) {
            ReactiveCapabilityCurve curve = i.getReactiveLimits(ReactiveCapabilityCurve.class);
            if (curveMustBeWritten(curve)) {
                reactiveLimitsId = context.getNamingStrategy().getCgmesId(refTyped(i), REACTIVE_CAPABILITY_CURVE);
                int pointIndex = 0;
                for (ReactiveCapabilityCurve.Point point : curve.getPoints()) {
                    String pointId = context.getNamingStrategy().getCgmesId(refTyped(i), ref(pointIndex), REACTIVE_CAPABIILITY_CURVE_POINT);
                    CgmesRecords.CurveDataEq curveData = new CgmesRecords.CurveDataEq(
                        pointId,
                        point.getP(),
                        point.getMinQ(),
                        point.getMaxQ(),
                        reactiveLimitsId
                    );
                    writer.writeCurveData(curveData);
                    pointIndex++;
                }
                String reactiveCapabilityCurveName = "RCC_" + i.getNameOrId();
                CgmesRecords.CurveEq reactiveCapabilityCurve = new CgmesRecords.CurveEq(
                    reactiveLimitsHolderClassName(i),
                    reactiveLimitsId,
                    reactiveCapabilityCurveName
                );
                writer.writeCurve(reactiveCapabilityCurve);
            }
        }
        return reactiveLimitsId;
    }

    private boolean curveMustBeWritten(ReactiveCapabilityCurve curve) {
        return getCurveMaxQ(curve) > getCurveMinQ(curve);
    }

    private <I extends ReactiveLimitsHolder & Injection<I>> Double getNullableMinQ(I i) {
        if (i.getReactiveLimits().getKind().equals(ReactiveLimitsKind.CURVE)) {
            ReactiveCapabilityCurve curve = i.getReactiveLimits(ReactiveCapabilityCurve.class);
            if (curveMustBeWritten(curve)) {
                return null;
            }
        }
        return getMinQ(i);
    }

    private <I extends ReactiveLimitsHolder & Injection<I>> double getMinQ(I i) {
        if (i.getReactiveLimits().getKind().equals(ReactiveLimitsKind.CURVE)) {
            return getCurveMinQ(i.getReactiveLimits(ReactiveCapabilityCurve.class));
        } else if (i.getReactiveLimits().getKind().equals(ReactiveLimitsKind.MIN_MAX)) {
            return i.getReactiveLimits(MinMaxReactiveLimits.class).getMinQ();
        } else {
            throw new PowsyblException("Unexpected ReactiveLimits type in the generator " + i.getNameOrId());
        }
    }

    private <I extends ReactiveLimitsHolder & Injection<I>> Double getNullableMaxQ(I i) {
        if (i.getReactiveLimits().getKind().equals(ReactiveLimitsKind.CURVE)) {
            ReactiveCapabilityCurve curve = i.getReactiveLimits(ReactiveCapabilityCurve.class);
            if (curveMustBeWritten(curve)) {
                return null;
            }
        }
        return getMaxQ(i);
    }

    private <I extends ReactiveLimitsHolder & Injection<I>> double getMaxQ(I i) {
        if (i.getReactiveLimits().getKind().equals(ReactiveLimitsKind.CURVE)) {
            return getCurveMaxQ(i.getReactiveLimits(ReactiveCapabilityCurve.class));
        } else if (i.getReactiveLimits().getKind().equals(ReactiveLimitsKind.MIN_MAX)) {
            return i.getReactiveLimits(MinMaxReactiveLimits.class).getMaxQ();
        } else {
            throw new PowsyblException("Unexpected ReactiveLimits type in the generator " + i.getNameOrId());
        }
    }

    private double getCurveMinQ(ReactiveCapabilityCurve curve) {
        return curve.getPoints()
                .stream()
                .map(ReactiveCapabilityCurve.Point::getMinQ)
                .min(Double::compareTo)
                .orElseThrow();
    }

    private double getCurveMaxQ(ReactiveCapabilityCurve curve) {
        return curve.getPoints()
                .stream()
                .map(ReactiveCapabilityCurve.Point::getMaxQ)
                .max(Double::compareTo)
                .orElseThrow();
    }

    private <I extends ReactiveLimitsHolder & Injection<I>> String generatingUnitWriteHydroPowerPlantAndFossilFuel(I i,
                                                                                                                   EnergySource energySource,
                                                                                                                   String generatingUnit) throws XMLStreamException {
        String hydroPlantStorageType = i.getProperty(PROPERTY_HYDRO_PLANT_STORAGE_TYPE);
        String hydroPowerPlantId = null;
        if (hydroPlantStorageType != null && energySource.equals(EnergySource.HYDRO)) {
            String hydroPowerPlantName = i.getNameOrId();
            hydroPowerPlantId = context.getNamingStrategy().getCgmesId(ref(i), HYDRO_POWER_PLANT);
            CgmesRecords.HydroPowerPlantEq hydroPlant = new CgmesRecords.HydroPowerPlantEq(
                hydroPowerPlantId,
                hydroPowerPlantName,
                "HydroPlantStorageKind." + hydroPlantStorageType
            );
            writer.writeHydroPowerPlant(hydroPlant);
        }

        String fossilFuelType = i.getProperty(PROPERTY_FOSSIL_FUEL_TYPE);
        if (fossilFuelType != null && !fossilFuelType.isEmpty() && energySource.equals(EnergySource.THERMAL)) {
            String[] fossilFuelTypeArray = fossilFuelType.split(";");
            for (int j = 0; j < fossilFuelTypeArray.length; j++) {
                String fossilFuelName = i.getNameOrId();
                String fossilFuelId = context.getNamingStrategy().getCgmesId(refTyped(i), ref(j), THERMAL_GENERATING_UNIT, FOSSIL_FUEL);
                CgmesRecords.FossilFuelEq fossilFuelEq = new CgmesRecords.FossilFuelEq(
                    fossilFuelId,
                    fossilFuelName,
                    "FuelType." + fossilFuelTypeArray[j],
                    generatingUnit
                );
                writer.writeFossilFuel(fossilFuelEq);
            }
        }

        return hydroPowerPlantId;
    }

    private <I extends ReactiveLimitsHolder & Injection<I>> double computeDefaultRatedS(I i, double minP, double maxP) {
        List<Double> values = new ArrayList<>();
        values.add(Math.abs(minP));
        values.add(Math.abs(maxP));
        ReactiveLimits limits = i.getReactiveLimits();
        if (limits.getKind() == ReactiveLimitsKind.MIN_MAX) {
            values.add(Math.abs(i.getReactiveLimits(MinMaxReactiveLimits.class).getMinQ()));
            values.add(Math.abs(i.getReactiveLimits(MinMaxReactiveLimits.class).getMaxQ()));
        } else { // reactive capability curve
            ReactiveCapabilityCurve curve = i.getReactiveLimits(ReactiveCapabilityCurve.class);
            for (ReactiveCapabilityCurve.Point p : curve.getPoints()) {
                values.add(Math.abs(p.getP()));
                values.add(Math.abs(p.getMinQ()));
                values.add(Math.abs(p.getMaxQ()));
                values.add(Math.sqrt(p.getP() * p.getP() + p.getMinQ() * p.getMinQ()));
                values.add(Math.sqrt(p.getP() * p.getP() + p.getMaxQ() * p.getMaxQ()));
            }
        }
        values.sort(Double::compareTo);
        return values.getLast();
    }

    private void writeShuntCompensators() throws XMLStreamException {
        for (ShuntCompensator s : network.getShuntCompensators()) {
            if ("true".equals(s.getProperty(PROPERTY_IS_EQUIVALENT_SHUNT))) {
                // Must have been mapped to a linear shunt compensator with 1 section
                CgmesRecords.EquivalentShuntEq equivalentShunt = new CgmesRecords.EquivalentShuntEq(
                    context.getNamingStrategy().getCgmesId(s),
                    s.getNameOrId(),
                    s.getB(s.getMaximumSectionCount()),
                    s.getG(s.getMaximumSectionCount()),
                    context.getNamingStrategy().getCgmesId(s.getTerminal().getVoltageLevel())
                );
                writer.writeEquivalentShunt(equivalentShunt);
            } else {
                // Shunt can only regulate voltage
                double bPerSection = 0.0;
                double gPerSection = Double.NaN;
                if (s.getModelType().equals(ShuntCompensatorModelType.LINEAR)) {
                    bPerSection = ((ShuntCompensatorLinearModel) s.getModel()).getBPerSection();
                    gPerSection = ((ShuntCompensatorLinearModel) s.getModel()).getGPerSection();
                }
                String regulatingControlId = writeRegulatingControl(s);
                CgmesRecords.ShuntCompensatorEq shuntCompensator = new CgmesRecords.ShuntCompensatorEq(
                    shuntCompensatorClassName(s.getModelType()),
                    context.getNamingStrategy().getCgmesId(s),
                    s.getNameOrId(),
                    bPerSection,
                    gPerSection,
                    s.getMaximumSectionCount(),
                    s.getTerminal().getVoltageLevel().getNominalV(),
                    s.getSectionCount(),
                    regulatingControlId,
                    context.getNamingStrategy().getCgmesId(s.getTerminal().getVoltageLevel())
                );
                writer.writeShuntCompensator(shuntCompensator);
                if (s.getModelType().equals(ShuntCompensatorModelType.NON_LINEAR)) {
                    double b = 0.0;
                    double g = 0.0;
                    for (int section = 1; section <= s.getMaximumSectionCount(); section++) {
                        String pointId = context.getNamingStrategy().getCgmesId(refTyped(s), ref(section), SHUNT_COMPENSATOR);
                        CgmesRecords.NonlinearShuntCompensatorPointEq point = new CgmesRecords.NonlinearShuntCompensatorPointEq(
                            pointId,
                            s.getB(section) - b,
                            s.getG(section) - g,
                            section,
                            context.getNamingStrategy().getCgmesId(s)
                        );
                        writer.writeNonLinearShuntCompensatorPoint(point);
                        b = s.getB(section);
                        g = s.getG(section);
                    }
                }
            }
        }
    }

    private void writeStaticVarCompensators() throws XMLStreamException {
        for (StaticVarCompensator svc : network.getStaticVarCompensators()) {
            String regulatingControlId = writeRegulatingControl(svc);
            double inductiveRating = svc.getBmin() == 0 ? 0 : 1 / svc.getBmin();
            double capacitiveRating = svc.getBmax() == 0 ? 0 : 1 / svc.getBmax();
            String regulationMode = svc.isWithMode(RegulationMode.VOLTAGE) ? "SVCControlMode.voltage" : "SVCControlMode.reactivePower";
            double slope = svc.getVoltageRegulation() != null ? svc.getVoltageRegulation().getSlope() : Double.NaN;
            CgmesRecords.StaticVarCompensatorEq staticVarCompensator = new CgmesRecords.StaticVarCompensatorEq(
                context.getNamingStrategy().getCgmesId(svc),
                svc.getNameOrId(),
                capacitiveRating,
                inductiveRating,
                slope,
                regulationMode,
                svc.getRegulatingTargetV(),
                regulatingControlId,
                context.getNamingStrategy().getCgmesId(svc.getTerminal().getVoltageLevel())
            );
            writer.writeStaticVarCompensator(staticVarCompensator);
        }
    }

    private void writeLines() throws XMLStreamException {
        for (Line line : network.getLines()) {
            writer.writeACLineSegment(acLineSegment(line, context));
            writeBranchLimits(line, getTerminalId(line.getTerminal1(), context), getTerminalId(line.getTerminal2(), context));
        }
    }

    private static CgmesRecords.ACLineSegmentEq acLineSegment(Line line, CgmesExportContext context) {
        return acLineSegment(line, context, EqOldValues.NONE);
    }

    private static CgmesRecords.ACLineSegmentEq acLineSegment(Line line, CgmesExportContext context, EqOldValues oldValues) {
        double baseVoltage = Math.max(line.getTerminal1().getVoltageLevel().getNominalV(), line.getTerminal2().getVoltageLevel().getNominalV());
        return acLineSegment(context.getNamingStrategy().getCgmesId(line), line.getNameOrId(),
            oldValues.getDouble(line, "r", line.getR()), oldValues.getDouble(line, "x", line.getX()),
            oldValues.getDouble(line, "g1", line.getG1()), oldValues.getDouble(line, "g2", line.getG2()),
            oldValues.getDouble(line, "b1", line.getB1()), oldValues.getDouble(line, "b2", line.getB2()),
            context.getBaseVoltageIdFromNominalV(baseVoltage));
    }

    /**
     * The ACLineSegment of a line, with gch = g1 + g2 and bch = b1 + b2.
     */
    static CgmesRecords.ACLineSegmentEq acLineSegment(String rdfId, String name, double r, double x,
                                                      double g1, double g2, double b1, double b2, String baseVoltage) {
        return new CgmesRecords.ACLineSegmentEq(rdfId, name, r, x, g1 + g2, b1 + b2, baseVoltage);
    }

    private void writeTwoWindingsTransformers() throws XMLStreamException {
        for (TwoWindingsTransformer twt : network.getTwoWindingsTransformers()) {
            CgmesRecords.PowerTransformerEq powerTransformer = new CgmesRecords.PowerTransformerEq(
                context.getNamingStrategy().getCgmesId(twt),
                twt.getNameOrId(),
                twt.getSubstation().map(s -> context.getNamingStrategy().getCgmesId(s)).orElse(null)
            );
            writer.writePowerTransformer(powerTransformer);
            List<CgmesRecords.PowerTransformerEndEq> ends = powerTransformerEnds(twt, context);
            writer.writePowerTransformerEnd(ends.get(0));
            writer.writePowerTransformerEnd(ends.get(1));
            String end1Id = ends.get(0).rdfId();

            // Export tap changers:
            // We are exporting the tap changer as it is modeled in IIDM, always at end 1
            int endNumber = 1;
            writePhaseTapChanger(twt, twt.getPhaseTapChanger(), twt.getNameOrId(), endNumber, end1Id, twt.getRatedU1());
            writeRatioTapChanger(twt, twt.getRatioTapChanger(), twt.getNameOrId(), endNumber, end1Id, twt.getRatedU1());
            writeBranchLimits(twt, getTerminalId(twt.getTerminal1(), context), getTerminalId(twt.getTerminal2(), context));
        }
    }

    /**
     * The PowerTransformerEnd objects of the sides 1 and 2 of a two windings transformer.
     */
    private static List<CgmesRecords.PowerTransformerEndEq> powerTransformerEnds(TwoWindingsTransformer twt, CgmesExportContext context) {
        return powerTransformerEnds(twt, context, EqOldValues.NONE);
    }

    private static List<CgmesRecords.PowerTransformerEndEq> powerTransformerEnds(TwoWindingsTransformer twt, CgmesExportContext context, EqOldValues oldValues) {
        String end1Id = context.getNamingStrategy().getCgmesIdFromAlias(twt, ALIAS_TRANSFORMER_END1);

        // High voltage could be assigned to endNumber = 1 if parameterized.
        EndNumberAssignerForTwoWindingsTransformer endNumberAssigner = new EndNumberAssignerForTwoWindingsTransformer(twt, context.exportTransformersWithHighestVoltageAtEnd1());
        PowerTransformerEndsParameters p = new PowerTransformerEndsParameters(endNumberAssigner.getEndNumberForSide1(),
            twt.getRatedU1(), twt.getRatedU2(), oldValues.getDouble(twt, "r", twt.getR()), oldValues.getDouble(twt, "x", twt.getX()),
            oldValues.getDouble(twt, "g", twt.getG()), oldValues.getDouble(twt, "b", twt.getB()));

        String baseVoltage1Id = context.getBaseVoltageIdFromNominalV(twt.getTerminal1().getVoltageLevel().getNominalV());
        CgmesRecords.PowerTransformerEndEq end1 = new CgmesRecords.PowerTransformerEndEq(
            end1Id,
            twt.getNameOrId() + "_1",
            endNumberAssigner.getEndNumberForSide1(),
            p.getEnd1R(),
            p.getEnd1X(),
            p.getEnd1G(),
            p.getEnd1B(),
            getValidRatedS(twt),
            twt.getRatedU1(),
            context.getNamingStrategy().getCgmesId(twt),
            baseVoltage1Id,
            getTerminalId(twt.getTerminal1(), context)
        );
        String end2Id = context.getNamingStrategy().getCgmesIdFromAlias(twt, ALIAS_TRANSFORMER_END2);
        String baseVoltage2Id = context.getBaseVoltageIdFromNominalV(twt.getTerminal2().getVoltageLevel().getNominalV());
        CgmesRecords.PowerTransformerEndEq end2 = new CgmesRecords.PowerTransformerEndEq(
            end2Id,
            twt.getNameOrId() + "_2",
            endNumberAssigner.getEndNumberForSide2(),
            p.getEnd2R(),
            p.getEnd2X(),
            p.getEnd2G(),
            p.getEnd2B(),
            getValidRatedS(twt),
            twt.getRatedU2(),
            context.getNamingStrategy().getCgmesId(twt),
            baseVoltage2Id,
            getTerminalId(twt.getTerminal2(), context)
        );
        return List.of(end1, end2);
    }

    private void writeThreeWindingsTransformers() throws XMLStreamException {
        for (ThreeWindingsTransformer twt : network.getThreeWindingsTransformers()) {
            CgmesRecords.PowerTransformerEq powerTransformer = new CgmesRecords.PowerTransformerEq(
                context.getNamingStrategy().getCgmesId(twt),
                twt.getNameOrId(),
                twt.getSubstation().map(s -> context.getNamingStrategy().getCgmesId(s)).orElse(null)
            );
            writer.writePowerTransformer(powerTransformer);

            EndNumberAssignerForThreeWindingsTransformer endNumberAssigner = new EndNumberAssignerForThreeWindingsTransformer(twt, context.exportTransformersWithHighestVoltageAtEnd1());

            writeThreeWindingsTransformerEnd(twt.getLeg1(), endNumberAssigner.getEndNumberForLeg1());
            writeThreeWindingsTransformerEnd(twt.getLeg2(), endNumberAssigner.getEndNumberForLeg2());
            writeThreeWindingsTransformerEnd(twt.getLeg3(), endNumberAssigner.getEndNumberForLeg3());
        }
    }

    private static double getValidRatedS(RatioTapChangerHolder transformer) {
        return switch (transformer) {
            case TwoWindingsTransformer tw2 ->
                Double.isNaN(tw2.getRatedS()) ? CgmesExportContext.POWER_TRANSFORMER_END_RATED_S_DEFAULT_VALUE : tw2.getRatedS();
            case ThreeWindingsTransformer.Leg leg ->
                Double.isNaN(leg.getRatedS()) ? CgmesExportContext.POWER_TRANSFORMER_END_RATED_S_DEFAULT_VALUE : leg.getRatedS();
            default ->
                throw new IllegalArgumentException("Unexpected connectable type: " + transformer.getClass().getName());
        };
    }

    private static class EndNumberAssigner {
        private final List<Pair<Double, Integer>> sortedNominalVoltagesSide;

        EndNumberAssigner(double... nominalVoltagesSortedBySide) {
            sortedNominalVoltagesSide = new ArrayList<>();
            for (int k = 0; k < nominalVoltagesSortedBySide.length; k++) {
                sortedNominalVoltagesSide.add(Pair.of(nominalVoltagesSortedBySide[k], k + 1));
            }
            sortedNominalVoltagesSide.sort((Pair<Double, Integer> o1, Pair<Double, Integer> o2) -> {
                if (o1.getLeft() > o2.getLeft()) {
                    return -1;
                } else if (o1.getLeft().equals(o2.getLeft())) {
                    // If nominal values are equal, keep the original side order
                    return Integer.compare(o1.getRight(), o2.getRight());
                } else {
                    return 1;
                }
            });
        }

        int get(double nominalV, int side) {
            return sortedNominalVoltagesSide.indexOf(Pair.of(nominalV, side)) + 1;
        }
    }

    private static class EndNumberAssignerForTwoWindingsTransformer extends EndNumberAssigner {
        private final TwoWindingsTransformer twt;

        private final boolean sorted;

        EndNumberAssignerForTwoWindingsTransformer(TwoWindingsTransformer twt, boolean sorted) {
            super(twt.getTerminal1().getVoltageLevel().getNominalV(), twt.getTerminal2().getVoltageLevel().getNominalV());
            this.twt = twt;
            this.sorted = sorted;
        }

        private int getEndNumberForSide1() {
            return sorted ? get(twt.getTerminal1().getVoltageLevel().getNominalV(), 1) : 1;
        }

        private int getEndNumberForSide2() {
            return sorted ? get(twt.getTerminal2().getVoltageLevel().getNominalV(), 2) : 2;
        }
    }

    private static class EndNumberAssignerForThreeWindingsTransformer extends EndNumberAssigner {
        private final ThreeWindingsTransformer twt;

        private final boolean sorted;

        EndNumberAssignerForThreeWindingsTransformer(ThreeWindingsTransformer twt, boolean sorted) {
            super(twt.getLeg1().getTerminal().getVoltageLevel().getNominalV(),
                    twt.getLeg2().getTerminal().getVoltageLevel().getNominalV(),
                    twt.getLeg3().getTerminal().getVoltageLevel().getNominalV());
            this.twt = twt;
            this.sorted = sorted;
        }

        private int getEndNumberForLeg1() {
            return sorted ? get(twt.getLeg1().getTerminal().getVoltageLevel().getNominalV(), 1) : 1;
        }

        private int getEndNumberForLeg2() {
            return sorted ? get(twt.getLeg2().getTerminal().getVoltageLevel().getNominalV(), 2) : 2;
        }

        private int getEndNumberForLeg3() {
            return sorted ? get(twt.getLeg3().getTerminal().getVoltageLevel().getNominalV(), 3) : 3;
        }
    }

    /**
     * The impedances of the two ends of a two windings transformer, from the values of the transformer.
     */
    static final class PowerTransformerEndsParameters {

        PowerTransformerEndsParameters(int endNumberForSide1, double ratedU1, double ratedU2, double r, double x, double g, double b) {
            this.endNumberForSide1 = endNumberForSide1;
            double a0 = ratedU1 / ratedU2;
            a02 = a0 * a0;
            this.r = r;
            this.x = x;
            this.g = g;
            this.b = b;
        }

        double getEnd1R() {
            return endNumberForSide1 == 1 ? r * a02 : 0;
        }

        double getEnd1X() {
            return endNumberForSide1 == 1 ? x * a02 : 0;
        }

        double getEnd1G() {
            return endNumberForSide1 == 1 ? g / a02 : 0;
        }

        double getEnd1B() {
            return endNumberForSide1 == 1 ? b / a02 : 0;
        }

        double getEnd2R() {
            return endNumberForSide1 == 1 ? 0 : r;
        }

        double getEnd2X() {
            return endNumberForSide1 == 1 ? 0 : x;
        }

        double getEnd2G() {
            return endNumberForSide1 == 1 ? 0 : g;
        }

        double getEnd2B() {
            return endNumberForSide1 == 1 ? 0 : b;
        }

        private final int endNumberForSide1;
        private final double a02;
        private final double r;
        private final double x;
        private final double g;
        private final double b;
    }

    private void writeThreeWindingsTransformerEnd(ThreeWindingsTransformer.Leg leg, int endNumber) throws XMLStreamException {
        ThreeWindingsTransformer twt = leg.getTransformer();
        int legNumber = leg.getSide().getNum();
        CgmesRecords.PowerTransformerEndEq end = powerTransformerEnd(leg, endNumber, context);
        writer.writePowerTransformerEnd(end);
        writePhaseTapChanger(twt, leg.getPhaseTapChanger(), end.name(), legNumber, end.rdfId(), leg.getRatedU());
        writeRatioTapChanger(twt, leg.getRatioTapChanger(), end.name(), legNumber, end.rdfId(), leg.getRatedU());
        writeFlowsLimits(leg, end.terminal());
    }

    private static CgmesRecords.PowerTransformerEndEq powerTransformerEnd(ThreeWindingsTransformer.Leg leg, int endNumber, CgmesExportContext context) {
        return powerTransformerEnd(leg, endNumber, context, EqOldValues.NONE);
    }

    private static CgmesRecords.PowerTransformerEndEq powerTransformerEnd(ThreeWindingsTransformer.Leg leg, int endNumber, CgmesExportContext context,
                                                                          EqOldValues oldValues) {
        // Retrieve identifiers for export
        ThreeWindingsTransformer twt = leg.getTransformer();
        int legNumber = leg.getSide().getNum();
        String twtId = context.getNamingStrategy().getCgmesId(twt);
        String twtName = twt.getNameOrId() + "_" + legNumber;
        String terminalId = getTerminalId(leg.getTerminal(), context);
        String endId = context.getNamingStrategy().getCgmesIdFromAlias(twt, CgmesExportUtil.getTransformerEndAliasType(String.valueOf(legNumber)));
        String baseVoltageId = context.getBaseVoltageIdFromNominalV(leg.getTerminal().getVoltageLevel().getNominalV());
        String legAttribute = "leg" + legNumber + ".";
        return powerTransformerEnd(endId, twtName, endNumber, twt.getRatedU0(),
            oldValues.getDouble(twt, legAttribute + "r", leg.getR()), oldValues.getDouble(twt, legAttribute + "x", leg.getX()),
            oldValues.getDouble(twt, legAttribute + "g", leg.getG()), oldValues.getDouble(twt, legAttribute + "b", leg.getB()),
            getValidRatedS(leg), leg.getRatedU(), twtId, baseVoltageId, terminalId);
    }

    /**
     * The PowerTransformerEnd of a leg of a three windings transformer, with the impedance of the leg moved to the rated voltage of the leg.
     */
    static CgmesRecords.PowerTransformerEndEq powerTransformerEnd(String endId, String name, int endNumber, double ratedU0,
                                                                  double legR, double legX, double legG, double legB, double ratedS, double ratedU,
                                                                  String twtId, String baseVoltageId, String terminalId) {
        // structural ratio at end1
        double a0 = ratedU / ratedU0;
        // move structural ratio from end1 to end2
        double a02 = a0 * a0;
        double r = legR * a02;
        double x = legX * a02;
        double g = legG / a02;
        double b = legB / a02;
        return new CgmesRecords.PowerTransformerEndEq(endId, name, endNumber, r, x, g, b, ratedS, ratedU, twtId, baseVoltageId, terminalId);
    }

    private <C extends Connectable<C>> String getTapChangerAliasType(C eq, TapChanger<?, ?, ?, ?> tapChanger, int endNumber) {
        // IIDM TwoWindingTransformer model has phase and ratio tap changer at end 1, and only at end 1.
        // whereas CGMES 2-winding PowerTransformer can have phase or ratio tap changer at one, the other or both ends.
        // - If the original CGMES contained only a tap changer at end 1, no issue, it is exported back with the same id.
        // - If the original CGMES contained both a tap changer at end 1 and at end 2, they have been combined,
        // and we only export back one tap changer with the id of the original one from end 1.
        // - If the original CGMES contained only a tap changer at end 2, it has been moved to end 1 during import
        // and is exported back at end 1, but with its original id.
        String aliasType;
        if (tapChanger instanceof PhaseTapChanger) {
            aliasType = getPhaseTapChangerAliasType(String.valueOf(endNumber));
            if (eq instanceof TwoWindingsTransformer
                && eq.getAliasFromType(ALIAS_PHASE_TAP_CHANGER1).isEmpty()
                && eq.getAliasFromType(ALIAS_PHASE_TAP_CHANGER2).isPresent()) {
                aliasType = ALIAS_PHASE_TAP_CHANGER2;
            }
        } else if (tapChanger instanceof RatioTapChanger) {
            aliasType = getRatioTapChangerAliasType(String.valueOf(endNumber));
            if (eq instanceof TwoWindingsTransformer
                && eq.getAliasFromType(ALIAS_RATIO_TAP_CHANGER1).isEmpty()
                && eq.getAliasFromType(ALIAS_RATIO_TAP_CHANGER2).isPresent()) {
                aliasType = ALIAS_RATIO_TAP_CHANGER2;
            }
        } else {
            throw new IllegalStateException("Unsupported tap changer type: " + tapChanger.getClass().getName());
        }
        return aliasType;
    }

    private <C extends Connectable<C>> void writePhaseTapChanger(C eq,
                                                                 PhaseTapChanger ptc,
                                                                 String twtName,
                                                                 int endNumber,
                                                                 String endId,
                                                                 double neutralU) throws XMLStreamException {
        if (ptc != null) {
            String aliasType = getTapChangerAliasType(eq, ptc, endNumber);
            String tapChangerId = context.getNamingStrategy().getCgmesIdFromAlias(eq, aliasType);
            String cgmesTapChangerId = eq.getAliasFromType(aliasType).orElse(null);
            int neutralStep = getClosestNeutralStep(ptc);
            int normalStep = getNormalStep(eq, cgmesTapChangerId).orElse(neutralStep);
            String tapChangerControlId = null;
            if (CgmesExportUtil.hasTapChangerControlCapability(ptc)) {
                tapChangerControlId = getTapChangerControlId(eq, PHASE_TAP_CHANGER, endNumber, cgmesTapChangerId, context);
                if (!regulatingControlsWritten.contains(tapChangerControlId)) {
                    String mode = CgmesNames.REGULATING_CONTROL_ACTIVE_POWER;
                    String controlName = twtName + "_PTC_RC";
                    String terminalId = getTapChangerRegulatingTerminalId(eq, ptc.getRegulationTerminal(), endNumber, context);
                    if (ptc.getRegulationMode() == PhaseTapChanger.RegulationMode.CURRENT_LIMITER && !Double.isNaN(ptc.getRegulationValue())) {
                        addPhaseTapChangerCurrentLimit(ptc, twtName, tapChangerId, terminalId);
                    }
                    CgmesRecords.TapChangerControlEq tapChangerControl = new CgmesRecords.TapChangerControlEq(
                        tapChangerControlId,
                        controlName,
                        mode,
                        terminalId
                    );
                    writer.writeTapChangerControl(tapChangerControl);
                    regulatingControlsWritten.add(tapChangerControlId);
                }
            }
            String phaseTapChangerTableId = context.getNamingStrategy().getCgmesId(refTyped(eq), ref(endNumber), PHASE_TAP_CHANGER_TABLE);
            CgmesRecords.PhaseTapChangerEq phaseTapChanger = new CgmesRecords.PhaseTapChangerEq(
                tapChangerId,
                twtName + "_PTC",
                ptc.getHighTapPosition(),
                ptc.getLowTapPosition(),
                ptc.hasLoadTapChangingCapabilities(),
                neutralStep,
                neutralU,
                normalStep,
                phaseTapChangerTableId,
                endId,
                tapChangerControlId
            );
            writer.writePhaseTapChanger(phaseTapChanger);
            CgmesRecords.PhaseTapChangerTableEq phaseTapChangerTable = new CgmesRecords.PhaseTapChangerTableEq(
                phaseTapChangerTableId,
                twtName + "_TABLE"
            );
            writer.writePhaseTapChangerTable(phaseTapChangerTable);
            for (Map.Entry<Integer, PhaseTapChangerStep> step : ptc.getAllSteps().entrySet()) {
                String stepId = context.getNamingStrategy().getCgmesId(refTyped(eq), ref(endNumber), ref(step.getKey()), PHASE_TAP_CHANGER_STEP);
                CgmesRecords.PhaseTapChangerTablePointEq point = new CgmesRecords.PhaseTapChangerTablePointEq(
                    stepId,
                    phaseTapChangerTableId,
                    step.getKey(),
                    step.getValue().getR(),
                    step.getValue().getX(),
                    step.getValue().getG(),
                    step.getValue().getB(),
                    1 / step.getValue().getRho(),
                    -step.getValue().getAlpha()
                );
                writer.writePhaseTapChangerTablePoint(point);
            }
        }
    }

    private void addPhaseTapChangerCurrentLimit(PhaseTapChanger ptc, String twtName, String tapChangerId, String terminalId) throws XMLStreamException {
        // Log not supported regulation mode
        CgmesReports.phaseTapChangerCurrentLimiterModeNotSupportedReport(context.getReportNode(), tapChangerId);

        // Create a new OperationalLimitSet as container attached to the regulated terminal
        String operationalLimitSetId = context.getNamingStrategy().getCgmesId(ref(terminalId), ref(PhaseTapChanger.RegulationMode.CURRENT_LIMITER.name()), OPERATIONAL_LIMIT_SET);
        String operationalLimitSetName = twtName + "_PTC_" + PhaseTapChanger.RegulationMode.CURRENT_LIMITER;
        CgmesRecords.OperationalLimitSetEq operationalLimitSet = new CgmesRecords.OperationalLimitSetEq(
            operationalLimitSetId,
            operationalLimitSetName,
            terminalId
        );
        writer.writeOperationalLimitSet(operationalLimitSet);

        // Add a CurrentLimit within the OperationalLimitSet with the current limiter regulation value
        String className = "CurrentLimit";
        String operationalLimitId = context.getNamingStrategy().getCgmesId(ref(operationalLimitSetId), ref(className), PATL, OPERATIONAL_LIMIT_VALUE);
        String operationalLimitTypeId = context.getNamingStrategy().getCgmesId(PATL, OPERATIONAL_LIMIT_TYPE, ref(network));
        CgmesRecords.OperationalLimitEq opearationalLimit = new CgmesRecords.OperationalLimitEq(
            className,
            operationalLimitId,
            "PATL",
            ptc.getRegulationValue(),
            operationalLimitTypeId,
            operationalLimitSetId
        );
        writer.writeOperationalLimit(opearationalLimit);

        // Create the corresponding OperationalLimitType if it hasn't been created already
        if (!exportedLimitTypes.contains(operationalLimitTypeId)) {
            CgmesRecords.OperationalLimitTypeEq operationalLimitType = new CgmesRecords.OperationalLimitTypeEq(
                operationalLimitTypeId,
                "PATL",
                0,
                true,
                "patl"
            );
            writer.writeOperationalLimitType(operationalLimitType);
            exportedLimitTypes.add(operationalLimitTypeId);
        }
    }

    /**
     * A tap changer regulation without a terminal is controlled at the end of the tap changer.
     */
    private static String getTapChangerRegulatingTerminalId(Connectable<?> eq, Terminal regulatingTerminal, int endNumber, CgmesExportContext context) {
        Terminal terminal = regulatingTerminal != null ? regulatingTerminal : eq.getTerminals().get(endNumber - 1);
        return CgmesExportUtil.getTerminalId(terminal, context);
    }

    private <C extends Connectable<C>> void writeRatioTapChanger(C eq,
                                                                 RatioTapChanger rtc,
                                                                 String twtName,
                                                                 int endNumber,
                                                                 String endId,
                                                                 double neutralU) throws XMLStreamException {
        if (rtc != null) {
            String aliasType = getTapChangerAliasType(eq, rtc, endNumber);
            String tapChangerId = context.getNamingStrategy().getCgmesIdFromAlias(eq, aliasType);
            String cgmesTapChangerId = eq.getAliasFromType(aliasType).orElse(null);

            String controlMode = "volt";
            String tapChangerControlId = null;
            if (rtc.getVoltageRegulation() != null) {
                String controlName = twtName + "_RTC_RC";
                String terminalId = getTapChangerRegulatingTerminalId(eq, rtc.getRegulatingTerminal(), endNumber, context);
                tapChangerControlId = getTapChangerControlId(eq, RATIO_TAP_CHANGER, endNumber, cgmesTapChangerId, context);
                if (!regulatingControlsWritten.contains(tapChangerControlId)) {
                    String tccMode = getRegulatingControlMode(rtc.getVoltageRegulation());
                    if (tccMode.equals(CgmesNames.REGULATING_CONTROL_REACTIVE_POWER)) {
                        controlMode = "reactive";
                    }
                    CgmesRecords.TapChangerControlEq tapChangerControl = new CgmesRecords.TapChangerControlEq(
                        tapChangerControlId,
                        controlName,
                        tccMode,
                        terminalId
                    );
                    writer.writeTapChangerControl(tapChangerControl);
                    regulatingControlsWritten.add(tapChangerControlId);
                }
            }

            int neutralStep = getClosestNeutralStep(rtc);
            int normalStep = getNormalStep(eq, cgmesTapChangerId).orElse(neutralStep);
            double stepVoltageIncrement;
            if (rtc.getHighTapPosition() == rtc.getLowTapPosition()) {
                stepVoltageIncrement = 100;
            } else {
                stepVoltageIncrement = 100.0 * (1.0 / rtc.getStep(rtc.getLowTapPosition()).getRho() - 1.0 / rtc.getStep(rtc.getHighTapPosition()).getRho()) /
                    (rtc.getLowTapPosition() - rtc.getHighTapPosition());
            }
            String ratioTapChangerTableId = context.getNamingStrategy().getCgmesId(refTyped(eq), ref(endNumber), RATIO_TAP_CHANGER_TABLE);
            CgmesRecords.RatioTapChangerEq ratioTapChanger = new CgmesRecords.RatioTapChangerEq(
                tapChangerId,
                twtName + "_RTC",
                controlMode,
                stepVoltageIncrement,
                rtc.getHighTapPosition(),
                rtc.getLowTapPosition(),
                rtc.hasLoadTapChangingCapabilities(),
                neutralStep,
                neutralU,
                normalStep,
                ratioTapChangerTableId,
                endId,
                tapChangerControlId
            );
            writer.writeRatioTapChanger(ratioTapChanger);
            CgmesRecords.RatioTapChangerTableEq ratioTapChangerTable = new CgmesRecords.RatioTapChangerTableEq(
                ratioTapChangerTableId,
                twtName + "_TABLE"
            );
            writer.writeRatioTapChangerTable(ratioTapChangerTable);
            for (Map.Entry<Integer, RatioTapChangerStep> step : rtc.getAllSteps().entrySet()) {
                String stepId = context.getNamingStrategy().getCgmesId(refTyped(eq), ref(endNumber), ref(step.getKey()), RATIO_TAP_CHANGER_STEP);
                CgmesRecords.RatioTapChangerTablePointEq point = new CgmesRecords.RatioTapChangerTablePointEq(
                    stepId,
                    ratioTapChangerTableId,
                    step.getKey(),
                    step.getValue().getR(),
                    step.getValue().getX(),
                    step.getValue().getG(),
                    step.getValue().getB(),
                    1 / step.getValue().getRho()
                );
                writer.writeRatioTapChangerTablePoint(point);
            }

        }
    }

    private void writeBoundaryLines() throws XMLStreamException {
        List<String> exported = new ArrayList<>();

        for (BoundaryLine boundaryLine : network.getBoundaryLines(BoundaryLineFilter.UNPAIRED)) {
            writeUnpairedOrPairedBoundaryLines(Collections.singletonList(boundaryLine), exported);
        }

        Map<String, List<BoundaryLine>> boundaryLinesByPairingKey = network.getBoundaryLineStream(BoundaryLineFilter.PAIRED)
            .collect(Collectors.groupingBy(CgmesExportUtil::getEffectivePairingKey));
        for (Map.Entry<String, List<BoundaryLine>> entry : boundaryLinesByPairingKey.entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
            writeUnpairedOrPairedBoundaryLines(entry.getValue(), exported);
        }

    }

    private void writeUnpairedOrPairedBoundaryLines(List<BoundaryLine> boundaryLineList, List<String> exported) throws XMLStreamException {
        // For each boundary line, write an ACLineSegment, its limits and an EquivalentInjection
        double nominalV = boundaryLineList.stream()
            .map(boundaryLine -> boundaryLine.getTerminal().getVoltageLevel().getNominalV())
            .sorted()
            .findFirst()
            .orElseThrow();
        String baseVoltageId = context.getBaseVoltageIdFromNominalV(nominalV);
        String connectivityNodeId = writeBoundaryLinesConnectivity(boundaryLineList, baseVoltageId);

        for (BoundaryLine boundaryLine : boundaryLineList) {
            // New Equivalent Injection
            writeBoundaryLineEquivalentInjection(boundaryLine, baseVoltageId, connectivityNodeId, exported);

            writer.writeACLineSegment(acLineSegment(boundaryLine, context));
            writeFlowsLimits(boundaryLine, getTerminalId(boundaryLine.getTerminal(), context));
        }
    }

    private static CgmesRecords.ACLineSegmentEq acLineSegment(BoundaryLine boundaryLine, CgmesExportContext context) {
        return acLineSegment(boundaryLine, context, EqOldValues.NONE);
    }

    private static CgmesRecords.ACLineSegmentEq acLineSegment(BoundaryLine boundaryLine, CgmesExportContext context, EqOldValues oldValues) {
        // Cast the boundaryLine to an AcLineSegment
        return new CgmesRecords.ACLineSegmentEq(
            context.getNamingStrategy().getCgmesId(boundaryLine),
            boundaryLine.getNameOrId(),
            oldValues.getDouble(boundaryLine, "r", boundaryLine.getR()),
            oldValues.getDouble(boundaryLine, "x", boundaryLine.getX()),
            oldValues.getDouble(boundaryLine, "g", boundaryLine.getG()),
            oldValues.getDouble(boundaryLine, "b", boundaryLine.getB()),
            context.getBaseVoltageIdFromNominalV(boundaryLine.getTerminal().getVoltageLevel().getNominalV())
        );
    }

    private void writeBoundaryLineEquivalentInjection(BoundaryLine boundaryLine, String baseVoltageId, String connectivityNodeId, List<String> exported) throws XMLStreamException {

        double minP = 0.0;
        double maxP = 0.0;
        double minQ = 0.0;
        double maxQ = 0.0;
        if (boundaryLine.getGeneration() != null) {
            minP = boundaryLine.getGeneration().getMinP();
            maxP = boundaryLine.getGeneration().getMaxP();
            if (boundaryLine.getGeneration().getReactiveLimits().getKind().equals(ReactiveLimitsKind.MIN_MAX)) {
                minQ = boundaryLine.getGeneration().getReactiveLimits(MinMaxReactiveLimits.class).getMinQ();
                maxQ = boundaryLine.getGeneration().getReactiveLimits(MinMaxReactiveLimits.class).getMaxQ();
            } else {
                throw new PowsyblException("Unexpected type of ReactiveLimits on the boundary line " + boundaryLine.getNameOrId());
            }
        }
        String equivalentInjectionId = context.getNamingStrategy().getCgmesIdFromProperty(boundaryLine, PROPERTY_EQUIVALENT_INJECTION);
        // check if the equivalent injection has already been written (if several boundary lines linked to same X-node)
        if (equivalentInjectionId != null && !exported.contains(equivalentInjectionId)) {
            CgmesRecords.EquivalentInjectionEq equivalentInjection = new CgmesRecords.EquivalentInjectionEq(
                equivalentInjectionId,
                boundaryLine.getNameOrId() + "_EI",
                boundaryLine.getGeneration() != null,
                maxP,
                maxQ,
                minP,
                minQ,
                null,
                baseVoltageId
            );
            writer.writeEquivalentInjection(equivalentInjection);
            exported.add(equivalentInjectionId);
        }
        String equivalentInjectionTerminalId = context.getNamingStrategy().getCgmesIdFromProperty(boundaryLine, PROPERTY_EQUIVALENT_INJECTION_TERMINAL);
        // check if the equivalent injection terminal has already been written (if several boundary lines linked to same X-node)
        if (equivalentInjectionTerminalId != null && !exported.contains(equivalentInjectionTerminalId)) {
            CgmesRecords.TerminalEq terminal = new CgmesRecords.TerminalEq(equivalentInjectionTerminalId, 1, equivalentInjectionId, connectivityNodeId);
            writer.writeTerminal(terminal);
            exported.add(equivalentInjectionTerminalId);
        }
    }

    private String writeBoundaryLinesConnectivity(List<BoundaryLine> boundaryLineList, String baseVoltageId) throws XMLStreamException {
        String connectivityNodeId = null;
        if (!context.isCim16BusBranchExport()) {
            connectivityNodeId = writeBoundaryLinesConnectivityNode(boundaryLineList, baseVoltageId);
        } else {
            writeBoundaryLinesFictitiousContainer(boundaryLineList, baseVoltageId);
        }

        for (BoundaryLine boundaryLine : boundaryLineList) {
            String terminalId = CgmesExportUtil.getBoundaryLineBoundaryTerminalId(boundaryLine, context);
            String boundaryLineId = context.getNamingStrategy().getCgmesId(boundaryLine);
            CgmesRecords.TerminalEq terminal = new CgmesRecords.TerminalEq(terminalId, 2, boundaryLineId, connectivityNodeId);
            writer.writeTerminal(terminal);
        }
        return connectivityNodeId;
    }

    private String writeBoundaryLinesConnectivityNode(List<BoundaryLine> boundaryLineList, String baseVoltageId) throws XMLStreamException {

        Set<String> connectevityNodeIdSet = boundaryLineList.stream()
                .map(this::obtainConnectivityNodeId)
                .flatMap(Optional::stream)
                .collect(Collectors.toSet());

        String connectivityNodeId;
        if (connectevityNodeIdSet.size() > 1) { // Only in paired boundaryLines
            throw new PowsyblException("Paired boundaryLines with different connectivityNode on the boundarySide. ParingKey: " + boundaryLineList.getFirst().getPairingKey());
        } else if (connectevityNodeIdSet.size() == 1) {
            connectivityNodeId = connectevityNodeIdSet.iterator().next();
        } else {
            // If no information about original boundary has been preserved in the IIDM model,
            // we first try to find the ConnectivityNodeId in the reference data provider, and as a last option,
            // we create a new ConnectivityNode in a fictitious Substation and VoltageLevel.

            Optional<String> optionalConnectivityNodeId = findConnectivityNodeId(boundaryLineList.getFirst().getPairingKey());
            connectivityNodeId = optionalConnectivityNodeId.isPresent() ? optionalConnectivityNodeId.get() : createNewConnectivityNode(boundaryLineList, baseVoltageId);
        }
        return connectivityNodeId;
    }

    private Optional<String> findConnectivityNodeId(String pairingKey) {
        ReferenceDataProvider referenceDataProvider = context.getReferenceDataProvider();
        if (pairingKey == null || referenceDataProvider == null) {
            return Optional.empty();
        }
        PropertyBags boundaryNodes = referenceDataProvider.getBoundaryNodes();
        if (boundaryNodes == null) {
            return Optional.empty();
        }
        return boundaryNodes.stream()
                .filter(propertyBag -> pairingKey.equals(propertyBag.getId("name")))
                .map(propertyBag1 -> propertyBag1.getId("ConnectivityNode"))
                .filter(Objects::nonNull)
                .findFirst();
    }

    private String createNewConnectivityNode(List<BoundaryLine> boundaryLineList, String baseVoltageId) throws XMLStreamException {
        if (LOG.isInfoEnabled()) {
            LOG.info("Boundary line(s) not connected to a connectivity node in boundaries files: a fictitious substation and voltage level are created: {}", boundaryLinesId(boundaryLineList));
        }
        BoundaryLine boundaryLine = boundaryLineList.stream().min(Comparator.comparing(Identifiable::getId)).orElseThrow();
        String connectivityNodeId = context.getNamingStrategy().getCgmesId(refTyped(boundaryLine), CONNECTIVITY_NODE);

        String connectivityNodeContainerId = createFictitiousContainerFor(boundaryLineList, baseVoltageId);

        CgmesRecords.ConnectivityNodeEq node = new CgmesRecords.ConnectivityNodeEq(
            connectivityNodeId,
            boundaryLine.getNameOrId() + "_NODE",
            connectivityNodeContainerId
        );
        writer.writeConnectivityNode(node);

        return connectivityNodeId;
    }

    private Optional<String> obtainConnectivityNodeId(BoundaryLine boundaryLine) {
        return boundaryLine.hasProperty(PROPERTY_CONNECTIVITY_NODE_BOUNDARY)
                ? Optional.of(context.getNamingStrategy().getCgmesIdFromProperty(boundaryLine, PROPERTY_CONNECTIVITY_NODE_BOUNDARY))
                : Optional.empty();
    }

    private void writeBoundaryLinesFictitiousContainer(List<BoundaryLine> boundaryLineList, String baseVoltageId) throws XMLStreamException {

        Set<String> topologicalNodeIdSet = boundaryLineList.stream()
                .map(this::obtainTopologicalNodeId)
                .flatMap(Optional::stream)
                .collect(Collectors.toSet());

        if (topologicalNodeIdSet.size() > 1) { // Only in paired boundaryLines
            throw new PowsyblException("Paired boundaryLines with different topologicalNode on the boundarySide. ParingKey: " + boundaryLineList.getFirst().getPairingKey());
        } else if (topologicalNodeIdSet.isEmpty()) {
            // Also create a container if we will have to create a Topological Node for the boundary
            if (LOG.isInfoEnabled()) {
                LOG.info("Boundary line(s) not connected to a topology node in boundaries files: a fictitious substation and voltage level are created: {}", boundaryLinesId(boundaryLineList));
            }
            createFictitiousContainerFor(boundaryLineList, baseVoltageId);
        }
    }

    private Optional<String> obtainTopologicalNodeId(BoundaryLine boundaryLine) {
        return boundaryLine.hasProperty(PROPERTY_TOPOLOGICAL_NODE_BOUNDARY)
                ? Optional.of(boundaryLine.getProperty(PROPERTY_TOPOLOGICAL_NODE_BOUNDARY))
                : Optional.empty();
    }

    private String createFictitiousContainerFor(List<BoundaryLine> boundaryLineList, String baseVoltageId) throws XMLStreamException {
        BoundaryLine boundaryLine = boundaryLineList.stream().min(Comparator.comparing(Identifiable::getId)).orElseThrow();
        String substationId = writeFictitiousSubstationFor(boundaryLine);
        String containerId = writeFictitiousVoltageLevelFor(boundaryLine, substationId, baseVoltageId);
        boundaryLineList.forEach(bl -> context.setFictitiousContainerFor(bl, containerId));
        return containerId;
    }

    private String boundaryLinesId(List<BoundaryLine> boundaryLineList) {
        List<String> strings = new ArrayList<>();
        boundaryLineList.forEach(boundaryLine -> strings.add(boundaryLine.getId()));
        String string = String.join(", ", strings);
        return !boundaryLineList.isEmpty() && boundaryLineList.getFirst().getPairingKey() != null
                ? string + " linked to X-node " + boundaryLineList.getFirst().getPairingKey() : string;
    }

    private String writeFictitiousSubstationFor(Identifiable<?> identifiable) throws XMLStreamException {
        // New Substation
        // We avoid using only the name of the identifiable for the names of fictitious region and subregion
        // Because regions and subregions with the same name are merged
        // For names we put "fict" as a prefix instead of a suffix to avoid it being lost because name length limitations
        String baseName = identifiable.getNameOrId();
        String geographicalRegionId = context.getNamingStrategy().getCgmesId(refTyped(identifiable), FICTITIOUS, GEOGRAPHICAL_REGION);
        CgmesRecords.GeographicalRegionEq region = new CgmesRecords.GeographicalRegionEq(geographicalRegionId, "fictGR_" + baseName);
        writer.writeGeographicalRegion(region);
        String subGeographicalRegionId = context.getNamingStrategy().getCgmesId(refTyped(identifiable), FICTITIOUS, SUB_GEOGRAPHICAL_REGION);
        CgmesRecords.SubGeographicalRegionEq subRegion = new CgmesRecords.SubGeographicalRegionEq(
            subGeographicalRegionId,
            "fictSGR_" + baseName,
            geographicalRegionId
        );
        writer.writeSubGeographicalRegion(subRegion);
        String substationId = context.getNamingStrategy().getCgmesId(refTyped(identifiable), FICTITIOUS, SUBSTATION);
        CgmesRecords.SubstationEq substationEq = new CgmesRecords.SubstationEq(substationId, "fictS_" + baseName, subGeographicalRegionId);
        writer.writeSubstation(substationEq);
        return substationId;
    }

    private String writeFictitiousVoltageLevelFor(Identifiable<?> identifiable, String substationId, String baseVoltageId) throws XMLStreamException {
        // New VoltageLevel
        String voltageLevelId = context.getNamingStrategy().getCgmesId(refTyped(identifiable), FICTITIOUS, VOLTAGE_LEVEL);
        String voltageLevelName = identifiable.getNameOrId() + "_VL";
        CgmesRecords.VoltageLevelEq voltageLevel = new CgmesRecords.VoltageLevelEq(voltageLevelId, voltageLevelName, Double.NaN, Double.NaN, substationId, baseVoltageId);
        writer.writeVoltageLevel(voltageLevel);
        return voltageLevelId;
    }

    private void writeBranchLimits(Branch<?> branch, String terminalId1, String terminalId2) throws XMLStreamException {
        for (OperationalLimitsGroup limitsGroup : exportedLimitsGroups(branch, TwoSides.ONE, context)) {
            writeLimitsGroup(limitsGroup, terminalId1);
        }
        for (OperationalLimitsGroup limitsGroup : exportedLimitsGroups(branch, TwoSides.TWO, context)) {
            writeLimitsGroup(limitsGroup, terminalId2);
        }
    }

    private void writeFlowsLimits(FlowsLimitsHolder holder, String terminalId) throws XMLStreamException {
        for (OperationalLimitsGroup limitsGroup : exportedLimitsGroups(holder, context)) {
            writeLimitsGroup(limitsGroup, terminalId);
        }
    }

    private static Collection<OperationalLimitsGroup> exportedLimitsGroups(Branch<?> branch, TwoSides side, CgmesExportContext context) {
        Collection<OperationalLimitsGroup> allLimitsGroups = side == TwoSides.ONE ? branch.getOperationalLimitsGroups1() : branch.getOperationalLimitsGroups2();
        return context.isExportAllLimitsGroup() ? allLimitsGroups : branch.getAllSelectedOperationalLimitsGroups(side);
    }

    private static Collection<OperationalLimitsGroup> exportedLimitsGroups(FlowsLimitsHolder holder, CgmesExportContext context) {
        return context.isExportAllLimitsGroup() ? holder.getOperationalLimitsGroups() : holder.getAllSelectedOperationalLimitsGroups();
    }

    private void writeLimitsGroup(OperationalLimitsGroup limitsGroup, String terminalId) throws XMLStreamException {
        if (limitsGroup.getCurrentLimits().isEmpty() && context.isCim16BusBranchExport()) {
            // In CIM16, ActivePowerLimit and ApparentPowerLimit are part of EquipmentOperation profile
            return;
        }

        // Write the OperationalLimitSet
        String operationalLimitSetId = operationalLimitSetId(limitsGroup, terminalId, context);
        String operationalLimitSetName;
        if (limitsGroup.hasProperty(PROPERTY_OPERATIONAL_LIMIT_SET_NAME)) {
            operationalLimitSetName = limitsGroup.getProperty(PROPERTY_OPERATIONAL_LIMIT_SET_NAME);
        } else {
            operationalLimitSetName = limitsGroup.getId();
        }
        CgmesRecords.OperationalLimitSetEq operationalLimitSet = new CgmesRecords.OperationalLimitSetEq(
            operationalLimitSetId,
            operationalLimitSetName,
            terminalId
        );
        writer.writeOperationalLimitSet(operationalLimitSet);

        // Write the OperationalLimit objects
        Optional<ActivePowerLimits> activePowerLimits = limitsGroup.getActivePowerLimits();
        if (activePowerLimits.isPresent()) {
            writeLoadingLimits(activePowerLimits.get(), operationalLimitSetId);
        }
        Optional<ApparentPowerLimits> apparentPowerLimits = limitsGroup.getApparentPowerLimits();
        if (apparentPowerLimits.isPresent()) {
            writeLoadingLimits(apparentPowerLimits.get(), operationalLimitSetId);
        }
        Optional<CurrentLimits> currentLimits = limitsGroup.getCurrentLimits();
        if (currentLimits.isPresent()) {
            writeLoadingLimits(currentLimits.get(), operationalLimitSetId);
        }
    }

    private void writeLoadingLimits(LoadingLimits limits, String operationalLimitSetId) throws XMLStreamException {
        if (!isExportedLoadingLimits(limits, context)) {
            // In CIM16, ActivePowerLimit and ApparentPowerLimit are part of EquipmentOperation profile
            return;
        }

        for (OperationalLimitWithType operationalLimit : operationalLimits(loadingLimitClassName(limits), limits.getPermanentLimit(),
                limits.getTemporaryLimits(), operationalLimitSetId, network, context)) {
            // Write the limit type (if not already written)
            if (exportedLimitTypes.add(operationalLimit.type().rdfId())) {
                writer.writeOperationalLimitType(operationalLimit.type());
            }
            writer.writeOperationalLimit(operationalLimit.limit());
        }
    }

    private static boolean isExportedLoadingLimits(LoadingLimits limits, CgmesExportContext context) {
        return limits instanceof CurrentLimits || !context.isCim16BusBranchExport();
    }

    private static String operationalLimitSetId(OperationalLimitsGroup limitsGroup, String terminalId, CgmesExportContext context) {
        String operationalLimitSetId;
        if (limitsGroup.hasProperty(PROPERTY_OPERATIONAL_LIMIT_SET_RDFID)) {
            operationalLimitSetId = limitsGroup.getProperty(PROPERTY_OPERATIONAL_LIMIT_SET_RDFID);
        } else {
            operationalLimitSetId = context.getNamingStrategy().getCgmesId(ref(terminalId), ref(limitsGroup.getId()), OPERATIONAL_LIMIT_SET);
        }
        return operationalLimitSetId;
    }

    /**
     * A limit value and its limit type.
     */
    record OperationalLimitWithType(CgmesRecords.OperationalLimitTypeEq type, CgmesRecords.OperationalLimitEq limit) {
    }

    /**
     * The limit values of a loading limits object, with their types: first the permanent limit, then the temporary limits.
     */
    static List<OperationalLimitWithType> operationalLimits(String className, double permanentLimit, Collection<LoadingLimits.TemporaryLimit> temporaryLimits,
                                                            String operationalLimitSetId, Network network, CgmesExportContext context) {
        return operationalLimits(className, permanentLimit, temporaryLimits, LoadingLimits.TemporaryLimit::getValue, operationalLimitSetId, network, context);
    }

    /**
     * The limit values of a loading limits object, with their types. The given function gives the value of each temporary limit.
     */
    private static List<OperationalLimitWithType> operationalLimits(String className, double permanentLimit, Collection<LoadingLimits.TemporaryLimit> temporaryLimits,
                                                                    ToDoubleFunction<LoadingLimits.TemporaryLimit> temporaryLimitValue,
                                                                    String operationalLimitSetId, Network network, CgmesExportContext context) {
        List<OperationalLimitWithType> operationalLimits = new ArrayList<>();

        // The permanent limit and its type
        String operationalLimitTypeId = context.getNamingStrategy().getCgmesId(PATL, OPERATIONAL_LIMIT_TYPE, ref(network));
        CgmesRecords.OperationalLimitTypeEq operationalLimitType = new CgmesRecords.OperationalLimitTypeEq(
            operationalLimitTypeId,
            "PATL",
            0,
            true,
            "patl");
        String operationalLimitId = context.getNamingStrategy().getCgmesId(ref(operationalLimitSetId), ref(className), PATL, OPERATIONAL_LIMIT_VALUE);
        CgmesRecords.OperationalLimitEq operationalLimit = new CgmesRecords.OperationalLimitEq(
            className,
            operationalLimitId,
            "PATL",
            permanentLimit,
            operationalLimitTypeId,
            operationalLimitSetId
        );
        operationalLimits.add(new OperationalLimitWithType(operationalLimitType, operationalLimit));

        for (LoadingLimits.TemporaryLimit temporaryLimit : temporaryLimits) {
            int acceptableDuration = temporaryLimit.getAcceptableDuration();

            // The temporary limit type
            operationalLimitTypeId = context.getNamingStrategy().getCgmesId(TATL, ref(acceptableDuration), OPERATIONAL_LIMIT_TYPE, ref(network));
            CgmesRecords.OperationalLimitTypeEq temporaryLimitType = new CgmesRecords.OperationalLimitTypeEq(
                operationalLimitTypeId,
                "TATL " + temporaryLimit.getAcceptableDuration(),
                temporaryLimit.getAcceptableDuration(),
                false,
                "tatl");

            // The temporary limit
            operationalLimitId = context.getNamingStrategy().getCgmesId(ref(operationalLimitSetId), ref(className), TATL, ref(acceptableDuration), OPERATIONAL_LIMIT_VALUE);
            String temporaryLimitName = temporaryLimit.getName().isEmpty() ?
                "TATL " + temporaryLimit.getAcceptableDuration() : // If the temporary limit name is empty, write TATL and the acceptable duration
                temporaryLimit.getName();
            CgmesRecords.OperationalLimitEq temporaryOperationalLimit = new CgmesRecords.OperationalLimitEq(
                className,
                operationalLimitId,
                temporaryLimitName,
                temporaryLimitValue.applyAsDouble(temporaryLimit),
                operationalLimitTypeId,
                operationalLimitSetId
            );
            operationalLimits.add(new OperationalLimitWithType(temporaryLimitType, temporaryOperationalLimit));
        }
        return operationalLimits;
    }

    /**
     * Export the EQ objects that an EQ difference can change, for the given identifiables, with the values of the EQ export:
     * <ul>
     *     <li>a line or a boundary line gives its ACLineSegment, and a tie line the ACLineSegment objects of its boundary lines;</li>
     *     <li>a two or three windings transformer gives its PowerTransformerEnd objects;</li>
     *     <li>these identifiables also give the limit values of their exported limits groups, with the limit types;</li>
     *     <li>a voltage level gives its VoltageLevel.</li>
     * </ul>
     * The other identifiables give no object. An object that several identifiables give is sent once.
     */
    public static void exportObjects(Network network, Collection<? extends Identifiable<?>> identifiables, CgmesObjectSink sink,
                                     CgmesExportContext context) throws XMLStreamException {
        exportObjects(network, identifiables, sink, context, EqOldValues.NONE);
    }

    /**
     * Export the EQ objects that an EQ difference can change, with the values of the network before a set of recorded changes.
     * With {@link EqOldValues#NONE}, the objects are the objects of {@link #exportObjects(Network, Collection, CgmesObjectSink, CgmesExportContext)}.
     *
     * @throws SshOldValues.UnknownOldValueException if an old value is unknown
     */
    static void exportObjects(Network network, Collection<? extends Identifiable<?>> identifiables, CgmesObjectSink sink,
                              CgmesExportContext context, EqOldValues oldValues) throws XMLStreamException {
        DeferredCgmesObjectSink deferredSink = new DeferredCgmesObjectSink();
        for (Identifiable<?> identifiable : identifiables) {
            exportObjects(network, identifiable, deferredSink, context, oldValues);
        }
        deferredSink.sendAll(sink);
    }

    private static void exportObjects(Network network, Identifiable<?> identifiable, CgmesObjectSink sink, CgmesExportContext context,
                                      EqOldValues oldValues) throws XMLStreamException {
        oldValues.checkLimits(identifiable);
        switch (identifiable) {
            case Line line -> {
                sink.accept(acLineSegment(line, context, oldValues).normalize(context));
                exportLimits(network, new LimitsHolder(line, "limits1", exportedLimitsGroups(line, TwoSides.ONE, context), getTerminalId(line.getTerminal1(), context)), sink, context, oldValues);
                exportLimits(network, new LimitsHolder(line, "limits2", exportedLimitsGroups(line, TwoSides.TWO, context), getTerminalId(line.getTerminal2(), context)), sink, context, oldValues);
            }
            case TieLine tieLine -> {
                exportObjects(network, tieLine.getBoundaryLine1(), sink, context, oldValues);
                exportObjects(network, tieLine.getBoundaryLine2(), sink, context, oldValues);
            }
            case BoundaryLine boundaryLine -> {
                sink.accept(acLineSegment(boundaryLine, context, oldValues).normalize(context));
                exportLimits(network, new LimitsHolder(boundaryLine, "limits", exportedLimitsGroups(boundaryLine, context),
                    getTerminalId(boundaryLine.getTerminal(), context)), sink, context, oldValues);
            }
            case TwoWindingsTransformer twt -> {
                for (CgmesRecords.PowerTransformerEndEq end : powerTransformerEnds(twt, context, oldValues)) {
                    sink.accept(end.normalize(context));
                }
                exportLimits(network, new LimitsHolder(twt, "limits1", exportedLimitsGroups(twt, TwoSides.ONE, context), getTerminalId(twt.getTerminal1(), context)), sink, context, oldValues);
                exportLimits(network, new LimitsHolder(twt, "limits2", exportedLimitsGroups(twt, TwoSides.TWO, context), getTerminalId(twt.getTerminal2(), context)), sink, context, oldValues);
            }
            case ThreeWindingsTransformer twt -> {
                EndNumberAssignerForThreeWindingsTransformer endNumberAssigner = new EndNumberAssignerForThreeWindingsTransformer(twt, context.exportTransformersWithHighestVoltageAtEnd1());
                exportLeg(network, twt.getLeg1(), endNumberAssigner.getEndNumberForLeg1(), sink, context, oldValues);
                exportLeg(network, twt.getLeg2(), endNumberAssigner.getEndNumberForLeg2(), sink, context, oldValues);
                exportLeg(network, twt.getLeg3(), endNumberAssigner.getEndNumberForLeg3(), sink, context, oldValues);
            }
            // The VoltageLevel object has no substation and no base voltage
            case VoltageLevel voltageLevel -> sink.accept(voltageLevel(voltageLevel, null, null, context, oldValues).normalize(context));
            default -> {
                // An EQ difference changes no EQ object of the other identifiables
            }
        }
    }

    private static void exportLeg(Network network, ThreeWindingsTransformer.Leg leg, int endNumber, CgmesObjectSink sink,
                                  CgmesExportContext context, EqOldValues oldValues) throws XMLStreamException {
        CgmesRecords.PowerTransformerEndEq end = powerTransformerEnd(leg, endNumber, context, oldValues);
        sink.accept(end.normalize(context));
        exportLimits(network, new LimitsHolder(leg.getTransformer(), "limits" + leg.getSide().getNum(), exportedLimitsGroups(leg, context), end.terminal()),
            sink, context, oldValues);
    }

    // The exported limits groups of a side or a leg, with the identifiable and the attribute of their events
    private record LimitsHolder(Identifiable<?> identifiable, String limitsAttribute, Collection<OperationalLimitsGroup> limitsGroups, String terminalId) {
    }

    private static void exportLimits(Network network, LimitsHolder holder, CgmesObjectSink sink, CgmesExportContext context,
                                     EqOldValues oldValues) throws XMLStreamException {
        for (OperationalLimitsGroup limitsGroup : holder.limitsGroups()) {
            String operationalLimitSetId = operationalLimitSetId(limitsGroup, holder.terminalId(), context);
            for (LimitType limitType : List.of(LimitType.ACTIVE_POWER, LimitType.APPARENT_POWER, LimitType.CURRENT)) {
                String limitsAttribute = holder.limitsAttribute() + "_" + limitType;
                Optional<LoadingLimits> limits = oldValues.getLimits(holder.identifiable(), limitsAttribute, limitsGroup.getId(),
                    limitsGroup.getLoadingLimits(limitType).map(LoadingLimits.class::cast));
                if (limits.isPresent() && isExportedLoadingLimits(limits.get(), context)) {
                    double permanentLimit = oldValues.getPermanentLimit(holder.identifiable(), limitsAttribute, limitsGroup.getId(), limits.get().getPermanentLimit());
                    ToDoubleFunction<LoadingLimits.TemporaryLimit> temporaryLimitValue = temporaryLimit -> oldValues.getTemporaryLimitValue(holder.identifiable(),
                        limitsAttribute, limitsGroup.getId(), temporaryLimit.getAcceptableDuration(), temporaryLimit.getValue());
                    for (OperationalLimitWithType operationalLimit : operationalLimits(loadingLimitClassName(limits.get()), permanentLimit,
                            limits.get().getTemporaryLimits(), temporaryLimitValue, operationalLimitSetId, network, context)) {
                        sink.accept(operationalLimit.type().normalize(context));
                        sink.accept(operationalLimit.limit().normalize(context));
                    }
                }
            }
        }
    }

    /**
     * The identifiables of {@link #exportObjects} by the id of the transformer ends, the limit values and the limit types that they give.
     * A limit type has all the identifiables that give a limit value of this type.
     */
    public static Map<String, Set<Identifiable<?>>> identifiablesByEqObjectId(Network network, CgmesExportContext context) {
        Map<String, Set<Identifiable<?>>> identifiables = new HashMap<>();
        for (Line line : network.getLines()) {
            addLimits(identifiables, network, line, exportedLimitsGroups(line, TwoSides.ONE, context), getTerminalId(line.getTerminal1(), context), context);
            addLimits(identifiables, network, line, exportedLimitsGroups(line, TwoSides.TWO, context), getTerminalId(line.getTerminal2(), context), context);
        }
        for (BoundaryLine boundaryLine : network.getBoundaryLines(BoundaryLineFilter.ALL)) {
            addLimits(identifiables, network, boundaryLine, exportedLimitsGroups(boundaryLine, context), getTerminalId(boundaryLine.getTerminal(), context), context);
        }
        for (TwoWindingsTransformer twt : network.getTwoWindingsTransformers()) {
            add(identifiables, context.getNamingStrategy().getCgmesIdFromAlias(twt, ALIAS_TRANSFORMER_END1), twt);
            add(identifiables, context.getNamingStrategy().getCgmesIdFromAlias(twt, ALIAS_TRANSFORMER_END2), twt);
            addLimits(identifiables, network, twt, exportedLimitsGroups(twt, TwoSides.ONE, context), getTerminalId(twt.getTerminal1(), context), context);
            addLimits(identifiables, network, twt, exportedLimitsGroups(twt, TwoSides.TWO, context), getTerminalId(twt.getTerminal2(), context), context);
        }
        for (ThreeWindingsTransformer twt : network.getThreeWindingsTransformers()) {
            for (ThreeWindingsTransformer.Leg leg : List.of(twt.getLeg1(), twt.getLeg2(), twt.getLeg3())) {
                String legNumber = String.valueOf(leg.getSide().getNum());
                add(identifiables, context.getNamingStrategy().getCgmesIdFromAlias(twt, CgmesExportUtil.getTransformerEndAliasType(legNumber)), twt);
                addLimits(identifiables, network, twt, exportedLimitsGroups(leg, context), getTerminalId(leg.getTerminal(), context), context);
            }
        }
        return identifiables;
    }

    private static void addLimits(Map<String, Set<Identifiable<?>>> identifiables, Network network, Identifiable<?> identifiable,
                                  Collection<OperationalLimitsGroup> limitsGroups, String terminalId, CgmesExportContext context) {
        for (OperationalLimitsGroup limitsGroup : limitsGroups) {
            String operationalLimitSetId = operationalLimitSetId(limitsGroup, terminalId, context);
            for (LimitType limitType : List.of(LimitType.ACTIVE_POWER, LimitType.APPARENT_POWER, LimitType.CURRENT)) {
                Optional<LoadingLimits> limits = limitsGroup.getLoadingLimits(limitType).map(LoadingLimits.class::cast);
                if (limits.isPresent() && isExportedLoadingLimits(limits.get(), context)) {
                    for (OperationalLimitWithType operationalLimit : operationalLimits(loadingLimitClassName(limits.get()), limits.get().getPermanentLimit(),
                            limits.get().getTemporaryLimits(), operationalLimitSetId, network, context)) {
                        add(identifiables, operationalLimit.limit().rdfId(), identifiable);
                        add(identifiables, operationalLimit.type().rdfId(), identifiable);
                    }
                }
            }
        }
    }

    private static void add(Map<String, Set<Identifiable<?>>> identifiables, String id, Identifiable<?> identifiable) {
        identifiables.computeIfAbsent(id, k -> new LinkedHashSet<>()).add(identifiable);
    }

    private void writeHvdcLines() throws XMLStreamException {
        NamingStrategy namingStrategy = context.getNamingStrategy();
        for (HvdcLine line : network.getHvdcLines()) {
            String lineId = context.getNamingStrategy().getCgmesId(line);
            String converter1Id = namingStrategy.getCgmesId(line.getConverterStation1());
            String converter2Id = namingStrategy.getCgmesId(line.getConverterStation2());
            String substation1Id = namingStrategy.getCgmesId(line.getConverterStation1().getTerminal().getVoltageLevel().getNullableSubstation());
            String substation2Id = namingStrategy.getCgmesId(line.getConverterStation2().getTerminal().getVoltageLevel().getNullableSubstation());

            // There are basically 4 DCNode:
            // - DCNode 1 is connected to the DCLineSegment side 1.
            // - DCNode 2 is connected to the DCLineSegment side 2.
            // - DCNode 1G is connected to a DCGround inside DCConverterUnit 1.
            // - DCNode 2G is connected to a DCGround inside DCConverterUnit 2.
            String dcConverterUnit1 = getDcConverterUnitId(line, 1, context);
            writeDCConverterUnit(dcConverterUnit1, line.getNameOrId() + "_1", CgmesNames.MONOPOLAR_GROUND_RETURN, substation1Id);
            String dcNode1 = context.getNamingStrategy().getCgmesId(refTyped(line), DCNODE, ref(1));
            writeDCNode(dcNode1, line.getNameOrId() + "_1", dcConverterUnit1);
            String dcNode1G = context.getNamingStrategy().getCgmesId(refTyped(line), DCNODE, ref("1G"));
            writeDCNode(dcNode1G, line.getNameOrId() + "_1G", dcConverterUnit1);

            String dcConverterUnit2 = getDcConverterUnitId(line, 2, context);
            writeDCConverterUnit(dcConverterUnit2, line.getNameOrId() + "_2", CgmesNames.MONOPOLAR_GROUND_RETURN, substation2Id);
            String dcNode2 = context.getNamingStrategy().getCgmesId(refTyped(line), DCNODE, ref(2));
            writeDCNode(dcNode2, line.getNameOrId() + "_2", dcConverterUnit2);
            String dcNode2G = context.getNamingStrategy().getCgmesId(refTyped(line), DCNODE, ref("2G"));
            writeDCNode(dcNode2G, line.getNameOrId() + "_2G", dcConverterUnit2);

            String ground1Id = context.getNamingStrategy().getCgmesId(refTyped(line), DC_GROUND, ref("1G"));
            writeDCGround(ground1Id, line.getNameOrId() + "_1G");

            String ground2Id = context.getNamingStrategy().getCgmesId(refTyped(line), DC_GROUND, ref("2G"));
            writeDCGround(ground2Id, line.getNameOrId() + "_2G");

            String dcTerminal1 = context.getNamingStrategy().getCgmesIdFromAlias(line, ALIAS_DC_TERMINAL1);
            writeDcTerminal(CgmesNames.DC_TERMINAL, dcTerminal1, line.getNameOrId() + " 1", lineId, dcNode1, 1);
            String dcTerminal1G = context.getNamingStrategy().getCgmesId(refTyped(line), DC_TERMINAL, ref("1G"));
            writeDcTerminal(CgmesNames.DC_TERMINAL, dcTerminal1G, line.getNameOrId() + " 1G", ground1Id, dcNode1G, 1);

            String dcTerminal2 = context.getNamingStrategy().getCgmesIdFromAlias(line, ALIAS_DC_TERMINAL2);
            writeDcTerminal(CgmesNames.DC_TERMINAL, dcTerminal2, line.getNameOrId() + " 2", lineId, dcNode2, 2);
            String dcTerminal2G = context.getNamingStrategy().getCgmesId(refTyped(line), DC_TERMINAL, ref("2G"));
            writeDcTerminal(CgmesNames.DC_TERMINAL, dcTerminal2G, line.getNameOrId() + " 2G", ground2Id, dcNode2G, 1);

            HvdcConverterStation<?> converter = line.getConverterStation1();
            String capabilityCurveId1 = writeVsCapabilityCurve(converter);
            String acdcConverterDcTerminal1 = context.getNamingStrategy().getCgmesIdFromAlias(converter, ALIAS_DC_TERMINAL1);
            writeDcTerminal(CgmesNames.ACDC_CONVERTER_DC_TERMINAL, acdcConverterDcTerminal1, converter.getNameOrId() + " 2", converter1Id, dcNode1, 2);
            String acdcConverterDcTerminal1G = context.getNamingStrategy().getCgmesIdFromAlias(converter, ALIAS_DC_TERMINAL2);
            writeDcTerminal(CgmesNames.ACDC_CONVERTER_DC_TERMINAL, acdcConverterDcTerminal1G, converter.getNameOrId() + " 3", converter1Id, dcNode1G, 3);

            converter = line.getConverterStation2();
            String capabilityCurveId2 = writeVsCapabilityCurve(converter);
            String acdcConverterDcTerminal2 = context.getNamingStrategy().getCgmesIdFromAlias(converter, ALIAS_DC_TERMINAL1);
            writeDcTerminal(CgmesNames.ACDC_CONVERTER_DC_TERMINAL, acdcConverterDcTerminal2, converter.getNameOrId() + " 2", converter2Id, dcNode2, 2);
            String acdcConverterDcTerminal2G = context.getNamingStrategy().getCgmesIdFromAlias(converter, ALIAS_DC_TERMINAL2);
            writeDcTerminal(CgmesNames.ACDC_CONVERTER_DC_TERMINAL, acdcConverterDcTerminal2G, converter.getNameOrId() + " 3", converter2Id, dcNode2G, 3);

            CgmesRecords.DCLineSegmentEq dcLineSegment = new CgmesRecords.DCLineSegmentEq(lineId, line.getNameOrId(), line.getR());
            writer.writeDCLineSegment(dcLineSegment);
            writeHvdcConverterStation(line.getConverterStation1(), line.getNominalV(), dcConverterUnit1, capabilityCurveId1);
            writeHvdcConverterStation(line.getConverterStation2(), line.getNominalV(), dcConverterUnit2, capabilityCurveId2);
        }
    }

    private String writeVsCapabilityCurve(Identifiable<?> identifiable) throws XMLStreamException {
        if (!(identifiable instanceof ReactiveLimitsHolder limitsHolder)) {
            return null;
        }
        ReactiveLimits reactiveLimits = limitsHolder.getReactiveLimits();
        if (reactiveLimits == null) {
            return null;
        }
        String reactiveLimitsId = context.getNamingStrategy().getCgmesId(refTyped(identifiable), REACTIVE_CAPABILITY_CURVE);
        switch (reactiveLimits.getKind()) {
            case CURVE -> {
                ReactiveCapabilityCurve curve = limitsHolder.getReactiveLimits(ReactiveCapabilityCurve.class);
                int pointIndex = 0;
                for (ReactiveCapabilityCurve.Point point : curve.getPoints()) {
                    String pointId = context.getNamingStrategy().getCgmesId(refTyped(identifiable), ref(pointIndex), REACTIVE_CAPABIILITY_CURVE_POINT);
                    CgmesRecords.CurveDataEq curveData = new CgmesRecords.CurveDataEq(
                        pointId,
                        point.getP(),
                        point.getMinQ(),
                        point.getMaxQ(),
                        reactiveLimitsId
                    );
                    writer.writeCurveData(curveData);
                    pointIndex++;
                }
                String reactiveCapabilityCurveName = "RCC_" + identifiable.getNameOrId();
                CgmesRecords.CurveEq reactiveCapabilityCurve = new CgmesRecords.CurveEq(
                    reactiveLimitsHolderClassName(limitsHolder),
                    reactiveLimitsId,
                    reactiveCapabilityCurveName
                );
                writer.writeCurve(reactiveCapabilityCurve);
            }
            case MIN_MAX ->
                //Do not have to export anything
                reactiveLimitsId = null;
            default ->
                    throw new PowsyblException("Unexpected type of ReactiveLimits on the VsConverter " + identifiable.getNameOrId());
        }
        return reactiveLimitsId;
    }

    private void writeDCConverterUnit(String id, String dcConverterUnitName, String operationMode, String substationId) throws XMLStreamException {
        CgmesRecords.DCConverterUnitEq dcConverterUnit = new CgmesRecords.DCConverterUnitEq(id, dcConverterUnitName, operationMode, substationId);
        writer.writeDCConverterUnit(dcConverterUnit);
    }

    private void writeHvdcConverterStation(HvdcConverterStation<?> converterStation, double ratedUdc, String dcEquipmentContainerId,
                                                  String capabilityCurveId) throws XMLStreamException {
        String pccTerminal = getConverterStationPccTerminal(converterStation);
        String className = converterClassName(converterStation);
        CgmesRecords.AcDcConverterEq acDcConverter = new CgmesRecords.AcDcConverterEq(
            className,
            context.getNamingStrategy().getCgmesId(converterStation),
            converterStation.getNameOrId(),
            ratedUdc,
            0.0,
            0.0,
            0.0,
            capabilityCurveId,
            pccTerminal,
            dcEquipmentContainerId
        );
        writer.writeAcDcConverter(acDcConverter);
    }

    private String getConverterStationPccTerminal(HvdcConverterStation<?> converterStation) {
        if (converterStation instanceof VscConverterStation vsc && vsc.getRegulatingTerminal() != vsc.getTerminal()) {
            return getTerminalId(vsc.getRegulatingTerminal(), context);
        }
        return null;
    }

    private void writeDCNode(String id, String dcNodeName, String dcEquipmentContainerId) throws XMLStreamException {
        CgmesRecords.DCNodeEq dcNode = new CgmesRecords.DCNodeEq(id, dcNodeName, dcEquipmentContainerId);
        writer.writeDCNode(dcNode);
    }

    private void writeDCGround(String id, String dcGroundName) throws XMLStreamException {
        CgmesRecords.DCGroundEq dcGround = new CgmesRecords.DCGroundEq(id, dcGroundName, 0.0);
        writer.writeDCGround(dcGround);
    }

    private void writeDcTerminal(DcTerminal dcTerminal) throws XMLStreamException {
        int sequenceNumber = CgmesExportUtil.getDcTerminalSequenceNumber(dcTerminal);
        writeDcTerminal(dcTerminal.getDcConnectable(), dcTerminal.getDcNode(), sequenceNumber);
    }

    private void writeDcTerminal(Identifiable<?> dcIdentifiable, DcNode dcNode, int sequenceNumber) throws XMLStreamException {
        String dcIdentifiableId = context.getNamingStrategy().getCgmesId(dcIdentifiable);
        String dcNodeId = null;
        if (!context.isBusBranchExport()) {
            // node-breaker export
            dcNodeId = context.getNamingStrategy().getCgmesId(dcNode);
        } else if (!context.isCim16BusBranchExport()) {
            // CIM100 bus-branch export
            dcNodeId = context.getNamingStrategy().getCgmesId(dcNode.getDcBus());
        }
        String aliasType = sequenceNumber == 1 ? ALIAS_DC_TERMINAL1 : ALIAS_DC_TERMINAL2;
        String dcTerminalId = context.getNamingStrategy().getCgmesIdFromAlias(dcIdentifiable, aliasType);
        String className = dcIdentifiable instanceof AcDcConverter<?> ? CgmesNames.ACDC_CONVERTER_DC_TERMINAL : CgmesNames.DC_TERMINAL;
        writeDcTerminal(className, dcTerminalId, dcIdentifiable.getNameOrId() + " " + sequenceNumber, dcIdentifiableId, dcNodeId, sequenceNumber);
    }

    private void writeDcTerminal(String className, String id, String name, String conductingEquipmentId, String dcNodeId,
                                        int sequenceNumber) throws XMLStreamException {
        CgmesRecords.DCTerminalEq dcTerminal = new CgmesRecords.DCTerminalEq(
            className,
            id,
            name,
            sequenceNumber,
            conductingEquipmentId,
            dcNodeId
        );
        writer.writeDCTerminal(dcTerminal);
    }

    private void writeDcConverterUnits() throws XMLStreamException {
        // Build DCConverterUnit hierarchy
        dcConvertersToUnit.putAll(CgmesExportUtil.getAcDcConvertersUnit(network, context));
        Map<DcNode, DCConverterUnit> converterDcNodesToConverterUnit = CgmesExportUtil.getConvertersDcNodeConvertersUnit(network, dcConvertersToUnit);

        // Build DCConverterUnit adjacency.
        // In order to properly populate the DCConverterUnit.operationMode attribute, DCConverterUnit shall not be
        // considered separately but with the possible presence of an adjacent one.
        Map<DCConverterUnit, List<DcNode>> dcNodesByConverterUnit = converterDcNodesToConverterUnit.entrySet().stream()
                .collect(Collectors.groupingBy(Map.Entry::getValue, Collectors.mapping(Map.Entry::getKey, Collectors.toList())));
        Map<DCConverterUnit, List<DCConverterUnit>> dcConverterUnitAdjacency = new HashMap<>();
        List<DCEquipment> dcEquipments = new ArrayList<>();
        dcEquipments.addAll(CgmesExportUtil.getDCEquipmentConverters(network));
        dcEquipments.addAll(CgmesExportUtil.getDCEquipmentSwitches(network));
        dcNodesByConverterUnit.forEach((converterUnit, dcNodes) ->
            // Retrieve adjacent units by checking node adjacency.
            dcConverterUnitAdjacency.put(converterUnit, dcNodes.stream()
                    .flatMap(n -> CgmesExportUtil.getAdjacentNodes(dcEquipments, n.getId()).stream())
                    .map(network::getDcNode)
                    .map(converterDcNodesToConverterUnit::get)
                    .distinct()
                    .toList()));

        // Write DCConverterUnits
        for (DCConverterUnit dcConverterUnit : dcNodesByConverterUnit.keySet()) {
            Set<DcNode> adjacentNodes = dcConverterUnitAdjacency.get(dcConverterUnit).stream()
                    .flatMap(unit -> dcNodesByConverterUnit.get(unit).stream())
                    .collect(Collectors.toSet());
            String operationMode = getDcUnitOperationMode(adjacentNodes);

            writeDCConverterUnit(dcConverterUnit.id(), dcConverterUnit.name(), operationMode, dcConverterUnit.substation());
        }
    }

    private String getDcUnitOperationMode(Set<DcNode> dcNodes) {
        if (Stream.concat(network.getLineCommutatedConverterStream(), network.getVoltageSourceConverterStream())
                .filter(c -> dcNodes.contains(c.getDcTerminal1().getDcNode()) || dcNodes.contains(c.getDcTerminal2().getDcNode()))
                .count() > 1) {
            return "bipolar";
        } else if (network.getDcLineStream()
                .filter(l -> dcNodes.contains(l.getDcTerminal1().getDcNode()) || dcNodes.contains(l.getDcTerminal2().getDcNode()))
                .count() > 1) {
            return "monopolarMetallicReturn";
        }
        return CgmesNames.MONOPOLAR_GROUND_RETURN;
    }

    private void writeDcNodes() throws XMLStreamException {
        // DCNodes are:
        // - exported from DcNodes in case of a node-breaker export
        // - exported from DcBuses in case of a CIM100 bus-branch export
        // - never exported in case of a CIM16 bus-branch export
        Map<DcNode, DCConverterUnit> allDcNodesToConverterUnit = CgmesExportUtil.getAllDcNodesConvertersUnit(network, dcConvertersToUnit);
        if (!context.isBusBranchExport()) {
            for (DcNode dcNode : network.getDcNodes()) {
                // node-breaker export
                String dcNodeId = context.getNamingStrategy().getCgmesId(dcNode);
                String dcConverterUnitId = allDcNodesToConverterUnit.containsKey(dcNode) ? allDcNodesToConverterUnit.get(dcNode).id() : null;
                writeDCNode(dcNodeId, dcNode.getNameOrId(), dcConverterUnitId);
            }
        } else if (!context.isCim16BusBranchExport()) {
            for (DcBus dcBus : network.getDcBuses()) {
                // CIM100 bus-branch export
                String dcBusId = context.getNamingStrategy().getCgmesId(dcBus);
                DcNode refDcNode = dcBus.getDcNodeStream().min(Comparator.comparing(DcNode::getId)).orElseThrow();
                String dcConverterUnitId = allDcNodesToConverterUnit.containsKey(refDcNode) ? allDcNodesToConverterUnit.get(refDcNode).id() : null;
                writeDCNode(dcBusId, dcBus.getNameOrId(), dcConverterUnitId);
            }
        }
    }

    private void writeDcSwitches() throws XMLStreamException {
        if (!context.isBusBranchExport()) {
            for (DcSwitch dcSwitch : network.getDcSwitches()) {
                String className = dcSwitch.getKind() == DcSwitchKind.BREAKER ? "DCBreaker" : "DCDisconnector";
                String dcSwitchId = context.getNamingStrategy().getCgmesId(dcSwitch);
                CgmesRecords.DCSwitchEq dcSwitchEq = new CgmesRecords.DCSwitchEq(className, dcSwitchId, dcSwitch.getNameOrId());
                writer.writeDCSwitch(dcSwitchEq);

                writeDcTerminal(dcSwitch, dcSwitch.getDcNode1(), 1);
                writeDcTerminal(dcSwitch, dcSwitch.getDcNode2(), 2);
            }
        }
    }

    private void writeDcGrounds() throws XMLStreamException {
        for (DcGround dcGround : network.getDcGrounds()) {
            String dcGroundId = context.getNamingStrategy().getCgmesId(dcGround);
            CgmesRecords.DCGroundEq dcGroundEq = new CgmesRecords.DCGroundEq(dcGroundId, dcGround.getNameOrId(), dcGround.getR());
            writer.writeDCGround(dcGroundEq);

            writeDcTerminal(dcGround.getDcTerminal());
        }
    }

    private void writeDcLineSegments() throws XMLStreamException {
        for (DcLine dcLine : network.getDcLines()) {
            String dcLineId = context.getNamingStrategy().getCgmesId(dcLine);
            CgmesRecords.DCLineSegmentEq dcLineSegment = new CgmesRecords.DCLineSegmentEq(dcLineId, dcLine.getNameOrId(), dcLine.getR());
            writer.writeDCLineSegment(dcLineSegment);

            writeDcTerminal(dcLine.getDcTerminal1());
            writeDcTerminal(dcLine.getDcTerminal2());
        }
    }

    private void writeAcDcConverters() throws XMLStreamException {
        for (AcDcConverter<?> converter : Stream.concat(network.getLineCommutatedConverterStream(), network.getVoltageSourceConverterStream()).toList()) {
            String dcConverterUnitId = dcConvertersToUnit.get(converter).id();
            String converterId = context.getNamingStrategy().getCgmesId(converter);
            String className = converterClassName(converter);
            String pccTerminalId = null;
            if (converter.getPccTerminal() != converter.getTerminal1()) {
                pccTerminalId = getTerminalId(converter.getPccTerminal(), context);
            }
            String capabilityCurveId = writeVsCapabilityCurve(converter);
            CgmesRecords.AcDcConverterEq acDcConverter = new CgmesRecords.AcDcConverterEq(
                className,
                converterId,
                converter.getNameOrId(),
                converter.getDcTerminal1().getDcNode().getNominalV(),
                converter.getIdleLoss(),
                converter.getSwitchingLoss(),
                converter.getResistiveLoss(),
                capabilityCurveId,
                pccTerminalId,
                dcConverterUnitId
            );
            writer.writeAcDcConverter(acDcConverter);

            writeDcTerminal(converter.getDcTerminal1());
            writeDcTerminal(converter.getDcTerminal2());
        }
    }

    private void writeControlAreas() throws XMLStreamException {
        // Log a warning if we are a stand-alone network (an IGM) and no control area is being exported
        String energyAreaId = context.getNamingStrategy().getCgmesId(refTyped(network), LOAD_AREA);
        long numControlAreas = network.getAreaStream().filter(a -> a.getAreaType().equals(CgmesNames.CONTROL_AREA_TYPE_KIND_INTERCHANGE)).count();
        int numSubnetworks = network.getSubnetworks().size();
        if (numControlAreas == 0 && numSubnetworks == 0) {
            LOG.warn("No control area of type interchange is being exported");
        }

        for (Area area : network.getAreas()) {
            if (area.getAreaType().equals(CgmesNames.CONTROL_AREA_TYPE_KIND_INTERCHANGE)) {
                writeControlArea(area, energyAreaId);
            }
        }
    }

    private void writeControlArea(Area controlArea, String energyAreaId) throws XMLStreamException {
        // Original control area identifiers may not respect mRID rules, so we pass it through naming strategy
        // to obtain always valid mRID identifiers
        String controlAreaCgmesId = context.getNamingStrategy().getCgmesId(controlArea.getId());
        String energyIdentCodeEic = controlArea.getAliasFromType(CgmesNames.ENERGY_IDENT_CODE_EIC).orElse(null);
        CgmesRecords.ControlAreaEq controlAreaEq = new CgmesRecords.ControlAreaEq(controlAreaCgmesId, controlArea.getNameOrId(), energyIdentCodeEic, energyAreaId);
        writer.writeControlArea(controlAreaEq);
        for (AreaBoundary areaBoundary : controlArea.getAreaBoundaries()) {
            Optional<TieFlow> tieFlow = TieFlow.from(areaBoundary, context);
            if (tieFlow.isPresent()) {
                CgmesRecords.TieFlowEq tieFlowEq = new CgmesRecords.TieFlowEq(tieFlow.get().id(), controlAreaCgmesId, tieFlow.get().terminalId());
                writer.writeTieFlow(tieFlowEq);
            }
        }
    }

    private record TieFlow(String id, String terminalId) {
        static Optional<TieFlow> from(AreaBoundary areaBoundary, CgmesExportContext context) {
            return areaBoundary.getTerminal().map(terminal -> from(terminal, context))
                    .orElseGet(() -> areaBoundary.getBoundary().flatMap(boundary -> from(boundary, context)));
        }

        static Optional<TieFlow> from(Terminal terminal, CgmesExportContext context) {
            return Optional.of(new TieFlow(
                    context.getNamingStrategy().getCgmesId(refTyped(terminal.getConnectable()), TIE_FLOW),
                    CgmesExportUtil.getTerminalId(terminal, context)));
        }

        static Optional<TieFlow> from(Boundary boundary, CgmesExportContext context) {
            String terminalId = CgmesExportUtil.getBoundaryLineBoundaryTerminalId(boundary.getBoundaryLine(), context);
            if (terminalId != null) {
                return Optional.of(new TieFlow(
                        context.getNamingStrategy().getCgmesId(ref(terminalId), TIE_FLOW),
                        terminalId));
            } else {
                return Optional.empty();
            }
        }
    }

    private void writeTerminals() throws XMLStreamException {
        for (Connectable<?> c : network.getConnectables()) {
            if (context.isExportedEquipment(c)) {
                for (Terminal t : c.getTerminals()) {
                    writeConnectableTerminal(t);
                }
            }
        }

        for (Switch sw : network.getSwitches()) {
            if (context.isExportedEquipment(sw)) {
                writeSwitchTerminal(sw, 1);
                writeSwitchTerminal(sw, 2);
            }
        }
    }

    private void writeConnectableTerminal(Terminal t) throws XMLStreamException {
        int sequenceNumber = getTerminalSequenceNumber(t);
        String terminalId = getTerminalId(t, context);
        String equipmentId = context.getNamingStrategy().getCgmesId(t.getConnectable());
        String nodeId = getConnectivityNodeId(t);
        CgmesRecords.TerminalEq terminal = new CgmesRecords.TerminalEq(terminalId, sequenceNumber, equipmentId, nodeId);
        writer.writeTerminal(terminal);
    }

    private void writeSwitchTerminal(Switch sw, int end) throws XMLStreamException {
        String terminalId = context.getNamingStrategy().getCgmesIdFromAlias(sw, getTerminalAliasType(String.valueOf(end)));
        String switchId = context.getNamingStrategy().getCgmesId(sw);
        String nodeId = getConnectivityNodeId(sw, end);
        CgmesRecords.TerminalEq terminal = new CgmesRecords.TerminalEq(terminalId, end, switchId, nodeId);
        writer.writeTerminal(terminal);
    }

    private String getConnectivityNodeId(Terminal terminal) {
        String key;
        if (terminal.getVoltageLevel().getTopologyKind() == TopologyKind.NODE_BREAKER && !context.isBusBranchExport()) {
            key = buildNodeKey(terminal.getVoltageLevel(), terminal.getNodeBreakerView().getNode());
        } else {
            key = buildNodeKey(terminal.getBusBreakerView().getConnectableBus());
        }
        return mapNodeKey2NodeId.get(key);
    }

    private String getConnectivityNodeId(Switch sw, int side) {
        VoltageLevel vl = sw.getVoltageLevel();
        boolean isNodeBreaker = vl.getTopologyKind().equals(TopologyKind.NODE_BREAKER) && !context.isBusBranchExport();
        String key = switch (side) {
            case 1 -> isNodeBreaker ?
                buildNodeKey(vl, vl.getNodeBreakerView().getNode1(sw.getId())) :
                buildNodeKey(vl.getBusBreakerView().getBus1(sw.getId()));
            case 2 -> isNodeBreaker ?
                buildNodeKey(vl, vl.getNodeBreakerView().getNode2(sw.getId())) :
                buildNodeKey(vl.getBusBreakerView().getBus2(sw.getId()));
            default -> throw new IllegalArgumentException("Invalid switch side: " + side);
        };
        return mapNodeKey2NodeId.get(key);
    }

    private void clear() {
        mapNodeKey2NodeId.clear();
        regulatingControlsWritten.clear();
        generatingUnitsWritten.clear();
        exportedLimitTypes.clear();
        loadGroupsByLoadClass.clear();
        dcConvertersToUnit.clear();
    }

    private List<List<Integer>> getVoltageLevelAdjacencies(VoltageLevel.NodeBreakerView nodeBreakerView) {
        List<List<Integer>> adjacencies = new ArrayList<>();
        Set<Integer> visitedNodes = new HashSet<>();

        // Build a list of adjacent nodes.
        for (Integer node : nodeBreakerView.getNodes()) {
            if (!visitedNodes.contains(node)) {
                List<Integer> adjacentNodes = new ArrayList<>(1);
                visitedNodes.add(node);
                adjacentNodes.add(node);
                nodeBreakerView.traverse(node, (node1, sw, node2) -> {
                    // Nodes are adjacent if they are connected through an internal connection or non-exported switch.
                    if (sw == null || !context.isExportedEquipment(sw)) {
                        visitedNodes.add(node2);
                        adjacentNodes.add(node2);
                        return TraverseResult.CONTINUE;
                    }
                    return TraverseResult.TERMINATE_PATH;
                });

                adjacencies.add(adjacentNodes);
            }
        }

        // Sort adjacencies so that nodes that have been created first are exported first.
        adjacencies.sort(Comparator.comparing(Collections::min));

        return adjacencies;
    }
}
