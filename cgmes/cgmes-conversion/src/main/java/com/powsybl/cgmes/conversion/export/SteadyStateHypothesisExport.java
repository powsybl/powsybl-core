/**
 * Copyright (c) 2020, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.conversion.export;

import com.powsybl.cgmes.conversion.CgmesExport;
import com.powsybl.cgmes.extensions.CgmesTapChanger;
import com.powsybl.cgmes.model.CgmesMetadataModel;
import com.powsybl.cgmes.model.CgmesNames;
import com.powsybl.cgmes.model.CgmesSubset;
import com.powsybl.cgmes.model.statement.CgmesDifference;
import com.powsybl.cgmes.model.statement.CgmesObject;
import com.powsybl.cgmes.model.statement.CgmesObjectChange;
import com.powsybl.cgmes.model.statement.CgmesObjectSink;
import com.powsybl.cgmes.model.statement.CgmesProperty;
import com.powsybl.cgmes.model.statement.CgmesStatement;
import com.powsybl.cgmes.model.statement.DeferredCgmesObjectSink;
import com.powsybl.commons.PowsyblException;
import com.powsybl.commons.exceptions.UncheckedXmlStreamException;
import com.powsybl.iidm.network.*;
import com.powsybl.iidm.network.Identifiable;
import com.powsybl.iidm.network.events.NetworkEvent;
import com.powsybl.iidm.network.extensions.ActivePowerControl;
import com.powsybl.iidm.network.extensions.ReferencePriorities;
import com.powsybl.iidm.network.extensions.ReferencePriority;
import com.powsybl.iidm.network.regulation.RegulationMode;
import com.powsybl.iidm.network.regulation.VoltageRegulation;
import com.powsybl.iidm.network.regulation.VoltageRegulationHolder;
import com.powsybl.iidm.network.util.VoltageRegulationUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;
import java.util.*;

import static com.powsybl.cgmes.conversion.Conversion.*;
import static com.powsybl.cgmes.conversion.export.CgmesExportUtil.*;
import static com.powsybl.cgmes.conversion.export.SshEventAttributes.*;
import static com.powsybl.cgmes.conversion.naming.CgmesObjectReference.Part.*;
import static com.powsybl.cgmes.conversion.naming.CgmesObjectReference.ref;
import static com.powsybl.cgmes.conversion.naming.CgmesObjectReference.refTyped;
import static com.powsybl.iidm.network.util.VoltageRegulationUtils.getSignToUseLoadSignConvention;

/**
 * @author Miora Ralambotiana {@literal <miora.ralambotiana at rte-france.com>}
 * @author Luma Zamarreño {@literal <zamarrenolm at aia.es>}
 */
public final class SteadyStateHypothesisExport {

    private static final Logger LOG = LoggerFactory.getLogger(SteadyStateHypothesisExport.class);
    private static final String OPERATING_MODE_GENERATOR = "generator";
    private static final String OPERATING_MODE_MOTOR = "motor";
    private static final String OPERATING_MODE_CONDENSER = "condenser";
    /** The attributes of the voltage regulation of an injection have no prefix. */
    private static final String NO_PREFIX = "";
    private static final String SHARED_REGULATING_CONTROLS_DOC = "See the section \"Shared regulating controls\" "
        + "of the CGMES export documentation (docs/grid_exchange_formats/cgmes/export.md).";
    static final String SSH_DIFFERENCE_DOC = "See the section \"SSH difference export\" "
        + "of the CGMES export documentation (docs/grid_exchange_formats/cgmes/export.md).";

    private SteadyStateHypothesisExport() {
    }

    public static void write(Network network, XMLStreamWriter writer, CgmesExportContext context) {
        CgmesMetadataModel model = CgmesExport.initializeModelForExport(
                network, CgmesSubset.STEADY_STATE_HYPOTHESIS, context, true, false);
        write(network, writer, context, model);
    }

    /**
     * Write the SSH file of the network. The header contains the metadata of the given model.
     * If the context has the events or the statements of a difference, the file is a difference model of the changes,
     * and the given model is its header: set its id, its superseded model and its dependencies before the call.
     * Else the file is a full model, complete or partial.
     */
    public static void write(Network network, XMLStreamWriter writer, CgmesExportContext context, CgmesMetadataModel model) {
        if (context.isSshDifferenceExport()) {
            // The difference is calculated before the header is written, so a failure writes nothing
            writeDifference(network, exportDifference(network, context), writer, context, model);
        } else {
            writeFullModel(network, writer, context, model);
        }
    }

    /**
     * Write the SSH data of the network as a full model, complete or partial.
     * The header contains the metadata of the given model.
     */
    private static void writeFullModel(Network network, XMLStreamWriter writer, CgmesExportContext context, CgmesMetadataModel model) {
        SteadyStateHypothesisWriter sshWriter = new SteadyStateHypothesisWriter(writer, context);
        try {
            if (context.isPartialSshExport()) {
                // A partial export collects the CGMES objects before it writes the header:
                // it writes each object only once, and it writes nothing if an object can not be exported
                DeferredCgmesObjectSink partialObjects = new DeferredCgmesObjectSink();
                export(network, partialObjects, context);
                sshWriter.writeObjects(network, model, partialObjects.getObjects());
            } else {
                sshWriter.writeRdfRoot();
                sshWriter.writeModelDescription(network, CgmesSubset.STEADY_STATE_HYPOTHESIS, model);
                export(network, sshWriter::write, context);
                sshWriter.writeEndDocument();
            }
        } catch (XMLStreamException e) {
            throw new UncheckedXmlStreamException(e);
        }
    }

    /**
     * Write the given difference as a difference model of the SSH profile.
     * The header contains the metadata of the given model.
     */
    private static void writeDifference(Network network, CgmesDifference difference, XMLStreamWriter writer, CgmesExportContext context,
                                       CgmesMetadataModel model) {
        try {
            new SteadyStateHypothesisWriter(writer, context).writeDifference(network, model, difference);
        } catch (XMLStreamException e) {
            throw new UncheckedXmlStreamException(e);
        }
    }

    /**
     * Get the difference of the SSH data of the changes of the context, without the XML of the file.
     * {@link #write} writes this difference.
     * <ul>
     *     <li>With the events of {@link CgmesExportContext#setSshDifferenceEvents}, the reverse objects come from the old values of the events,
     *     and the forward objects from the network.</li>
     *     <li>With the statements of {@link CgmesExportContext#setSshDifferenceStatements}, the objects are the ones of the network
     *     with the values of the statements.</li>
     * </ul>
     * An object that is the same before and after the changes ({@link CgmesObject#sameAs}) is not in the difference.
     *
     * @throws PowsyblException if the context has no events or statements of a difference, or with
     * {@link SshExportedIdentifiables.UnsupportedChangeBehavior#FAIL}, at the first unsupported change
     */
    public static CgmesDifference exportDifference(Network network, CgmesExportContext context) {
        if (!context.isSshDifferenceExport()) {
            throw new PowsyblException("The context has no events or statements of an SSH difference");
        }
        CgmesDifference difference;
        if (context.hasSshDifferenceStatements()) {
            difference = differenceOf(network, context.getSshDifferenceReverseStatements(), context.getSshDifferenceForwardStatements(),
                context.getSshDifferenceUnsupportedChangeBehavior());
        } else {
            difference = differenceOfEvents(network, context);
        }
        return difference;
    }

    private static CgmesDifference differenceOfEvents(Network network, CgmesExportContext context) {
        List<NetworkEvent> events = context.getSshDifferenceEvents();
        SshExportedIdentifiables.UnsupportedChangeBehavior behavior = context.getSshDifferenceUnsupportedChangeBehavior();
        Set<Identifiable<?>> identifiables = SshExportedIdentifiables.fromEvents(network, events, behavior);
        SshOldValues oldValues = SshOldValues.of(network, events);
        // One index of the regulating control holders for all the exports of the difference
        RegulatingControlHolders holders = new RegulatingControlHolders(network, context);
        DifferenceObjects objects = differenceObjects(identifiables, holders, context, oldValues);
        if (objects == null) {
            // Check each identifiable alone to find the unsupported ones
            List<Identifiable<?>> supported = identifiables.stream()
                .filter(identifiable -> isSupportedInDifference(identifiable, holders, context, oldValues, behavior))
                .toList();
            objects = differenceObjects(supported, holders, context, oldValues);
            if (objects == null) {
                throw new PowsyblException("The objects of the SSH difference before and after the changes are not the same objects");
            }
        }
        List<CgmesObjectChange> changes = new ArrayList<>();
        for (CgmesObject forward : objects.forward().values()) {
            CgmesObject reverse = objects.reverse().get(forward.subject());
            if (!reverse.sameAs(forward)) {
                changes.add(new CgmesObjectChange(reverse, forward));
            }
        }
        return new CgmesDifference(changes);
    }

    // The difference of the reverse and forward statements, with the class and the other values of the network
    private static CgmesDifference differenceOf(Network network, List<CgmesStatement> reverse, List<CgmesStatement> forward,
                                                SshExportedIdentifiables.UnsupportedChangeBehavior behavior) {
        SshDifferenceStatements statements = SshDifferenceStatements.of(network, reverse, forward);
        List<CgmesObjectChange> changes = new ArrayList<>();
        for (String subject : statements.subjects()) {
            String reason = statements.unsupportedReason(subject);
            if (reason == null) {
                reason = forwardValueWithoutReverseValueReason(subject, statements);
            }
            if (reason == null) {
                CgmesObject current = statements.current(subject);
                CgmesObjectChange change = new CgmesObjectChange(withValues(current, statements.reverse(subject)),
                    withValues(current, statements.forward(subject)));
                if (!change.reverse().sameAs(change.forward())) {
                    changes.add(change);
                }
            } else {
                String message = "The statements can not be exported to an SSH difference: " + reason + ". " + SSH_DIFFERENCE_DOC;
                if (behavior == SshExportedIdentifiables.UnsupportedChangeBehavior.FAIL) {
                    throw new PowsyblException(message);
                }
                LOG.warn("{}", message);
            }
        }
        return new CgmesDifference(changes);
    }

    /**
     * Why a forward value of the subject has no reverse value, or null.
     */
    private static String forwardValueWithoutReverseValueReason(String subject, SshDifferenceStatements statements) {
        String reason = null;
        Map<String, CgmesStatement> reverse = statements.reverse(subject);
        for (CgmesStatement statement : statements.forward(subject).values()) {
            if (reason == null && !reverse.containsKey(statement.predicate())) {
                reason = "the difference gives a new value to " + statements.current(subject).type() + " " + subject + " " + statement.predicate()
                    + " and gives no reverse value";
            }
        }
        return reason;
    }

    /**
     * The given object with the values of the given statements.
     */
    private static CgmesObject withValues(CgmesObject cgmesObject, Map<String, CgmesStatement> statements) {
        List<CgmesProperty> properties = new ArrayList<>();
        for (CgmesProperty property : cgmesObject.properties()) {
            CgmesStatement statement = statements.get(property.predicate());
            properties.add(statement != null ? new CgmesProperty(property.predicate(), statement.object(), statement.resource()) : property);
        }
        return new CgmesObject(cgmesObject.subject(), cgmesObject.type(), properties);
    }

    /**
     * The CGMES objects of a set of identifiables before and after the changes, by subject.
     */
    private record DifferenceObjects(Map<String, CgmesObject> reverse, Map<String, CgmesObject> forward) {
    }

    /**
     * Get the CGMES objects of the given identifiables before and after the changes,
     * or null if an old value is unknown, or if the objects before and after the changes are not the same objects.
     */
    private static DifferenceObjects differenceObjects(Collection<? extends Identifiable<?>> identifiables, RegulatingControlHolders holders,
                                                       CgmesExportContext context, SshOldValues oldValues) {
        Map<String, CgmesObject> reverse;
        try {
            reverse = objectsBySubject(identifiables, holders, context, oldValues);
        } catch (SshOldValues.UnknownOldValueException e) {
            return null;
        }
        Map<String, CgmesObject> forward = objectsBySubject(identifiables, holders, context, SshOldValues.NONE);
        return objectsDifferReason(reverse, forward) == null ? new DifferenceObjects(reverse, forward) : null;
    }

    /**
     * Why the objects before and after the changes are not the same objects, or null if they are the same objects.
     */
    private static String objectsDifferReason(Map<String, CgmesObject> reverse, Map<String, CgmesObject> forward) {
        Map<String, String> reverseTypes = new LinkedHashMap<>();
        reverse.forEach((subject, cgmesObject) -> reverseTypes.put(subject, cgmesObject.type()));
        Map<String, String> forwardTypes = new LinkedHashMap<>();
        forward.forEach((subject, cgmesObject) -> forwardTypes.put(subject, cgmesObject.type()));
        if (reverseTypes.equals(forwardTypes)) {
            return null;
        }
        return "the changes add or remove a CGMES object: before the changes " + reverseTypes + ", after the changes " + forwardTypes;
    }

    /**
     * True if the difference can contain the given identifiable. Else, fail or log a warning, as the given behavior tells.
     */
    private static boolean isSupportedInDifference(Identifiable<?> identifiable, RegulatingControlHolders holders, CgmesExportContext context,
                                                   SshOldValues oldValues, SshExportedIdentifiables.UnsupportedChangeBehavior behavior) {
        List<Identifiable<?>> identifiables = List.of(identifiable);
        String reason;
        try {
            reason = objectsDifferReason(objectsBySubject(identifiables, holders, context, oldValues),
                objectsBySubject(identifiables, holders, context, SshOldValues.NONE));
        } catch (SshOldValues.UnknownOldValueException e) {
            reason = e.getMessage();
        }
        if (reason == null) {
            return true;
        }
        String message = "Change can not be exported to an SSH difference: " + reason + ". Identifiable: " + identifiable.getId();
        if (behavior == SshExportedIdentifiables.UnsupportedChangeBehavior.FAIL) {
            throw new PowsyblException(message);
        }
        LOG.warn("{}", message);
        return false;
    }

    /**
     * The CGMES objects of the SSH data of the given identifiables, by subject, in the order of the export.
     */
    private static Map<String, CgmesObject> objectsBySubject(Collection<? extends Identifiable<?>> identifiables, RegulatingControlHolders holders,
                                                             CgmesExportContext context, SshOldValues oldValues) {
        DeferredCgmesObjectSink sink = new DeferredCgmesObjectSink();
        try {
            exportIdentifiables(identifiables, holders, sink, context, oldValues);
        } catch (XMLStreamException e) {
            throw new UncheckedXmlStreamException(e);
        }
        Map<String, CgmesObject> objects = new LinkedHashMap<>();
        sink.getObjects().forEach(cgmesObject -> objects.put(cgmesObject.subject(), cgmesObject));
        return objects;
    }

    /**
     * Send the CGMES objects of the SSH export to the given sink, without the XML of the file.
     * The sink receives the objects that {@link #write} writes, in the same order:
     * <ul>
     *     <li>with the SSH statements of the context, the objects of {@link CgmesObject#fromStatements}, with no data of the network;</li>
     *     <li>with the exported identifiables of the context, the objects of these identifiables, each object only once;</li>
     *     <li>else, the objects of all the network.</li>
     * </ul>
     *
     * @throws com.powsybl.cgmes.model.CgmesModelException if a subject of the SSH statements has no class or more than one class
     */
    public static void export(Network network, CgmesObjectSink sink, CgmesExportContext context) {
        export(network, sink, context, SshOldValues.NONE);
    }

    /**
     * Send the CGMES objects of the SSH export to the given sink, with the values of the network before a set of recorded changes.
     * Each value is the old value of its first event, or the live value if it did not change.
     * With {@link SshOldValues#NONE}, the objects are the objects of {@link #export(Network, CgmesObjectSink, CgmesExportContext)}.
     *
     * @throws SshOldValues.UnknownOldValueException if an old value is unknown
     */
    static void export(Network network, CgmesObjectSink sink, CgmesExportContext context, SshOldValues oldValues) {
        try {
            if (context.hasSshStatements()) {
                for (CgmesObject cgmesObject : CgmesObject.fromStatements(context.getSshStatements())) {
                    sink.accept(cgmesObject);
                }
            } else if (context.isPartialSshExport()) {
                // The exported identifiables: collect the CGMES objects to send each one only once
                DeferredCgmesObjectSink deferredSink = new DeferredCgmesObjectSink();
                exportIdentifiables(context.getSshExportedIdentifiables(), new RegulatingControlHolders(network, context), deferredSink, context, oldValues);
                deferredSink.sendAll(sink);
            } else {
                exportAll(network, sink, context, oldValues);
            }
        } catch (XMLStreamException e) {
            throw new UncheckedXmlStreamException(e);
        }
    }

    private static void exportAll(Network network, CgmesObjectSink sink, CgmesExportContext context, SshOldValues oldValues) throws XMLStreamException {
        final Map<String, List<RegulatingControlView>> regulatingControlViews = new HashMap<>();
        exportLoads(network, sink, context, oldValues);
        exportFictitiousInjections(network, sink, context);
        exportEquivalentInjections(network, sink, context, oldValues);
        exportTapChangers(network, regulatingControlViews, sink, context, oldValues);
        exportGenerators(network, regulatingControlViews, sink, context, oldValues);
        exportBatteries(network, sink, context, oldValues);
        exportShuntCompensators(network, regulatingControlViews, sink, context, oldValues);
        exportStaticVarCompensators(network, regulatingControlViews, sink, context, oldValues);
        exportRegulatingControls(regulatingControlViews, sink, context);
        exportGeneratingUnitsParticitationFactors(network, sink, context, oldValues);
        exportConverters(network, sink, context, oldValues);
        exportDCTerminals(network, sink, context, oldValues);
        // FIXME open status of retained switches in bus-branch models
        exportSwitches(network, sink, context, oldValues);
        exportTerminals(network, sink, context, oldValues);
        exportControlAreas(network, sink, context, oldValues);
    }

    /**
     * Export the SSH data of a subset of the identifiables of the network.
     * Each identifiable exports all its SSH objects: the equipment itself, its terminals, its generating unit,
     * its tap changers and its regulating control.
     * The identifiables without SSH data are ignored.
     * The regulating control combines the views of all its holders, given by the given index.
     */
    private static void exportIdentifiables(Collection<? extends Identifiable<?>> identifiables, RegulatingControlHolders holders,
                                            CgmesObjectSink sink, CgmesExportContext context, SshOldValues oldValues) throws XMLStreamException {
        final Map<String, List<RegulatingControlView>> regulatingControlViews = new LinkedHashMap<>();
        for (Identifiable<?> identifiable : identifiables) {
            exportIdentifiable(identifiable, regulatingControlViews, sink, context, oldValues);
        }
        if (!regulatingControlViews.isEmpty()) {
            // A regulating control is shared by all its holders, not only by the identifiables of the subset:
            // it is written with the views of all its holders, and only if it can express all of them
            Map<String, List<RegulatingControlView>> allHoldersViews = holders.views(regulatingControlViews.keySet(), oldValues);
            for (String regulatingControlId : regulatingControlViews.keySet()) {
                List<RegulatingControlView> views = allHoldersViews.get(regulatingControlId);
                checkRegulatingControlViews(regulatingControlId, views);
                exportRegulatingControl(combineRegulatingControlViews(views), sink, context);
            }
        }
    }

    /**
     * The holders of the regulating controls of a network, by regulating control id, in the same order as the full export,
     * so that the combined views are the same.
     * IIDM has no index from a regulating control to its holders: the index visits all the possible holders once, at its first use.
     * The ids of the regulating controls do not depend on the old values, so one index serves the export before and after the changes.
     */
    private static final class RegulatingControlHolders {

        /**
         * Add the view of one holder to the views, with the given old values.
         */
        private interface ViewAdder {
            void addView(Map<String, List<RegulatingControlView>> regulatingControlViews, SshOldValues oldValues);
        }

        private final Network network;
        private final CgmesExportContext context;
        private Map<String, List<ViewAdder>> viewAddersById;

        RegulatingControlHolders(Network network, CgmesExportContext context) {
            this.network = network;
            this.context = context;
        }

        /**
         * The views of the given regulating controls, given by all their holders. The SSH objects of the holders are not built.
         */
        Map<String, List<RegulatingControlView>> views(Set<String> regulatingControlIds, SshOldValues oldValues) {
            if (viewAddersById == null) {
                viewAddersById = viewAddersById();
            }
            Map<String, List<RegulatingControlView>> regulatingControlViews = new HashMap<>();
            for (String regulatingControlId : regulatingControlIds) {
                for (ViewAdder viewAdder : viewAddersById.getOrDefault(regulatingControlId, List.of())) {
                    viewAdder.addView(regulatingControlViews, oldValues);
                }
            }
            return regulatingControlViews;
        }

        private Map<String, List<ViewAdder>> viewAddersById() {
            Map<String, List<ViewAdder>> adders = new HashMap<>();
            for (TwoWindingsTransformer twt : network.getTwoWindingsTransformers()) {
                if (twt.hasPhaseTapChanger()) {
                    addTapChangerHolder(adders, twt, PHASE_TAP_CHANGER, 1);
                }
                if (twt.hasRatioTapChanger()) {
                    addTapChangerHolder(adders, twt, RATIO_TAP_CHANGER, 1);
                }
            }
            for (ThreeWindingsTransformer twt : network.getThreeWindingsTransformers()) {
                for (ThreeWindingsTransformer.Leg leg : Arrays.asList(twt.getLeg1(), twt.getLeg2(), twt.getLeg3())) {
                    int endNumber = leg.getSide().getNum();
                    if (leg.hasPhaseTapChanger()) {
                        addTapChangerHolder(adders, twt, PHASE_TAP_CHANGER, endNumber);
                    }
                    if (leg.hasRatioTapChanger()) {
                        addTapChangerHolder(adders, twt, RATIO_TAP_CHANGER, endNumber);
                    }
                }
            }
            for (Generator g : network.getGenerators()) {
                if (hasRegulatingControl(g)) {
                    addVoltageRegulationHolder(adders, g);
                }
            }
            for (ShuntCompensator shuntCompensator : network.getShuntCompensators()) {
                if (!isEquivalentShunt(shuntCompensator)) {
                    addVoltageRegulationHolder(adders, shuntCompensator);
                }
            }
            for (StaticVarCompensator svc : network.getStaticVarCompensators()) {
                addVoltageRegulationHolder(adders, svc);
            }
            return adders;
        }

        private <C extends Connectable<C>> void addTapChangerHolder(Map<String, List<ViewAdder>> adders, C twt, Part part, int endNumber) {
            String cgmesTapChangerId = twt.getAliasFromType(tapChangerAliasType(twt, part, endNumber)).orElse(null);
            String tapChangerControlId = getTapChangerControlId(twt, part, endNumber, cgmesTapChangerId, context);
            adders.computeIfAbsent(tapChangerControlId, k -> new ArrayList<>()).add((regulatingControlViews, oldValues) ->
                addTapChangerView(getTapChanger(twt, part, endNumber), twt, tapChangerAttributePrefix(twt, part, endNumber),
                    tapChangerControlId, regulatingControlViews, context, oldValues));
        }

        private <H extends Identifiable<H> & VoltageRegulationHolder<H>> void addVoltageRegulationHolder(Map<String, List<ViewAdder>> adders, H holder) {
            String regulatingControlId = getRegulatingControlId(holder, context);
            adders.computeIfAbsent(regulatingControlId, k -> new ArrayList<>()).add((regulatingControlViews, oldValues) ->
                addRegulatingControlView(holder, holder, NO_PREFIX, regulatingControlId, regulatingControlViews, context, oldValues));
        }
    }

    /**
     * A single CGMES regulating control must express exactly the regulation of all its holders in IIDM.
     * The target value and its unit multiplier apply to all the holders, so they must be the same for all of them.
     * The target deadband applies only to the discrete holders, so it must be the same for all the discrete holders.
     * The enabled and discrete attributes are combined: each holder keeps its own regulating status and its kind.
     */
    private static void checkRegulatingControlViews(String regulatingControlId, List<RegulatingControlView> views) {
        RegulatingControlView first = views.get(0);
        RegulatingControlView firstDiscrete = null;
        for (RegulatingControlView view : views) {
            if (Double.compare(view.targetValue, first.targetValue) != 0
                    || !Objects.equals(view.targetValueUnitMultiplier, first.targetValueUnitMultiplier)) {
                throw new PowsyblException(String.format("Regulating control %s can not be exported: its holders have different target values (%s %s, %s %s). %s",
                        regulatingControlId, first.targetValue, first.targetValueUnitMultiplier, view.targetValue, view.targetValueUnitMultiplier,
                        SHARED_REGULATING_CONTROLS_DOC));
            }
            if (view.discrete) {
                if (firstDiscrete == null) {
                    firstDiscrete = view;
                } else if (Double.compare(view.targetDeadband, firstDiscrete.targetDeadband) != 0) {
                    throw new PowsyblException(String.format("Regulating control %s can not be exported: its discrete holders have different target deadbands (%s, %s). %s",
                            regulatingControlId, firstDiscrete.targetDeadband, view.targetDeadband, SHARED_REGULATING_CONTROLS_DOC));
                }
            }
        }
    }

    private static void exportIdentifiable(Identifiable<?> identifiable, Map<String, List<RegulatingControlView>> regulatingControlViews,
                                           CgmesObjectSink sink, CgmesExportContext context, SshOldValues oldValues) throws XMLStreamException {
        switch (identifiable) {
            case Load load -> exportLoad(load, sink, context, oldValues);
            case Generator generator -> {
                exportGenerator(generator, regulatingControlViews, sink, context, oldValues);
                exportGeneratingUnit(generator, sink, context, oldValues);
            }
            case Battery battery -> {
                exportBattery(battery, sink, context, oldValues);
                exportGeneratingUnit(battery, sink, context, oldValues);
            }
            case ShuntCompensator shuntCompensator -> exportShuntCompensator(shuntCompensator, regulatingControlViews, sink, context, oldValues);
            case StaticVarCompensator staticVarCompensator -> exportStaticVarCompensator(staticVarCompensator, regulatingControlViews, sink, context, oldValues);
            case TwoWindingsTransformer twt -> exportTapChangers(twt, regulatingControlViews, sink, context, oldValues);
            case ThreeWindingsTransformer twt -> exportTapChangers(twt, regulatingControlViews, sink, context, oldValues);
            case BoundaryLine boundaryLine -> {
                exportEquivalentInjection(boundaryLine, sink, context, oldValues);
                exportTerminalForBoundaryLine(boundaryLine, sink, context);
            }
            case TieLine tieLine -> {
                exportIdentifiable(tieLine.getBoundaryLine1(), regulatingControlViews, sink, context, oldValues);
                exportIdentifiable(tieLine.getBoundaryLine2(), regulatingControlViews, sink, context, oldValues);
            }
            case HvdcConverterStation<?> converterStation -> {
                // The CGMES import computes the HVDC line from both converters, so a converter station exports both
                exportConverterStation(converterStation, sink, context, oldValues);
                Optional<? extends HvdcConverterStation<?>> otherConverterStation = converterStation.getOtherConverterStation();
                if (otherConverterStation.isPresent()) {
                    exportConverterStation(otherConverterStation.get(), sink, context, oldValues);
                }
            }
            case HvdcLine hvdcLine -> {
                exportConverterStation(hvdcLine.getConverterStation1(), sink, context, oldValues);
                exportConverterStation(hvdcLine.getConverterStation2(), sink, context, oldValues);
                exportHvdcLineDCTerminals(hvdcLine, sink, context);
            }
            case AcDcConverter<?> converter -> {
                exportAcDcConverter(converter, sink, context, oldValues);
                exportDCTerminals(converter, sink, context, oldValues);
            }
            case DcConnectable<?> dcConnectable -> exportDCTerminals(dcConnectable, sink, context, oldValues);
            case DcSwitch dcSwitch -> exportDCTerminals(dcSwitch, sink, context, oldValues);
            case Switch sw -> {
                exportSwitch(sw, sink, context, oldValues);
                exportTerminalForSwitch(sw, sink, context, oldValues);
            }
            case Area area -> exportControlArea(area, sink, context, oldValues);
            case Bus bus -> {
                VoltageLevel vl = bus.getVoltageLevel();
                if (vl.getTopologyKind() != TopologyKind.NODE_BREAKER || context.isBusBranchExport()) {
                    exportFictitiousInjection(bus, sink, context);
                }
                // Recorded busbar section terminals are only written in an updated export, as in the full export
                if (!context.isExportEquipment()) {
                    exportTerminalForBus(bus, sink, context);
                }
            }
            default -> {
                // No SSH data of its own: a connectable exports its terminals below, the others are ignored
            }
        }
        if (identifiable instanceof Connectable<?> connectable) {
            exportTerminals(connectable, sink, context, oldValues);
        }
    }

    private static void exportSwitches(Network network, CgmesObjectSink sink, CgmesExportContext context, SshOldValues oldValues) {
        for (Switch sw : network.getSwitches()) {
            exportSwitch(sw, sink, context, oldValues);
        }
    }

    private static void exportSwitch(Switch sw, CgmesObjectSink sink, CgmesExportContext context, SshOldValues oldValues) {
        if (context.isExportedEquipment(sw)) {
            String switchType = sw.getProperty(PROPERTY_CGMES_ORIGINAL_CLASS); // may be null
            if (!isSwitchImportedFromAcLineSegmentEquivalentBranchOrSeriesCompensator(switchType)) {
                exportSwitchSsh(sw, sink, context, oldValues);
            }
        }
    }

    private static void exportTerminalForSwitches(Network network, CgmesObjectSink sink, CgmesExportContext context, SshOldValues oldValues) {
        for (Switch sw : network.getSwitches()) {
            exportTerminalForSwitch(sw, sink, context, oldValues);
        }
    }

    private static void exportTerminalForSwitch(Switch sw, CgmesObjectSink sink, CgmesExportContext context, SshOldValues oldValues) {
        if (context.isExportedEquipment(sw)) {
            String switchType = sw.getProperty(PROPERTY_CGMES_ORIGINAL_CLASS); // may be null
            boolean connected = isConnected(oldValues.getBoolean(sw, OPEN, sw.isOpen()), switchType);

            exportTerminal(context.getNamingStrategy().getCgmesIdFromAlias(sw, ALIAS_TERMINAL1), connected, sink, context);
            exportTerminal(context.getNamingStrategy().getCgmesIdFromAlias(sw, ALIAS_TERMINAL2), connected, sink, context);
        }
    }

    private static boolean isSwitchImportedFromAcLineSegmentEquivalentBranchOrSeriesCompensator(String switchType) {
        return "ACLineSegment".equals(switchType) || "EquivalentBranch".equals(switchType) || "SeriesCompensator".equals(switchType);
    }

    private static boolean isConnected(boolean open, String switchType) {
        if (isSwitchImportedFromAcLineSegmentEquivalentBranchOrSeriesCompensator(switchType)) {
            return !open;
        } else {
            // Terminals for switches are exported as always connected
            // The status of the switch is "open" if any of the original terminals were not connected
            // An original "closed" switch with any terminal disconnected
            // will be exported as "open" with terminals connected
            return true;
        }
    }

    private static void exportTerminalForBoundaryLines(Network network, CgmesObjectSink sink, CgmesExportContext context) {
        for (BoundaryLine bl : network.getBoundaryLines(BoundaryLineFilter.ALL)) {
            exportTerminalForBoundaryLine(bl, sink, context);
        }
    }

    private static void exportTerminalForBoundaryLine(BoundaryLine bl, CgmesObjectSink sink, CgmesExportContext context) {
        // Terminal for equivalent injection at boundary is always connected
        exportTerminal(context.getNamingStrategy().getCgmesIdFromProperty(bl, PROPERTY_EQUIVALENT_INJECTION_TERMINAL), true, sink, context);
        // Terminal for boundary side of original line/switch is always connected
        exportTerminal(CgmesExportUtil.getBoundaryLineBoundaryTerminalId(bl, context), true, sink, context);
    }

    private static void exportTerminalForBuses(Network network, CgmesObjectSink sink, CgmesExportContext context) {
        for (Bus b : network.getBusBreakerView().getBuses()) {
            exportTerminalForBus(b, sink, context);
        }
    }

    private static void exportTerminalForBus(Bus b, CgmesObjectSink sink, CgmesExportContext context) {
        String bbsTerminals = b.getProperty(PROPERTY_BUSBAR_SECTION_TERMINALS, "");
        if (!bbsTerminals.isEmpty()) {
            for (String bbsTerminal : bbsTerminals.split(",")) {
                exportTerminal(bbsTerminal, true, sink, context);
            }
        }
    }

    private static void exportTerminals(Network network, CgmesObjectSink sink, CgmesExportContext context, SshOldValues oldValues) {
        for (Connectable<?> c : network.getConnectables()) { // TODO write boundary terminals for tie lines from CGMES
            exportTerminals(c, sink, context, oldValues);
        }
        exportTerminalForSwitches(network, sink, context, oldValues);
        exportTerminalForBoundaryLines(network, sink, context);
        // If we are performing an updated export, write recorded busbar section terminals as connected
        if (!context.isExportEquipment()) {
            exportTerminalForBuses(network, sink, context);
        }
    }

    private static void exportTerminals(Connectable<?> c, CgmesObjectSink sink, CgmesExportContext context, SshOldValues oldValues) {
        if (context.isExportedEquipment(c)) {
            if (c instanceof ShuntCompensator shuntCompensator
                && CgmesExportUtil.isEquivalentShuntOutOfService(isEquivalentShunt(shuntCompensator),
                    oldValues.getInt(shuntCompensator, SECTION_COUNT, shuntCompensator.getSectionCount()))) {
                // Equivalent shunts do not have a section count in SSH, SV profiles,
                // the only way to make output consistent with IIDM section count == 0 is to disconnect its terminal
                exportTerminal(CgmesExportUtil.getTerminalId(c.getTerminals().get(0), context), false, sink, context);
            } else {
                for (Terminal t : c.getTerminals()) {
                    exportTerminal(t, sink, context, oldValues);
                }
            }
        }
    }

    private static void exportFictitiousInjections(Network network, CgmesObjectSink sink, CgmesExportContext context) throws XMLStreamException {
        for (VoltageLevel vl : network.getVoltageLevels()) {
            exportFictitiousInjections(vl, sink, context);
        }
    }

    private static void exportFictitiousInjections(VoltageLevel vl, CgmesObjectSink sink, CgmesExportContext context) throws XMLStreamException {
        if (vl.getTopologyKind() == TopologyKind.NODE_BREAKER && !context.isBusBranchExport()) {
            exportNodeBreakerFictitiousInjections(vl, sink, context);
        } else {
            exportBusBranchFictitiousInjections(vl, sink, context);
        }
    }

    private static void exportNodeBreakerFictitiousInjections(VoltageLevel vl, CgmesObjectSink sink, CgmesExportContext context) throws XMLStreamException {
        VoltageLevel.NodeBreakerView nb = vl.getNodeBreakerView();
        for (int node : nb.getNodes()) {
            double p = nb.getFictitiousP0(node);
            double q = nb.getFictitiousQ0(node);
            if (p != 0.0 || q != 0.0) {
                String loadId = context.getNamingStrategy().getCgmesId(refTyped(vl), FICTITIOUS, ref("NCL"), ref(node));
                String terminalId = context.getNamingStrategy().getCgmesId(refTyped(vl), FICTITIOUS, TERMINAL, ref(node));
                exportFictitiousInjection(loadId, terminalId, p, q, sink, context);
            }
        }
    }

    private static void exportBusBranchFictitiousInjections(VoltageLevel vl, CgmesObjectSink sink, CgmesExportContext context) throws XMLStreamException {
        for (Bus b : vl.getBusBreakerView().getBuses()) {
            exportFictitiousInjection(b, sink, context);
        }
    }

    private static void exportFictitiousInjection(Bus b, CgmesObjectSink sink, CgmesExportContext context) throws XMLStreamException {
        double p = b.getFictitiousP0();
        double q = b.getFictitiousQ0();
        if (p != 0.0 || q != 0.0) {
            String loadId = context.getNamingStrategy().getCgmesId(refTyped(b), FICTITIOUS, ref("NCL"));
            String terminalId = context.getNamingStrategy().getCgmesId(refTyped(b), FICTITIOUS, TERMINAL);
            exportFictitiousInjection(loadId, terminalId, p, q, sink, context);
        }
    }

    private static void exportFictitiousInjection(String loadId, String terminalId, double p, double q,
                                                  CgmesObjectSink sink,
                                                  CgmesExportContext context) throws XMLStreamException {
        if (p <= 0) {
            CgmesRecords.EnergySourceSsh s = new CgmesRecords.EnergySourceSsh(loadId, p, q);
            CgmesObject c = s.normalize(cimNamespace(context));
            sink.accept(c);
        } else {
            CgmesRecords.EnergyConsumerSsh s = new CgmesRecords.EnergyConsumerSsh(CgmesNames.NONCONFORM_LOAD, loadId, p, q);
            CgmesObject c = s.normalize(cimNamespace(context));
            sink.accept(c);
        }
        // Terminal connected state (always connected in SSH for fictitious terminals)
        exportTerminal(terminalId, true, sink, context);
    }

    private static void exportEquivalentInjections(Network network, CgmesObjectSink sink, CgmesExportContext context, SshOldValues oldValues) throws XMLStreamException {
        // One equivalent injection for every boundary line
        List<String> exported = new ArrayList<>();

        for (BoundaryLine bl : network.getBoundaryLines(BoundaryLineFilter.ALL)) {
            String equivalentInjectionId = context.getNamingStrategy().getCgmesIdFromProperty(bl, PROPERTY_EQUIVALENT_INJECTION);
            if (!exported.contains(equivalentInjectionId)) {
                exportEquivalentInjection(bl, sink, context, oldValues);
                exported.add(equivalentInjectionId);
            }
        }
    }

    private static void exportEquivalentInjection(BoundaryLine bl, CgmesObjectSink sink, CgmesExportContext context, SshOldValues oldValues) throws XMLStreamException {
        String equivalentInjectionId = context.getNamingStrategy().getCgmesIdFromProperty(bl, PROPERTY_EQUIVALENT_INJECTION);
        CgmesRecords.EquivalentInjectionSsh s = collectEquivalentInjection(bl, equivalentInjectionId, oldValues);
        CgmesObject c = s.normalize(cimNamespace(context));
        sink.accept(c);
    }

    /**
     * Collect the SSH data of the EquivalentInjection of the given boundary line.
     * The events of the generation of the boundary line have the id of the boundary line.
     */
    private static CgmesRecords.EquivalentInjectionSsh collectEquivalentInjection(BoundaryLine bl, String equivalentInjectionId, SshOldValues oldValues) {
        // regulationStatus and regulationTarget are optional,
        // but test cases contain the attributes with disabled and 0
        boolean regulationStatus = false;
        double regulationTarget = 0;
        if (bl.getGeneration() != null) {
            regulationStatus = oldValues.getBoolean(bl, VOLTAGE_REGULATION_ON, bl.getGeneration().isVoltageRegulationOn());
            regulationTarget = oldValues.getDouble(bl, TARGET_V, bl.getGeneration().getTargetV());
        }
        return new CgmesRecords.EquivalentInjectionSsh(
            equivalentInjectionId,
            oldValues.getDouble(bl, P0, bl.getP0()),
            oldValues.getDouble(bl, Q0, bl.getQ0()),
            regulationStatus,
            regulationTarget
        );
    }

    private static void exportTapChangers(Network network, Map<String, List<RegulatingControlView>> regulatingControlViews,
                                          CgmesObjectSink sink, CgmesExportContext context, SshOldValues oldValues) throws XMLStreamException {
        for (TwoWindingsTransformer twt : network.getTwoWindingsTransformers()) {
            exportTapChangers(twt, regulatingControlViews, sink, context, oldValues);
        }
        for (ThreeWindingsTransformer twt : network.getThreeWindingsTransformers()) {
            exportTapChangers(twt, regulatingControlViews, sink, context, oldValues);
        }
    }

    private static void exportTapChangers(TwoWindingsTransformer twt, Map<String, List<RegulatingControlView>> regulatingControlViews,
                                          CgmesObjectSink sink, CgmesExportContext context, SshOldValues oldValues) throws XMLStreamException {
        if (twt.hasPhaseTapChanger()) {
            exportTapChanger(twt, PHASE_TAP_CHANGER, 1, regulatingControlViews, sink, context, oldValues);
        }
        if (twt.hasRatioTapChanger()) {
            exportTapChanger(twt, RATIO_TAP_CHANGER, 1, regulatingControlViews, sink, context, oldValues);
        }
    }

    private static String phaseTapChangerAliasType(TwoWindingsTransformer twt) {
        return twt.getAliasFromType(ALIAS_PHASE_TAP_CHANGER2).isPresent() && twt.getAliasFromType(ALIAS_PHASE_TAP_CHANGER1).isEmpty() ?
            ALIAS_PHASE_TAP_CHANGER2 : ALIAS_PHASE_TAP_CHANGER1;
    }

    private static String ratioTapChangerAliasType(TwoWindingsTransformer twt) {
        return twt.getAliasFromType(ALIAS_RATIO_TAP_CHANGER2).isPresent() && twt.getAliasFromType(ALIAS_RATIO_TAP_CHANGER1).isEmpty() ?
            ALIAS_RATIO_TAP_CHANGER2 : ALIAS_RATIO_TAP_CHANGER1;
    }

    /**
     * The alias type of the phase or ratio tap changer of a two windings transformer, or of the leg endNumber of a three windings transformer.
     */
    private static String tapChangerAliasType(Connectable<?> twt, Part part, int endNumber) {
        if (twt instanceof TwoWindingsTransformer twoWindingsTransformer) {
            return part == PHASE_TAP_CHANGER ? phaseTapChangerAliasType(twoWindingsTransformer) : ratioTapChangerAliasType(twoWindingsTransformer);
        }
        String end = Integer.toString(endNumber);
        return part == PHASE_TAP_CHANGER ? getPhaseTapChangerAliasType(end) : getRatioTapChangerAliasType(end);
    }

    /**
     * Add the view of the regulating control of a tap changer, if it has one.
     * The events of the tap changer have the id of the transformer, and their attributes start with the given prefix.
     */
    private static void addTapChangerView(TapChanger<?, ?, ?, ?> tc, Connectable<?> twt, String attributePrefix, String tapChangerControlId,
                                          Map<String, List<RegulatingControlView>> regulatingControlViews, CgmesExportContext context,
                                          SshOldValues oldValues) {
        if (tc instanceof RatioTapChanger rtc) {
            addRegulatingControlView(rtc, twt, attributePrefix, tapChangerControlId, regulatingControlViews, context, oldValues);
        } else if (tc instanceof PhaseTapChanger ptc) {
            addRegulatingControlView(ptc, twt, attributePrefix, tapChangerControlId, regulatingControlViews, oldValues);
        }
    }

    /**
     * The prefix of the attributes of the events of a tap changer, for example {@code ratioTapChanger.} or {@code phaseTapChanger2.}.
     * The prefix of a tap changer of a three windings transformer contains the number of its leg.
     */
    private static String tapChangerAttributePrefix(Connectable<?> twt, Part part, int endNumber) {
        String leg = twt instanceof ThreeWindingsTransformer ? Integer.toString(endNumber) : "";
        return (part == PHASE_TAP_CHANGER ? PHASE_TAP_CHANGER_ATTRIBUTE : RATIO_TAP_CHANGER_ATTRIBUTE) + leg + ".";
    }

    /**
     * The regulating status of a tap changer. The status of a ratio tap changer is the one of its voltage regulation.
     */
    private static boolean tapChangerRegulating(TapChanger<?, ?, ?, ?> tc, Connectable<?> twt, String attributePrefix, SshOldValues oldValues) {
        if (tc instanceof RatioTapChanger rtc) {
            return OldVoltageRegulation.of(rtc, twt, attributePrefix, oldValues).regulating();
        }
        return oldValues.getBoolean(twt, attributePrefix + PHASE_TAP_CHANGER_REGULATING, tc.isRegulating());
    }

    private static void exportTapChangers(ThreeWindingsTransformer twt, Map<String, List<RegulatingControlView>> regulatingControlViews,
                                          CgmesObjectSink sink, CgmesExportContext context, SshOldValues oldValues) throws XMLStreamException {
        for (ThreeWindingsTransformer.Leg leg : Arrays.asList(twt.getLeg1(), twt.getLeg2(), twt.getLeg3())) {
            int endNumber = leg.getSide().getNum();
            if (leg.hasPhaseTapChanger()) {
                exportTapChanger(twt, PHASE_TAP_CHANGER, endNumber, regulatingControlViews, sink, context, oldValues);
            }
            if (leg.hasRatioTapChanger()) {
                exportTapChanger(twt, RATIO_TAP_CHANGER, endNumber, regulatingControlViews, sink, context, oldValues);
            }
        }
    }

    private static <C extends Connectable<C>> void exportTapChanger(C twt, Part part, int endNumber,
                                                                    Map<String, List<RegulatingControlView>> regulatingControlViews,
                                                                    CgmesObjectSink sink,
                                                                    CgmesExportContext context, SshOldValues oldValues) throws XMLStreamException {
        String defaultType = part == PHASE_TAP_CHANGER ? CgmesNames.PHASE_TAP_CHANGER_TABULAR : CgmesNames.RATIO_TAP_CHANGER;
        TapChanger<?, ?, ?, ?> tc = getTapChanger(twt, part, endNumber);
        String aliasType = tapChangerAliasType(twt, part, endNumber);
        String tapChangerId = context.getNamingStrategy().getCgmesIdFromAlias(twt, aliasType);
        String cgmesTapChangerId = twt.getAliasFromType(aliasType).orElse(null);
        String tapChangerControlId = getTapChangerControlId(twt, part, endNumber, cgmesTapChangerId, context);
        String type = defaultType;
        if (tc instanceof PhaseTapChanger && !context.isExportEquipment()) {
            type = getPhaseTapChangerType(twt, cgmesTapChangerId);
        }

        String attributePrefix = tapChangerAttributePrefix(twt, part, endNumber);
        CgmesRecords.TapChangerSsh s = new CgmesRecords.TapChangerSsh(type, tapChangerId, tapChangerRegulating(tc, twt, attributePrefix, oldValues),
            oldValues.getInt(twt, attributePrefix + TAP_POSITION, tc.getTapPosition()));
        CgmesObject c = s.normalize(cimNamespace(context));
        sink.accept(c);
        addTapChangerView(tc, twt, attributePrefix, tapChangerControlId, regulatingControlViews, context, oldValues);

        // If we are exporting equipment definitions the hidden tap changer will not be exported
        // because it has been included in the model for the only tap changer left in IIDM
        // If we are exporting only SSH, SV, ... we have to write the step we have saved for it
        if (!context.isExportEquipment()) {
            Optional<CgmesTapChanger> hiddenCombinedTapChanger = getHiddenCombinedTapChanger(twt, cgmesTapChangerId);
            if (hiddenCombinedTapChanger.isPresent()) {
                exportHiddenTapChanger(hiddenCombinedTapChanger.get(), defaultType, sink, context);
            }
        }
    }

    /**
     * The phase or ratio tap changer of a two windings transformer, or of the leg endNumber of a three windings transformer.
     */
    private static TapChanger<?, ?, ?, ?> getTapChanger(Connectable<?> twt, Part part, int endNumber) {
        if (twt instanceof ThreeWindingsTransformer threeWindingsTransformer) {
            ThreeWindingsTransformer.Leg leg = threeWindingsTransformer.getLeg(ThreeSides.valueOf(endNumber));
            return part == PHASE_TAP_CHANGER ? leg.getPhaseTapChanger() : leg.getRatioTapChanger();
        }
        TwoWindingsTransformer twoWindingsTransformer = (TwoWindingsTransformer) twt;
        return part == PHASE_TAP_CHANGER ? twoWindingsTransformer.getPhaseTapChanger() : twoWindingsTransformer.getRatioTapChanger();
    }

    private static void exportShuntCompensators(Network network, Map<String, List<RegulatingControlView>> regulatingControlViews,
                                                CgmesObjectSink sink, CgmesExportContext context, SshOldValues oldValues) throws XMLStreamException {
        for (ShuntCompensator shuntCompensator : network.getShuntCompensators()) {
            exportShuntCompensator(shuntCompensator, regulatingControlViews, sink, context, oldValues);
        }
    }

    private static void exportShuntCompensator(ShuntCompensator shuntCompensator, Map<String, List<RegulatingControlView>> regulatingControlViews,
                                               CgmesObjectSink sink, CgmesExportContext context, SshOldValues oldValues) throws XMLStreamException {
        if (isEquivalentShunt(shuntCompensator)) {
            return;
        }

        CgmesRecords.ShuntCompensatorSsh s = collectShuntCompensator(shuntCompensator, context, oldValues);
        CgmesObject c = s.normalize(cimNamespace(context));
        sink.accept(c);

        addRegulatingControlView(shuntCompensator, shuntCompensator, NO_PREFIX, getRegulatingControlId(shuntCompensator, context),
            regulatingControlViews, context, oldValues);
    }

    private static boolean isEquivalentShunt(ShuntCompensator shuntCompensator) {
        return "true".equals(shuntCompensator.getProperty(PROPERTY_IS_EQUIVALENT_SHUNT));
    }

    /**
     * True if the SSH export writes a regulating control for the generator: an EquivalentInjection has none.
     */
    private static boolean hasRegulatingControl(Generator g) {
        String cgmesOriginalClass = g.getProperty(PROPERTY_CGMES_ORIGINAL_CLASS, CgmesNames.SYNCHRONOUS_MACHINE);
        return CgmesNames.EXTERNAL_NETWORK_INJECTION.equals(cgmesOriginalClass) || CgmesNames.SYNCHRONOUS_MACHINE.equals(cgmesOriginalClass);
    }

    /**
     * Collect the SSH data of the given shunt compensator.
     */
    private static CgmesRecords.ShuntCompensatorSsh collectShuntCompensator(ShuntCompensator s, CgmesExportContext context, SshOldValues oldValues) {
        return new CgmesRecords.ShuntCompensatorSsh(
            shuntCompensatorClassName(s.getModelType()),
            context.getNamingStrategy().getCgmesId(s),
            oldValues.getInt(s, SECTION_COUNT, s.getSectionCount()),
            OldVoltageRegulation.of(s, s, NO_PREFIX, oldValues).regulating()
        );
    }

    private static void exportGenerators(Network network, Map<String, List<RegulatingControlView>> regulatingControlViews,
                                         CgmesObjectSink sink, CgmesExportContext context, SshOldValues oldValues) throws XMLStreamException {
        for (Generator g : network.getGenerators()) {
            exportGenerator(g, regulatingControlViews, sink, context, oldValues);
        }
    }

    private static void exportGenerator(Generator g, Map<String, List<RegulatingControlView>> regulatingControlViews,
                                        CgmesObjectSink sink, CgmesExportContext context, SshOldValues oldValues) throws XMLStreamException {
        String cgmesOriginalClass = g.getProperty(PROPERTY_CGMES_ORIGINAL_CLASS, CgmesNames.SYNCHRONOUS_MACHINE);

        switch (cgmesOriginalClass) {
            case CgmesNames.EQUIVALENT_INJECTION -> {
                CgmesRecords.EquivalentInjectionSsh s = collectEquivalentInjection(g, context, oldValues);
                CgmesObject c = s.normalize(cimNamespace(context));
                sink.accept(c);
            }
            case CgmesNames.EXTERNAL_NETWORK_INJECTION -> {
                CgmesRecords.ExternalNetworkInjectionSsh s = collectExternalNetworkInjection(g, context, oldValues);
                CgmesObject c = s.normalize(cimNamespace(context));
                sink.accept(c);
                addRegulatingControlView(g, g, NO_PREFIX, getRegulatingControlId(g, context), regulatingControlViews, context, oldValues);
            }
            case CgmesNames.SYNCHRONOUS_MACHINE -> {
                CgmesRecords.SynchronousMachineSsh s = collectSynchronousMachine(g, context, oldValues);
                CgmesObject c = s.normalize(cimNamespace(context));
                sink.accept(c);
                addRegulatingControlView(g, g, NO_PREFIX, getRegulatingControlId(g, context), regulatingControlViews, context, oldValues);
            }
            default ->
                throw new PowsyblException("Unexpected cgmes equipment " + cgmesOriginalClass);
        }
    }

    private static void exportBatteries(Network network, CgmesObjectSink sink, CgmesExportContext context, SshOldValues oldValues) throws XMLStreamException {
        for (Battery b : network.getBatteries()) {
            exportBattery(b, sink, context, oldValues);
        }
    }

    private static void exportBattery(Battery b, CgmesObjectSink sink, CgmesExportContext context, SshOldValues oldValues) throws XMLStreamException {
        CgmesRecords.SynchronousMachineSsh s = collectSynchronousMachine(b, context, oldValues);
        CgmesObject c = s.normalize(cimNamespace(context));
        sink.accept(c);
    }

    /**
     * Collect the SSH data of the EquivalentInjection of the given generator.
     */
    private static CgmesRecords.EquivalentInjectionSsh collectEquivalentInjection(Generator g, CgmesExportContext context, SshOldValues oldValues) {
        OldVoltageRegulation voltageRegulation = OldVoltageRegulation.of(g, g, NO_PREFIX, oldValues);
        return new CgmesRecords.EquivalentInjectionSsh(
            context.getNamingStrategy().getCgmesId(g),
            -oldValues.getDouble(g, TARGET_P, g.getTargetP()),
            -voltageRegulation.localTargetQ(),
            voltageRegulation.regulating(),
            voltageRegulation.localTargetV()
        );
    }

    /**
     * Collect the SSH data of the ExternalNetworkInjection of the given generator.
     */
    private static CgmesRecords.ExternalNetworkInjectionSsh collectExternalNetworkInjection(Generator g, CgmesExportContext context, SshOldValues oldValues) {
        OldVoltageRegulation voltageRegulation = OldVoltageRegulation.of(g, g, NO_PREFIX, oldValues);
        return new CgmesRecords.ExternalNetworkInjectionSsh(
            context.getNamingStrategy().getCgmesId(g),
            voltageRegulation.regulating(),
            -oldValues.getDouble(g, TARGET_P, g.getTargetP()),
            -voltageRegulation.localTargetQ(),
            referencePriority(g, oldValues)
        );
    }

    /**
     * Collect the SSH data of the SynchronousMachine of the given generator.
     * Each input of the data takes its old value from the given old values, or its live value if it did not change.
     * With {@link SshOldValues#NONE}, the data is the data of the network as it is now.
     */
    static CgmesRecords.SynchronousMachineSsh collectSynchronousMachine(Generator g, CgmesExportContext context, SshOldValues oldValues) {
        OldVoltageRegulation voltageRegulation = OldVoltageRegulation.of(g, g, NO_PREFIX, oldValues);
        double targetP = oldValues.getDouble(g, TARGET_P, g.getTargetP());
        boolean operatingAsCondenser = operatingAsCondenser(voltageRegulation.isRegulatingWithMode(RegulationMode.VOLTAGE),
            voltageRegulation.localTargetV(), voltageRegulation.regulatingTargetQ());
        return new CgmesRecords.SynchronousMachineSsh(
            context.getNamingStrategy().getCgmesId(g),
            voltageRegulation.regulating(),
            -targetP,
            -voltageRegulation.localTargetQ(),
            referencePriority(g, oldValues),
            operatingMode(targetP, calculatedSynchronousMachineKind(g, oldValues), operatingAsCondenser)
        );
    }

    /**
     * The reference priority of an injection. Before the changes, an injection whose ReferencePriorities extension the changes created
     * had the priority 0, which is the priority of an injection without the extension.
     */
    private static int referencePriority(Injection<?> injection, SshOldValues oldValues) {
        return oldValues.getExtensionInt(injection, ReferencePriorities.NAME, REFERENCE_PRIORITY, 0, ReferencePriority.get(injection));
    }

    /**
     * The calculated synchronous machine kind of a generator or a battery, from its limits.
     * Each limit takes its old value from the given old values, or its live value if it did not change.
     * A battery is a condenser for the calculation of its kind.
     */
    private static <I extends ReactiveLimitsHolder & Injection<I>> String calculatedSynchronousMachineKind(I i, SshOldValues oldValues) {
        ReactiveLimits reactiveLimits = oldValues.getObject(i, REACTIVE_LIMITS, ReactiveLimits.class, i.getReactiveLimits());
        boolean condenser = i instanceof Battery || i instanceof Generator generator && generator.isCondenser();
        return obtainCalculatedSynchronousMachineKind(oldValues.getDouble(i, MIN_P, minP(i)), oldValues.getDouble(i, MAX_P, maxP(i)),
            curveOf(reactiveLimits), condenser);
    }

    /**
     * Collect the SSH data of the SynchronousMachine of the given battery.
     */
    private static CgmesRecords.SynchronousMachineSsh collectSynchronousMachine(Battery b, CgmesExportContext context, SshOldValues oldValues) {
        OldVoltageRegulation voltageRegulation = OldVoltageRegulation.of(b, b, NO_PREFIX, oldValues);
        double targetP = oldValues.getDouble(b, TARGET_P, b.getTargetP());
        double regulatingTargetQ = voltageRegulation.regulatingTargetQ();
        boolean operatingAsCondenser = operatingAsCondenser(voltageRegulation.isRegulatingWithMode(RegulationMode.VOLTAGE),
            voltageRegulation.localTargetV(), regulatingTargetQ);
        return new CgmesRecords.SynchronousMachineSsh(
            context.getNamingStrategy().getCgmesId(b),
            voltageRegulation.regulating(),
            -targetP,
            -regulatingTargetQ,
            referencePriority(b, oldValues),
            operatingMode(targetP, calculatedSynchronousMachineKind(b, oldValues), operatingAsCondenser)
        );
    }

    /**
     * The operating mode of a synchronous machine.
     */
    private static String operatingMode(double targetP, String calculatedKind, boolean operatingAsCondenser) {
        if (targetP < 0) {
            return OPERATING_MODE_MOTOR;
        } else if (targetP > 0) {
            return OPERATING_MODE_GENERATOR;
        } else {
            if (operatingAsCondenser && calculatedKind.toLowerCase().contains(OPERATING_MODE_CONDENSER)) {
                return OPERATING_MODE_CONDENSER;
            } else {
                if (calculatedKind.toLowerCase().contains(OPERATING_MODE_GENERATOR)) {
                    return OPERATING_MODE_GENERATOR;
                } else if (calculatedKind.toLowerCase().contains(OPERATING_MODE_MOTOR)) {
                    return OPERATING_MODE_MOTOR;
                } else {
                    return OPERATING_MODE_CONDENSER;
                }
            }
        }
    }

    private static boolean operatingAsCondenser(boolean regulatingVoltage, double localTargetV, double regulatingTargetQ) {
        return regulatingVoltage && !Double.isNaN(localTargetV)
            || !Double.isNaN(regulatingTargetQ) && regulatingTargetQ != 0;
    }

    private static void exportStaticVarCompensators(Network network, Map<String, List<RegulatingControlView>> regulatingControlViews,
                                                    CgmesObjectSink sink, CgmesExportContext context, SshOldValues oldValues) throws XMLStreamException {
        for (StaticVarCompensator svc : network.getStaticVarCompensators()) {
            exportStaticVarCompensator(svc, regulatingControlViews, sink, context, oldValues);
        }
    }

    private static void exportStaticVarCompensator(StaticVarCompensator svc, Map<String, List<RegulatingControlView>> regulatingControlViews,
                                                   CgmesObjectSink sink, CgmesExportContext context, SshOldValues oldValues) throws XMLStreamException {
        CgmesRecords.StaticVarCompensatorSsh s = collectStaticVarCompensator(svc, context, oldValues);
        CgmesObject c = s.normalize(cimNamespace(context));
        sink.accept(c);

        addRegulatingControlView(svc, svc, NO_PREFIX, getRegulatingControlId(svc, context), regulatingControlViews, context, oldValues);
    }

    /**
     * Collect the SSH data of the given static var compensator.
     */
    private static CgmesRecords.StaticVarCompensatorSsh collectStaticVarCompensator(StaticVarCompensator svc, CgmesExportContext context,
                                                                                    SshOldValues oldValues) {
        OldVoltageRegulation voltageRegulation = OldVoltageRegulation.of(svc, svc, NO_PREFIX, oldValues);
        return new CgmesRecords.StaticVarCompensatorSsh(
            context.getNamingStrategy().getCgmesId(svc),
            voltageRegulation.regulating(),
            voltageRegulation.localTargetQ()
        );
    }

    /**
     * Add the view of the control of a phase tap changer, if it has one.
     * The events of the tap changer have the id of the transformer, and their attributes start with the given prefix.
     */
    private static void addRegulatingControlView(PhaseTapChanger ptc, Connectable<?> twt, String attributePrefix, String controlId,
                                                 Map<String, List<RegulatingControlView>> regulatingControlViews, SshOldValues oldValues) {
        // Multiple tap changers can be stored at the same equipment
        // We use the tap changer id as part of the key for storing the tap changer control id
        if (hasTapChangerControlCapability(ptc)) {
            RegulatingControlView rcv = phaseTapChangerControlView(controlId,
                oldValues.getObject(twt, attributePrefix + PHASE_TAP_CHANGER_REGULATION_MODE, PhaseTapChanger.RegulationMode.class, ptc.getRegulationMode()),
                oldValues.getBoolean(twt, attributePrefix + PHASE_TAP_CHANGER_REGULATING, ptc.isRegulating()),
                oldValues.getDouble(twt, attributePrefix + PHASE_TAP_CHANGER_TARGET_DEADBAND, ptc.getTargetDeadband()),
                oldValues.getDouble(twt, attributePrefix + PHASE_TAP_CHANGER_REGULATION_VALUE, ptc.getRegulationValue()));
            regulatingControlViews.computeIfAbsent(controlId, k -> new ArrayList<>()).add(rcv);
        }
    }

    /**
     * The view of the control of a phase tap changer.
     */
    private static RegulatingControlView phaseTapChangerControlView(String controlId, PhaseTapChanger.RegulationMode mode, boolean regulating,
                                                                    double targetDeadband, double regulationValue) {
        return switch (mode) {
            case PhaseTapChanger.RegulationMode.ACTIVE_POWER_CONTROL ->
                new RegulatingControlView(controlId, RegulatingControlType.TAP_CHANGER_CONTROL,
                    true, regulating, targetDeadband, regulationValue, "M");
            case PhaseTapChanger.RegulationMode.CURRENT_LIMITER ->
                new RegulatingControlView(controlId, RegulatingControlType.TAP_CHANGER_CONTROL,
                    true, false, 0.0, 0.0, "M");
        };
    }

    private static void exportHiddenTapChanger(CgmesTapChanger cgmesTc, String defaultType, CgmesObjectSink sink, CgmesExportContext context) throws XMLStreamException {
        CgmesRecords.TapChangerSsh s = new CgmesRecords.TapChangerSsh(Optional.ofNullable(cgmesTc.getType()).orElse(defaultType), cgmesTc.getId(), false,
                cgmesTc.getStep().orElseThrow(() -> new PowsyblException("Non null step expected for tap changer " + cgmesTc.getId())));
        CgmesObject c = s.normalize(cimNamespace(context));
        sink.accept(c);
    }

    private static String getRegulatingControlId(Identifiable<?> identifiable, CgmesExportContext context) {
        return context.getNamingStrategy().getCgmesIdFromProperty(identifiable, PROPERTY_REGULATING_CONTROL);
    }

    /**
     * Add the view of the regulating control of a voltage regulation holder, if it has a voltage regulation.
     *
     * @param identifiable the identifiable of the events of the holder: the holder itself, or the transformer of a ratio tap changer
     * @param attributePrefix the prefix of the attributes of the events: {@link #NO_PREFIX}, or the prefix of a ratio tap changer
     */
    private static void addRegulatingControlView(VoltageRegulationHolder<?> regulationHolder, Identifiable<?> identifiable, String attributePrefix,
                                                 String regulatingControlId, Map<String, List<RegulatingControlView>> regulatingControlViews,
                                                 CgmesExportContext context, SshOldValues oldValues) {
        if (regulationHolder.getVoltageRegulation() != null) {
            OldVoltageRegulation voltageRegulation = OldVoltageRegulation.of(regulationHolder, identifiable, attributePrefix, oldValues);
            // Only discrete regulation holders can have a non-zero deadband
            boolean discrete = regulationHolder instanceof ShuntCompensator || regulationHolder instanceof RatioTapChanger;
            // RatioTapChanger VoltageRegulation is exported to a specialized class
            RegulatingControlType regulatingControlType = regulationHolder instanceof RatioTapChanger
                ? RegulatingControlType.TAP_CHANGER_CONTROL : RegulatingControlType.REGULATING_CONTROL;
            boolean useLocalTargetV = regulationHolder instanceof Generator && context.isExportGeneratorsInLocalRegulationMode();

            // VoltageRegulation Terminal can be left null to force the use of local target instead of the remote one,
            // thus targets should be determined with VoltageRegulationHolder.getRegulatingTargetQ/V
            // The returned targetQ use the sign convention of the regulation holder
            VoltageRegulationValues values = new VoltageRegulationValues(voltageRegulation.regulating(), regulatingControlMode(voltageRegulation.mode()),
                voltageRegulation.targetDeadband(), voltageRegulation.regulatingTargetQ(), voltageRegulation.regulatingTargetV(),
                voltageRegulation.localTargetV());
            RegulatingControlView rcv = voltageRegulationView(regulatingControlId, regulatingControlType, discrete,
                getSignToUseLoadSignConvention(regulationHolder), useLocalTargetV, values);
            regulatingControlViews.computeIfAbsent(regulatingControlId, k -> new ArrayList<>()).add(rcv);
        }
    }

    /**
     * The view of the regulating control of a voltage regulation holder.
     */
    private static RegulatingControlView voltageRegulationView(String regulatingControlId, RegulatingControlType regulatingControlType, boolean discrete,
                                                               int signToUseLoadConvention, boolean useLocalTargetV, VoltageRegulationValues values) {
        double targetValue;
        String targetValueUnitMultiplier;
        if (CgmesNames.REGULATING_CONTROL_REACTIVE_POWER.equals(values.mode())) {
            // Generator, Battery and VscConverterStation are in generator sign convention in IIDM
            // and load sign convention in CGMES
            // We need to negate the target value to convert it to load sign convention for CGMES
            targetValue = signToUseLoadConvention * values.regulatingTargetQ();
            targetValueUnitMultiplier = "M";
        } else if (CgmesNames.REGULATING_CONTROL_VOLTAGE.equals(values.mode())) {
            targetValue = useLocalTargetV ? values.localTargetV() : values.regulatingTargetV();
            targetValueUnitMultiplier = "k";
        } else {
            throw new IllegalStateException("Unexpected regulation mode: " + values.mode());
        }
        return new RegulatingControlView(regulatingControlId, regulatingControlType,
            discrete, values.enabled(), discrete ? values.targetDeadband() : 0.0, targetValue, targetValueUnitMultiplier);
    }

    /**
     * The values of a voltage regulation that its regulating control view uses.
     */
    private record VoltageRegulationValues(boolean enabled, String mode, double targetDeadband,
                                           double regulatingTargetQ, double regulatingTargetV, double localTargetV) {
    }

    /**
     * The values of the voltage regulation of a holder before the changes.
     * Each value is the old value of its first event, or the live value if it did not change.
     * The existence of the voltage regulation and its regulating terminal are not SSH changes, so they are live values.
     * The methods give the results of the methods of {@link VoltageRegulationHolder} with these values.
     */
    private record OldVoltageRegulation(boolean withVoltageRegulation, boolean regulating, RegulationMode mode, boolean regulatingTerminal,
                                        double targetValue, double targetDeadband, double localTargetV, double localTargetQ,
                                        int signToUseLoadConvention) {

        /**
         * @param identifiable the identifiable of the events of the holder: the holder itself, or the transformer of a ratio tap changer
         * @param attributePrefix the prefix of the attributes of the events: {@code NO_PREFIX}, or the prefix of a ratio tap changer
         */
        static OldVoltageRegulation of(VoltageRegulationHolder<?> holder, Identifiable<?> identifiable, String attributePrefix, SshOldValues oldValues) {
            VoltageRegulation voltageRegulation = holder.getVoltageRegulation();
            boolean withVoltageRegulation = voltageRegulation != null;
            return new OldVoltageRegulation(
                withVoltageRegulation,
                withVoltageRegulation && oldValues.getBoolean(identifiable, attributePrefix + REGULATING, voltageRegulation.isRegulating()),
                withVoltageRegulation
                    ? oldValues.getObject(identifiable, attributePrefix + REGULATION_MODE, RegulationMode.class, voltageRegulation.getMode())
                    : null,
                withVoltageRegulation && voltageRegulation.isWithTerminal(),
                withVoltageRegulation
                    ? oldValues.getDouble(identifiable, attributePrefix + TARGET_VALUE, voltageRegulation.getTargetValue())
                    : Double.NaN,
                withVoltageRegulation
                    ? oldValues.getDouble(identifiable, attributePrefix + TARGET_DEADBAND, voltageRegulation.getTargetDeadband())
                    : Double.NaN,
                oldValues.getDouble(identifiable, attributePrefix + LOCAL_TARGET_V, holder.getLocalTargetV()),
                oldValues.getDouble(identifiable, attributePrefix + LOCAL_TARGET_Q, holder.getLocalTargetQ()),
                getSignToUseLoadSignConvention(holder));
        }

        boolean isWithMode(RegulationMode regulationMode) {
            return VoltageRegulationUtils.holderIsWithMode(withVoltageRegulation, mode, regulationMode);
        }

        boolean isRegulatingWithMode(RegulationMode regulationMode) {
            return VoltageRegulationUtils.holderIsRegulatingWithMode(withVoltageRegulation, regulating, mode, regulationMode);
        }

        double regulatingTargetV() {
            boolean voltageMode = isWithMode(RegulationMode.VOLTAGE) || isWithMode(RegulationMode.VOLTAGE_PER_REACTIVE_POWER);
            return VoltageRegulationUtils.holderRegulatingTargetV(voltageMode, regulatingTerminal, targetValue, localTargetV);
        }

        double regulatingTargetQ() {
            return VoltageRegulationUtils.holderRegulatingTargetQ(isWithMode(RegulationMode.REACTIVE_POWER), regulatingTerminal, targetValue,
                localTargetQ, signToUseLoadConvention);
        }
    }

    private static void exportRegulatingControls(Map<String, List<RegulatingControlView>> regulatingControlViews,
                                                 CgmesObjectSink sink, CgmesExportContext context) throws XMLStreamException {
        for (List<RegulatingControlView> views : regulatingControlViews.values()) {
            exportRegulatingControl(combineRegulatingControlViews(views), sink, context);
        }
    }

    private static RegulatingControlView combineRegulatingControlViews(List<RegulatingControlView> rcs) {
        RegulatingControlView combined = rcs.get(0);
        if (rcs.size() > 1 && LOG.isWarnEnabled()) {
            LOG.warn("Multiple views ({}) for regulating control {} are combined", rcs.size(), rcs.get(0).id);
        }
        for (int k = 1; k < rcs.size(); k++) {
            RegulatingControlView current = rcs.get(k);
            if (combinedTargetDeadbandMustBeUpdated(current.targetDeadband, combined.targetDeadband)) {
                combined.targetDeadband = current.targetDeadband;
            }
            if (!combined.discrete && current.discrete) {
                combined.discrete = true;
            }
            if (!combined.controlEnabled && current.controlEnabled) {
                combined.controlEnabled = true;
            }
        }
        return combined;
    }

    private static boolean combinedTargetDeadbandMustBeUpdated(double currentTargetDeadband, double combinedTargetDeadband) {
        return currentTargetDeadband == 0 && (Double.isNaN(combinedTargetDeadband) || combinedTargetDeadband < 0)
                || currentTargetDeadband > 0 && (combinedTargetDeadband == 0 || currentTargetDeadband < combinedTargetDeadband);
    }

    private static void exportRegulatingControl(RegulatingControlView rc, CgmesObjectSink sink, CgmesExportContext context) throws XMLStreamException {
        CgmesRecords.RegulatingControlSsh s = collectRegulatingControl(rc);
        CgmesObject c = s.normalize(cimNamespace(context));
        sink.accept(c);
    }

    /**
     * Collect the SSH data of the given regulating control view.
     */
    private static CgmesRecords.RegulatingControlSsh collectRegulatingControl(RegulatingControlView rc) {
        return new CgmesRecords.RegulatingControlSsh(
            regulatingControlClassname(rc.type),
            rc.id,
            rc.discrete,
            rc.controlEnabled,
            rc.targetDeadband,
            rc.targetValue,
            rc.targetValueUnitMultiplier
        );
    }

    private static String regulatingControlClassname(RegulatingControlType type) {
        if (type == RegulatingControlType.TAP_CHANGER_CONTROL) {
            return "TapChangerControl";
        } else {
            return "RegulatingControl";
        }
    }

    private static void exportSwitchSsh(Switch sw, CgmesObjectSink sink, CgmesExportContext context, SshOldValues oldValues) {
        try {
            CgmesRecords.SwitchSsh s = collectSwitch(sw, context, oldValues);
            CgmesObject c = s.normalize(cimNamespace(context));
            sink.accept(c);
        } catch (XMLStreamException e) {
            throw new UncheckedXmlStreamException(e);
        }
    }

    /**
     * Collect the SSH data of the given switch.
     */
    private static CgmesRecords.SwitchSsh collectSwitch(Switch sw, CgmesExportContext context, SshOldValues oldValues) {
        String switchType = sw.getProperty(PROPERTY_CGMES_ORIGINAL_CLASS);
        String className = switchType != null ? switchType : CgmesExportUtil.switchClassname(sw.getKind());
        return new CgmesRecords.SwitchSsh(
            className,
            context.getNamingStrategy().getCgmesId(sw),
            oldValues.getBoolean(sw, OPEN, sw.isOpen())
        );
    }

    /**
     * Export the connection of a terminal. A bus-breaker terminal records its connection in an event of its connectable.
     * A node-breaker terminal records only beginConnect or beginDisconnect, with no side suffix. Its connection changes with the switches,
     * so the export uses its live connection.
     */
    private static void exportTerminal(Terminal t, CgmesObjectSink sink, CgmesExportContext context, SshOldValues oldValues) {
        boolean connected = oldValues.getBoolean(t.getConnectable(), CONNECTED + attributeSuffix(t.getSide(), t.getTerminalNumber()), t.isConnected());
        exportTerminal(CgmesExportUtil.getTerminalId(t, context), connected, sink, context);
    }

    /**
     * The suffix of the attribute of an event of a terminal: the number of its side, or the number of the terminal, or nothing.
     */
    private static String attributeSuffix(ThreeSides side, TerminalNumber terminalNumber) {
        return (side != null ? Integer.toString(side.getNum()) : "") + (terminalNumber != null ? Integer.toString(terminalNumber.getNum()) : "");
    }

    private static void exportTerminal(String terminalId, boolean connected, CgmesObjectSink sink, CgmesExportContext context) {
        try {
            CgmesRecords.TerminalSsh s = new CgmesRecords.TerminalSsh(terminalId, connected);
            CgmesObject c = s.normalize(cimNamespace(context));
            sink.accept(c);
        } catch (XMLStreamException e) {
            throw new UncheckedXmlStreamException(e);
        }
    }

    private static void exportLoads(Network network, CgmesObjectSink sink, CgmesExportContext context, SshOldValues oldValues) throws XMLStreamException {
        for (Load load : network.getLoads()) {
            exportLoad(load, sink, context, oldValues);
        }
    }

    private static void exportLoad(Load load, CgmesObjectSink sink, CgmesExportContext context, SshOldValues oldValues) throws XMLStreamException {
        if (context.isExportedEquipment(load)) {
            String className = obtainLoadClassName(load, context);
            switch (className) {
                case CgmesNames.ASYNCHRONOUS_MACHINE -> {
                    CgmesRecords.AsynchronousMachineSsh s = collectAsynchronousMachine(load, context, oldValues);
                    CgmesObject c = s.normalize(cimNamespace(context));
                    sink.accept(c);
                }
                case CgmesNames.ENERGY_SOURCE -> {
                    CgmesRecords.EnergySourceSsh s = collectEnergySource(load, context, oldValues);
                    CgmesObject c = s.normalize(cimNamespace(context));
                    sink.accept(c);
                }
                case CgmesNames.ENERGY_CONSUMER, CgmesNames.CONFORM_LOAD, CgmesNames.NONCONFORM_LOAD, CgmesNames.STATION_SUPPLY -> {
                    CgmesRecords.EnergyConsumerSsh s = collectEnergyConsumer(load, className, context, oldValues);
                    CgmesObject c = s.normalize(cimNamespace(context));
                    sink.accept(c);
                }
                default -> throw new PowsyblException("Unexpected class name: " + className);
            }
        }
    }

    /**
     * Collect the SSH data of the AsynchronousMachine of the given load.
     */
    private static CgmesRecords.AsynchronousMachineSsh collectAsynchronousMachine(Load load, CgmesExportContext context, SshOldValues oldValues) {
        double p0 = oldValues.getDouble(load, P0, load.getP0());
        return new CgmesRecords.AsynchronousMachineSsh(
            context.getNamingStrategy().getCgmesId(load),
            p0,
            oldValues.getDouble(load, Q0, load.getQ0()),
            false,
            obtainAsynchronousMachineKind(p0)
        );
    }

    /**
     * Collect the SSH data of the EnergySource of the given load.
     */
    private static CgmesRecords.EnergySourceSsh collectEnergySource(Load load, CgmesExportContext context, SshOldValues oldValues) {
        return new CgmesRecords.EnergySourceSsh(
            context.getNamingStrategy().getCgmesId(load),
            oldValues.getDouble(load, P0, load.getP0()),
            oldValues.getDouble(load, Q0, load.getQ0())
        );
    }

    /**
     * Collect the SSH data of the EnergyConsumer of the given load.
     */
    private static CgmesRecords.EnergyConsumerSsh collectEnergyConsumer(Load load, String className, CgmesExportContext context, SshOldValues oldValues) {
        return new CgmesRecords.EnergyConsumerSsh(
            className,
            context.getNamingStrategy().getCgmesId(load),
            oldValues.getDouble(load, P0, load.getP0()),
            oldValues.getDouble(load, Q0, load.getQ0())
        );
    }

    // if EQ is not exported, the original class name is preserved
    private static String obtainLoadClassName(Load load, CgmesExportContext context) {
        String originalClassName = load.getProperty(PROPERTY_CGMES_ORIGINAL_CLASS);
        return (originalClassName != null && !context.isExportEquipment()) ? originalClassName : CgmesExportUtil.loadClassName(load);
    }

    private static String obtainAsynchronousMachineKind(double p) {
        if (p < 0) {
            return OPERATING_MODE_GENERATOR;
        } else {
            return OPERATING_MODE_MOTOR;
        }
    }

    private static void exportConverters(Network network, CgmesObjectSink sink, CgmesExportContext context, SshOldValues oldValues) throws XMLStreamException {
        for (HvdcConverterStation<?> converterStation : network.getHvdcConverterStations()) {
            exportConverterStation(converterStation, sink, context, oldValues);
        }
        for (LineCommutatedConverter lccConverter : network.getLineCommutatedConverters()) {
            exportAcDcConverter(lccConverter, sink, context, oldValues);
        }
        for (VoltageSourceConverter vscConverter : network.getVoltageSourceConverters()) {
            exportAcDcConverter(vscConverter, sink, context, oldValues);
        }
    }

    private static void exportConverterStation(HvdcConverterStation<?> converterStation, CgmesObjectSink sink, CgmesExportContext context,
                                               SshOldValues oldValues) throws XMLStreamException {
        String converterId = context.getNamingStrategy().getCgmesId(converterStation);
        HvdcLine hvdcLine = converterStation.getHvdcLine();
        boolean rectifier = CgmesExportUtil.isRectifierSide(
            oldValues.getObject(hvdcLine, CONVERTERS_MODE, HvdcLine.ConvertersMode.class, hvdcLine.getConvertersMode()),
            hvdcLine.getConverterStation1().equals(converterStation));
        float otherConverterStationLossFactor = converterStation.getOtherConverterStation()
            .map(other -> oldValues.getFloat(other, LOSS_FACTOR, other.getLossFactor())).orElse(0.0f);
        HvdcConverterValues values = hvdcConverterValues(rectifier,
            oldValues.getDouble(hvdcLine, ACTIVE_POWER_SETPOINT, hvdcLine.getActivePowerSetpoint()),
            oldValues.getFloat(converterStation, LOSS_FACTOR, converterStation.getLossFactor()),
            otherConverterStationLossFactor,
            oldValues.getDouble(hvdcLine, NOMINAL_V, hvdcLine.getNominalV()),
            oldValues.getDouble(hvdcLine, R, hvdcLine.getR()));

        if (converterStation instanceof LccConverterStation lccConverterStation) {
            exportLccConverterStation(lccConverterStation, converterId, rectifier, values, sink, context, oldValues);
        } else if (converterStation instanceof VscConverterStation vscConverterStation) {
            exportVscConverterStation(vscConverterStation, converterId, rectifier, values, sink, context, oldValues);
        }
    }

    /**
     * The SSH values of a converter station of an HVDC line.
     * The loss factor of the station is a float on purpose: its division by 100 is a float division, as in the SSH output.
     */
    private static HvdcConverterValues hvdcConverterValues(boolean rectifier, double activePowerSetpoint, float lossFactor,
                                                           double otherConverterStationLossFactor, double nominalV, double r) {
        if (rectifier) {
            return new HvdcConverterValues(activePowerSetpoint, 0.0, activePowerSetpoint);
        }
        double pDCRectifier = activePowerSetpoint * (1 - otherConverterStationLossFactor / 100);
        double idc = pDCRectifier / nominalV;
        double pDCInverter = -1 * (pDCRectifier - r * idc * idc);
        double poleLoss = lossFactor / 100 * Math.abs(pDCInverter);
        return new HvdcConverterValues(0.0, nominalV - r * idc, pDCInverter + poleLoss);
    }

    /**
     * The target active power at the point of common coupling, the target DC voltage and the active power of a converter station.
     */
    private record HvdcConverterValues(double targetPpcc, double targetUdc, double p) {
    }

    private static void exportLccConverterStation(LccConverterStation lccConverterStation, String converterId, boolean rectifier, HvdcConverterValues values,
                                                  CgmesObjectSink sink, CgmesExportContext context, SshOldValues oldValues) throws XMLStreamException {
        double q = Math.abs(getQfromPowerFactor(values.p(), oldValues.getFloat(lccConverterStation, POWER_FACTOR, lccConverterStation.getPowerFactor())));
        String operatingMode = rectifier ? "rectifier" : "inverter";
        String pPccControl = rectifier ? "activePower" : "dcVoltage";
        CgmesRecords.CsConverterSsh s = new CgmesRecords.CsConverterSsh(converterId, values.targetPpcc(), values.targetUdc(), values.p(), q,
            0.0, 0.0, 0.0, operatingMode, pPccControl);
        CgmesObject c = s.normalize(cimNamespace(context));
        sink.accept(c);
    }

    private static void exportVscConverterStation(VscConverterStation vscConverterStation, String converterId, boolean rectifier, HvdcConverterValues values,
                                                  CgmesObjectSink sink, CgmesExportContext context, SshOldValues oldValues) throws XMLStreamException {
        double targetPpcc = values.targetPpcc();
        double targetUdc = values.targetUdc();
        // The active power of a VSC converter is the one of its regulating terminal
        double p = vscConverterStation.getRegulatingTerminal().getP();
        OldVoltageRegulation voltageRegulation = OldVoltageRegulation.of(vscConverterStation, vscConverterStation, NO_PREFIX, oldValues);
        double q = -voltageRegulation.localTargetQ();
        // The export negates the target reactive power, as the import does
        VsConverterControlValues control = vsConverterControlValues(voltageRegulation.isWithMode(RegulationMode.REACTIVE_POWER),
            voltageRegulation.isWithMode(RegulationMode.VOLTAGE), voltageRegulation.isRegulatingWithMode(RegulationMode.VOLTAGE),
            -voltageRegulation.regulatingTargetQ(), voltageRegulation.regulatingTargetV());
        String pPccControl = rectifier ? "pPcc" : "udc";
        CgmesRecords.VsConverterSsh s = new CgmesRecords.VsConverterSsh(converterId, targetPpcc, targetUdc, p, q, 0.0, 0.0, 0.0,
            control.targetQpcc(), control.targetUpcc(), pPccControl, control.qPccControl());
        CgmesObject c = s.normalize(cimNamespace(context));
        sink.accept(c);
    }

    /**
     * The reactive control values of a VSC converter.
     * The caller gives the target reactive power in the sign convention of the export.
     */
    private static VsConverterControlValues vsConverterControlValues(boolean withReactivePowerMode, boolean withVoltageMode, boolean voltagePccControl,
                                                                     double targetQpcc, double regulatingTargetV) {
        return new VsConverterControlValues(
            withReactivePowerMode ? targetQpcc : 0,
            withVoltageMode ? regulatingTargetV : 0,
            voltagePccControl ? "voltagePcc" : "reactivePcc");
    }

    /**
     * The target reactive power and the target voltage at the point of common coupling, and the reactive control of a VSC converter.
     */
    private record VsConverterControlValues(double targetQpcc, double targetUpcc, String qPccControl) {
    }

    private static void exportDCTerminals(Network network, CgmesObjectSink sink, CgmesExportContext context, SshOldValues oldValues) throws XMLStreamException {
        for (HvdcLine line : network.getHvdcLines()) {
            exportHvdcLineDCTerminals(line, sink, context);
        }
        for (DcConnectable<?> dcConnectable : network.getDcConnectables()) {
            exportDCTerminals(dcConnectable, sink, context, oldValues);
        }
        for (DcSwitch dcSwitch : network.getDcSwitches()) {
            exportDCTerminals(dcSwitch, sink, context, oldValues);
        }
    }

    private static void exportDCTerminals(DcConnectable<?> dcConnectable, CgmesObjectSink sink, CgmesExportContext context,
                                          SshOldValues oldValues) throws XMLStreamException {
        for (DcTerminal dcTerminal : dcConnectable.getDcTerminals()) {
            String dcTerminalId = CgmesExportUtil.getDcTerminalId(dcTerminal, context);
            String className = dcConnectable instanceof AcDcConverter<?> ? CgmesNames.ACDC_CONVERTER_DC_TERMINAL : CgmesNames.DC_TERMINAL;
            ThreeSides side = dcTerminal.getSide() != null ? dcTerminal.getSide().toThreeSides() : null;
            boolean connected = oldValues.getBoolean(dcConnectable, CONNECTED_DC + attributeSuffix(side, dcTerminal.getTerminalNumber()),
                dcTerminal.isConnected());
            exportDCTerminal(dcTerminalId, className, connected, sink, context);
        }
    }

    private static void exportDCTerminals(DcSwitch dcSwitch, CgmesObjectSink sink, CgmesExportContext context, SshOldValues oldValues) throws XMLStreamException {
        boolean connected = !oldValues.getBoolean(dcSwitch, OPEN, dcSwitch.isOpen());
        String dcTerminal1Id = context.getNamingStrategy().getCgmesIdFromAlias(dcSwitch, ALIAS_DC_TERMINAL1);
        exportDCTerminal(dcTerminal1Id, CgmesNames.DC_TERMINAL, connected, sink, context);
        String dcTerminal2Id = context.getNamingStrategy().getCgmesIdFromAlias(dcSwitch, ALIAS_DC_TERMINAL2);
        exportDCTerminal(dcTerminal2Id, CgmesNames.DC_TERMINAL, connected, sink, context);
    }

    private static void exportHvdcLineDCTerminals(HvdcLine line, CgmesObjectSink sink, CgmesExportContext context) throws XMLStreamException {
        String acdcConverterDcTerminal1 = context.getNamingStrategy().getCgmesIdFromAlias(line.getConverterStation1(), ALIAS_DC_TERMINAL1);
        exportDCTerminal(acdcConverterDcTerminal1, CgmesNames.ACDC_CONVERTER_DC_TERMINAL, true, sink, context);
        String acdcConverterDcTerminal1G = context.getNamingStrategy().getCgmesIdFromAlias(line.getConverterStation1(), ALIAS_DC_TERMINAL2);
        exportDCTerminal(acdcConverterDcTerminal1G, CgmesNames.ACDC_CONVERTER_DC_TERMINAL, true, sink, context);

        String acdcConverterDcTerminal2 = context.getNamingStrategy().getCgmesIdFromAlias(line.getConverterStation2(), ALIAS_DC_TERMINAL1);
        exportDCTerminal(acdcConverterDcTerminal2, CgmesNames.ACDC_CONVERTER_DC_TERMINAL, true, sink, context);
        String acdcConverterDcTerminal2G = context.getNamingStrategy().getCgmesIdFromAlias(line.getConverterStation1(), ALIAS_DC_TERMINAL2);
        exportDCTerminal(acdcConverterDcTerminal2G, CgmesNames.ACDC_CONVERTER_DC_TERMINAL, true, sink, context);

        String dcTerminal1 = context.getNamingStrategy().getCgmesIdFromAlias(line, ALIAS_DC_TERMINAL1);
        exportDCTerminal(dcTerminal1, CgmesNames.DC_TERMINAL, true, sink, context);
        String dcTerminal1G = context.getNamingStrategy().getCgmesId(refTyped(line), DC_TERMINAL, ref("1G"));
        exportDCTerminal(dcTerminal1G, CgmesNames.DC_TERMINAL, true, sink, context);

        String dcTerminal2 = context.getNamingStrategy().getCgmesIdFromAlias(line, ALIAS_DC_TERMINAL2);
        exportDCTerminal(dcTerminal2, CgmesNames.DC_TERMINAL, true, sink, context);
        String dcTerminal2G = context.getNamingStrategy().getCgmesId(refTyped(line), DC_TERMINAL, ref("2G"));
        exportDCTerminal(dcTerminal2G, CgmesNames.DC_TERMINAL, true, sink, context);
    }

    private static void exportDCTerminal(String terminalId, String className, boolean connected, CgmesObjectSink sink, CgmesExportContext context) throws XMLStreamException {
        CgmesRecords.DCTerminalSsh s = new CgmesRecords.DCTerminalSsh(className, terminalId, connected);
        CgmesObject c = s.normalize(cimNamespace(context));
        sink.accept(c);
    }

    private static double getQfromPowerFactor(double p, double powerFactor) {
        if (powerFactor == 0.0) {
            return 0.0;
        }
        return p * Math.sqrt((1 - powerFactor * powerFactor) / (powerFactor * powerFactor));
    }

    private static void exportGeneratingUnitsParticitationFactors(Network network, CgmesObjectSink sink, CgmesExportContext context,
                                                                  SshOldValues oldValues) throws XMLStreamException {
        // Multiple generators may share the same generation unit,
        // we will choose the participation factor from the last generator that references the generating unit
        // We only consider generators and batteries that have participation factors
        Map<String, CgmesRecords.GeneratingUnitSsh> generatingUnits = new HashMap<>();
        for (Generator g : network.getGenerators()) {
            CgmesRecords.GeneratingUnitSsh gu = collectGeneratingUnit(g, context, oldValues);
            if (gu != null) {
                generatingUnits.put(gu.rdfId(), gu);
            }
        }
        for (Battery b : network.getBatteries()) {
            CgmesRecords.GeneratingUnitSsh gu = collectGeneratingUnit(b, context, oldValues);
            if (gu != null) {
                generatingUnits.put(gu.rdfId(), gu);
            }
        }
        for (CgmesRecords.GeneratingUnitSsh s : generatingUnits.values()) {
            CgmesObject c = s.normalize(cimNamespace(context));
            sink.accept(c);
        }
    }

    private static <I extends ReactiveLimitsHolder & Injection<I>> void exportGeneratingUnit(I i, CgmesObjectSink sink, CgmesExportContext context,
                                                                                             SshOldValues oldValues) throws XMLStreamException {
        CgmesRecords.GeneratingUnitSsh s = collectGeneratingUnit(i, context, oldValues);
        if (s != null) {
            CgmesObject c = s.normalize(cimNamespace(context));
            sink.accept(c);
        }
    }

    /**
     * Collect the SSH data of the GeneratingUnit of the given generator or battery, or null if it has no participation factor.
     * Each input of the data takes its old value from the given old values, or its live value if it did not change.
     * With {@link SshOldValues#NONE}, the data is the data of the network as it is now.
     */
    static <I extends ReactiveLimitsHolder & Injection<I>> CgmesRecords.GeneratingUnitSsh collectGeneratingUnit(I i, CgmesExportContext context,
                                                                                                             SshOldValues oldValues) {
        String kind = synchronousMachineKind(i, calculatedSynchronousMachineKind(i, oldValues));
        // The export does not read the participation factor of a condenser, because the SSH does not contain its GeneratingUnit
        Double participationFactor = OPERATING_MODE_CONDENSER.equals(kind) ? null : participationFactor(i, oldValues);
        if (participationFactor == null) {
            return null;
        }
        return new CgmesRecords.GeneratingUnitSsh(
            generatingUnitClassname(i),
            context.getNamingStrategy().getCgmesIdFromProperty(i, PROPERTY_GENERATING_UNIT),
            participationFactor
        );
    }

    /**
     * The participation factor of a generator or a battery: the one of its ActivePowerControl extension,
     * else the one of its normal participation factor property, else null.
     * If the changes created the ActivePowerControl extension, the participation factor before the changes is the one of the property.
     * Without the property, the GeneratingUnit did not exist before the changes, so the old value is unknown.
     */
    private static <I extends ReactiveLimitsHolder & Injection<I>> Double participationFactor(I i, SshOldValues oldValues) {
        ActivePowerControl<I> activePowerControl = i.getExtension(ActivePowerControl.class);
        if (activePowerControl != null && !oldValues.isExtensionCreated(i, ActivePowerControl.NAME)) {
            return oldValues.getExtensionDouble(i, ActivePowerControl.NAME, PARTICIPATION_FACTOR, activePowerControl.getParticipationFactor());
        }
        if (i.hasProperty(PROPERTY_NORMAL_PF)) {
            return Double.parseDouble(i.getProperty(PROPERTY_NORMAL_PF));
        }
        if (activePowerControl != null) {
            throw new SshOldValues.UnknownOldValueException("The changes created the ActivePowerControl of " + i.getId()
                + ", so its GeneratingUnit did not exist before the changes");
        }
        return null;
    }

    private static double minP(Injection<?> injection) {
        return injection instanceof Battery battery ? battery.getMinP() : ((Generator) injection).getMinP();
    }

    private static double maxP(Injection<?> injection) {
        return injection instanceof Battery battery ? battery.getMaxP() : ((Generator) injection).getMaxP();
    }

    private static String generatingUnitClassname(Injection<?> i) {
        if (i instanceof Generator generator) {
            EnergySource energySource = generator.getEnergySource();
            if (energySource == EnergySource.HYDRO) {
                return "HydroGeneratingUnit";
            } else if (energySource == EnergySource.NUCLEAR) {
                return "NuclearGeneratingUnit";
            } else if (energySource == EnergySource.SOLAR) {
                return "SolarGeneratingUnit";
            } else if (energySource == EnergySource.THERMAL) {
                return "ThermalGeneratingUnit";
            } else if (energySource == EnergySource.WIND) {
                return "WindGeneratingUnit";
            } else {
                return "GeneratingUnit";
            }
        }
        if (i instanceof Battery) {
            return "HydroGeneratingUnit"; // TODO export battery differently in CGMES 3.0
        }
        throw new PowsyblException("Unexpected class for " + i.getId() + " using generating units: " + i.getClass());
    }

    private static void exportControlAreas(Network network, CgmesObjectSink sink, CgmesExportContext context, SshOldValues oldValues) throws XMLStreamException {
        for (Area area : network.getAreas()) {
            exportControlArea(area, sink, context, oldValues);
        }
    }

    private static void exportControlArea(Area controlArea, CgmesObjectSink sink, CgmesExportContext context, SshOldValues oldValues) throws XMLStreamException {
        if (!CgmesNames.CONTROL_AREA_TYPE_KIND_INTERCHANGE.equals(controlArea.getAreaType())) {
            return;
        }
        CgmesRecords.ControlAreaSsh s = collectControlArea(controlArea, context, oldValues);
        CgmesObject c = s.normalize(cimNamespace(context));
        sink.accept(c);
    }

    /**
     * Collect the SSH data of the ControlArea of the given area.
     * The events of the interchange target give NaN for an area without interchange target.
     */
    private static CgmesRecords.ControlAreaSsh collectControlArea(Area controlArea, CgmesExportContext context, SshOldValues oldValues) {
        String areaId = context.getNamingStrategy().getCgmesId(controlArea.getId());
        double netInterchange = oldValues.getDouble(controlArea, INTERCHANGE_TARGET, controlArea.getInterchangeTarget().orElse(Double.NaN));
        Double pTolerance = null;
        if (controlArea.hasProperty("pTolerance")) {
            pTolerance = Double.parseDouble(controlArea.getProperty("pTolerance"));
        }
        return new CgmesRecords.ControlAreaSsh(areaId, netInterchange, pTolerance);
    }

    private static void exportAcDcConverter(AcDcConverter<?> converter, CgmesObjectSink sink, CgmesExportContext context,
                                            SshOldValues oldValues) throws XMLStreamException {
        String converterId = context.getNamingStrategy().getCgmesId(converter);
        AcDcConverter.ControlMode controlMode = oldValues.getObject(converter, CONTROL_MODE, AcDcConverter.ControlMode.class, converter.getControlMode());
        AcDcConverterValues values = acDcConverterValues(controlMode,
            oldValues.getDouble(converter, TARGET_P, converter.getTargetP()),
            oldValues.getDouble(converter, TARGET_VDC, converter.getTargetVdc()),
            converter.getPccTerminal().getP());
        if (converter instanceof LineCommutatedConverter lcc) {
            exportLineCommutatedConverter(lcc, converterId, controlMode, values, sink, context);
        } else if (converter instanceof VoltageSourceConverter vsc) {
            exportVoltageSourceConverter(vsc, converterId, controlMode, values, sink, context, oldValues);
        }
    }

    /**
     * The SSH values of an AC/DC converter of the detailed DC model.
     */
    private static AcDcConverterValues acDcConverterValues(AcDcConverter.ControlMode controlMode, double targetP, double targetVdc, double p) {
        return new AcDcConverterValues(
            controlMode == AcDcConverter.ControlMode.P_PCC ? targetP : 0.0,
            controlMode == AcDcConverter.ControlMode.V_DC ? targetVdc : 0.0,
            p);
    }

    /**
     * The target active power at the point of common coupling, the target DC voltage and the active power of an AC/DC converter.
     */
    private record AcDcConverterValues(double targetPpcc, double targetUdc, double p) {
    }

    private static void exportLineCommutatedConverter(LineCommutatedConverter lcc, String converterId, AcDcConverter.ControlMode controlMode,
                                                      AcDcConverterValues values, CgmesObjectSink sink, CgmesExportContext context) throws XMLStreamException {
        double q = lcc.getPccTerminal().getQ();
        String operatingMode = values.targetPpcc() > 0.0 ? "rectifier" : "inverter";
        String pPccControl = controlMode == AcDcConverter.ControlMode.P_PCC ? "activePower" : "dcVoltage";
        CgmesRecords.CsConverterSsh s = new CgmesRecords.CsConverterSsh(converterId, values.targetPpcc(), values.targetUdc(), values.p(), q,
            0.0, 0.0, 0.0, operatingMode, pPccControl);
        CgmesObject c = s.normalize(cimNamespace(context));
        sink.accept(c);
    }

    private static void exportVoltageSourceConverter(VoltageSourceConverter vsc, String converterId, AcDcConverter.ControlMode controlMode,
                                                     AcDcConverterValues values, CgmesObjectSink sink, CgmesExportContext context,
                                                     SshOldValues oldValues) throws XMLStreamException {
        OldVoltageRegulation voltageRegulation = OldVoltageRegulation.of(vsc, vsc, NO_PREFIX, oldValues);
        VsConverterControlValues control = vsConverterControlValues(voltageRegulation.isWithMode(RegulationMode.REACTIVE_POWER),
            voltageRegulation.isWithMode(RegulationMode.VOLTAGE), voltageRegulation.isWithMode(RegulationMode.VOLTAGE),
            voltageRegulation.regulatingTargetQ(), voltageRegulation.regulatingTargetV());
        String pPccControl = controlMode == AcDcConverter.ControlMode.P_PCC ? "pPcc" : "udc";
        CgmesRecords.VsConverterSsh s = new CgmesRecords.VsConverterSsh(
            converterId,
            values.targetPpcc(),
            values.targetUdc(),
            values.p(),
            voltageRegulation.localTargetQ(),
            0.0,
            0.0,
            0.0,
            control.targetQpcc(),
            control.targetUpcc(),
            pPccControl,
            control.qPccControl()
        );
        CgmesObject c = s.normalize(cimNamespace(context));
        sink.accept(c);
    }

    /**
     * Get the CIM namespace of the export, for the enumeration values of the SSH records.
     */
    private static String cimNamespace(CgmesExportContext context) {
        return context.getCim().getNamespace();
    }

    private enum RegulatingControlType {
        REGULATING_CONTROL, TAP_CHANGER_CONTROL
    }

    static class RegulatingControlView {
        String id;
        RegulatingControlType type;
        boolean discrete;
        boolean controlEnabled;
        double targetDeadband;
        double targetValue;
        String targetValueUnitMultiplier;

        RegulatingControlView(String id, RegulatingControlType type, boolean discrete, boolean controlEnabled,
                              double targetDeadband, double targetValue, String targetValueUnitMultiplier) {
            this.id = id;
            this.type = type;
            this.discrete = discrete;
            this.controlEnabled = controlEnabled;
            this.targetDeadband = targetDeadband;
            this.targetValue = targetValue;
            this.targetValueUnitMultiplier = targetValueUnitMultiplier;
        }
    }
}
