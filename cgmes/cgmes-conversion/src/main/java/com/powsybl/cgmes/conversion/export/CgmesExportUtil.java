/**
 * Copyright (c) 2020, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.conversion.export;

import com.google.re2j.Pattern;
import com.powsybl.cgmes.conversion.CgmesReports;
import com.powsybl.cgmes.conversion.elements.dc.DCEquipment;
import com.powsybl.cgmes.conversion.naming.CgmesObjectReference;
import com.powsybl.cgmes.conversion.naming.CgmesObjectReference.Part;
import com.powsybl.cgmes.extensions.CgmesTapChanger;
import com.powsybl.cgmes.extensions.CgmesTapChangers;
import com.powsybl.cgmes.extensions.CgmesTopologyKind;
import com.powsybl.cgmes.model.CgmesMetadataModel;
import com.powsybl.cgmes.model.CgmesNames;
import com.powsybl.cgmes.model.CgmesSubset;
import com.powsybl.commons.PowsyblException;
import com.powsybl.iidm.network.*;
import com.powsybl.iidm.network.extensions.LoadDetail;
import com.powsybl.iidm.network.regulation.RegulationMode;
import com.powsybl.iidm.network.regulation.VoltageRegulation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.powsybl.cgmes.conversion.Conversion.*;
import static com.powsybl.cgmes.conversion.elements.transformers.AbstractTransformerConversion.getCgmesTapChanger;
import static com.powsybl.cgmes.conversion.naming.CgmesObjectReference.Part.DC_CONVERTER_UNIT;
import static com.powsybl.cgmes.conversion.naming.CgmesObjectReference.Part.REGULATING_CONTROL;
import static com.powsybl.cgmes.conversion.naming.CgmesObjectReference.ref;
import static com.powsybl.cgmes.conversion.naming.CgmesObjectReference.refTyped;
import static com.powsybl.cgmes.model.CgmesNames.*;
import static com.powsybl.cgmes.model.CgmesNamespace.DM_NAMESPACE;
import static com.powsybl.cgmes.model.CgmesNamespace.MD_NAMESPACE;
import static com.powsybl.cgmes.model.CgmesNamespace.RDF_NAMESPACE;

/**
 * @author Miora Ralambotiana {@literal <miora.ralambotiana at rte-france.com>}
 */
public final class CgmesExportUtil {

    private CgmesExportUtil() {
    }

    // Avoid trailing zeros and format always using US locale

    private static final DecimalFormatSymbols DOUBLE_FORMAT_SYMBOLS = new DecimalFormatSymbols(Locale.US);
    private static final DecimalFormat DOUBLE_FORMAT = new DecimalFormat("0.##############", DOUBLE_FORMAT_SYMBOLS);
    private static final DecimalFormat SCIENTIFIC_FORMAT = new DecimalFormat("0.######E0", DOUBLE_FORMAT_SYMBOLS);
    private static final DateTimeFormatter DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyy-MM-dd'T'HH:mm:ssXXX").withZone(ZoneOffset.UTC);

    private static final Pattern CIM_MRID_PATTERN = Pattern.compile("(?i)_?[a-f\\d]{8}-[a-f\\d]{4}-[a-f\\d]{4}-[a-f\\d]{4}-[a-f\\d]{12}");
    private static final Pattern URN_UUID_PATTERN = Pattern.compile("(?i)urn:uuid:[a-f\\d]{8}-[a-f\\d]{4}-[a-f\\d]{4}-[a-f\\d]{4}-[a-f\\d]{12}");
    private static final Pattern ENTSOE_BD_EXCEPTIONS_PATTERN1 = Pattern.compile("(?i)[a-f\\d]{8}-[a-f\\d]{4}-[a-f\\d]{4}-[a-f\\d]{4}-[a-f\\d]{7}");
    private static final Pattern ENTSOE_BD_EXCEPTIONS_PATTERN2 = Pattern.compile("(?i)[a-f\\d]{8}[a-f\\d]{4}[a-f\\d]{4}[a-f\\d]{4}[a-f\\d]{12}");

    private static double fixValue(double value, double defaultValue) {
        return Double.isNaN(value) ? defaultValue : value;
    }

    public static String format(double value) {
        return format(value, 0.0); // disconnected equipment in general, a bit dangerous.
    }

    public static String format(double value, double defaultValue) {
        // Always use scientific format for extreme values
        if (value >= Float.MAX_VALUE || value <= -Float.MAX_VALUE) {
            // CIMXML expects xsd:float values
            float value1 = value >= Float.MAX_VALUE ? Float.MAX_VALUE : -Float.MAX_VALUE;
            return scientificFormat(value1, defaultValue);
        }
        return DOUBLE_FORMAT.format(fixValue(value, defaultValue));
    }

    public static String scientificFormat(double value, double defaultValue) {
        return SCIENTIFIC_FORMAT.format(fixValue(value, defaultValue));
    }

    public static String format(int value) {
        return String.valueOf(value);
    }

    public static boolean isValidCimMasterRID(String id) {
        return CIM_MRID_PATTERN.matcher(id).matches()
                || URN_UUID_PATTERN.matcher(id).matches()
                || ENTSOE_BD_EXCEPTIONS_PATTERN1.matcher(id).matches()
                || ENTSOE_BD_EXCEPTIONS_PATTERN2.matcher(id).matches();
    }

    public static String getUniqueRandomId() {
        return UUID.randomUUID().toString();
    }

    public static void writeRdfRoot(CgmesExportContext context, XMLStreamWriter writer) throws XMLStreamException {
        writer.setPrefix(context.getCim().getEuPrefix(), context.getCim().getEuNamespace());
        writer.setPrefix("rdf", RDF_NAMESPACE);
        writer.setPrefix("cim", context.getCim().getNamespace());
        writer.setPrefix("md", MD_NAMESPACE);
        writer.writeStartElement(RDF_NAMESPACE, "RDF");
        writer.writeNamespace(context.getCim().getEuPrefix(), context.getCim().getEuNamespace());
        writer.writeNamespace("rdf", RDF_NAMESPACE);
        writer.writeNamespace("cim", context.getCim().getNamespace());
        writer.writeNamespace("md", MD_NAMESPACE);
    }

    public static void initializeModelId(Network network, CgmesMetadataModel model, CgmesExportContext context) {
        // The ref to build a unique model id must contain:
        // the network, the subset (EQ, SSH, SV, ...), the time of the scenario, the version, the business process and the FULL_MODEL part
        // If we use name-based UUIDs this ensures that the UUID for the model will be specific enough
        CgmesObjectReference[] modelRef = {
            refTyped(network),
            ref(model.getSubset()),
            ref(DATE_TIME_FORMATTER.format(context.getScenarioTime())),
            ref(String.valueOf(model.getVersion())),
            ref(context.getBusinessProcess()),
            Part.FULL_MODEL};
        String modelId = "urn:uuid:" + context.getNamingStrategy().getCgmesId(modelRef);
        model.setId(modelId);
    }

    public static void writeModelDescription(Network network, CgmesSubset subset, XMLStreamWriter writer, CgmesMetadataModel modelDescription, CgmesExportContext context) throws XMLStreamException {
        writeModelStart(MD_NAMESPACE, "FullModel", network, subset, writer, modelDescription, context);
        writer.writeEndElement();
    }

    /**
     * Write the start of the DifferenceModel element and the network metadata, in accordance with IEC-61970-552.
     * The caller writes the containers of the differences and the end of the element.
     */
    public static void writeDifferenceModelStart(Network network, CgmesSubset subset, XMLStreamWriter writer, CgmesMetadataModel modelDescription,
                                                 CgmesExportContext context) throws XMLStreamException {
        writeModelStart(DM_NAMESPACE, "DifferenceModel", network, subset, writer, modelDescription, context);
    }

    private static void writeModelStart(String namespace, String elementName, Network network, CgmesSubset subset, XMLStreamWriter writer,
                                        CgmesMetadataModel modelDescription, CgmesExportContext context) throws XMLStreamException {
        if (modelDescription.getId() == null || modelDescription.getId().isEmpty()) {
            initializeModelId(network, modelDescription, context);
        }
        writer.writeStartElement(namespace, elementName);
        writer.writeAttribute(RDF_NAMESPACE, CgmesNames.ABOUT, modelDescription.getId());
        // Report the exported CGMES model identifiers
        CgmesReports.exportedModelIdentifierReport(
                context.getReportNode(),
                modelDescription.getId(),
                subset.getIdentifier(),
                network.getId()
        );
        writeAttribute(MD_NAMESPACE, CgmesNames.SCENARIO_TIME, DATE_TIME_FORMATTER.format(context.getScenarioTime()), writer);
        ZonedDateTime created = context.getModelCreated() != null ? context.getModelCreated() : ZonedDateTime.now();
        writeAttribute(MD_NAMESPACE, CgmesNames.CREATED, DATE_TIME_FORMATTER.format(created), writer);
        if (modelDescription.getDescription() != null) {
            writeAttribute(MD_NAMESPACE, CgmesNames.DESCRIPTION, modelDescription.getDescription(), writer);
        }
        writeAttribute(MD_NAMESPACE, CgmesNames.VERSION, format(modelDescription.getVersion()), writer);
        for (String dependentOn : modelDescription.getDependentOn()) {
            writeResource(MD_NAMESPACE, CgmesNames.DEPENDENT_ON, dependentOn, writer);
        }
        for (String supersedes : modelDescription.getSupersedes()) {
            writeResource(MD_NAMESPACE, CgmesNames.SUPERSEDES, supersedes, writer);
        }
        if (subset == CgmesSubset.EQUIPMENT && context.getTopologyKind() == CgmesTopologyKind.NODE_BREAKER && context.getCimVersion() == 16) {
            // From CGMES 3 EquipmentOperation is not required to write operational limits, connectivity nodes
            modelDescription.addProfiles(List.of(context.getCim().getProfileUri("EQ_OP")));
        }
        for (String profile : modelDescription.getProfiles()) {
            writeAttribute(MD_NAMESPACE, CgmesNames.PROFILE, profile, writer);
        }
        writeAttribute(MD_NAMESPACE, CgmesNames.MODELING_AUTHORITY_SET, modelDescription.getModelingAuthoritySet(), writer);
    }

    private static String toRdfId(String id, CgmesExportContext context) {
        // Handling ids: if received id is not prefixed by "_", add it to make it a valid RDF:Id
        // We have to be careful with "resource" and "about" references, and apply the same conversions
        // Encode IDs to be URL compatible (prevent issues when importing)
        return context.encode(id.startsWith("_") ? id : "_" + id);
    }

    public static String toRdfAbout(String id, CgmesExportContext context) {
        return "#" + toRdfId(id, context);
    }

    private static String toMasterResourceId(String id, CgmesExportContext context) {
        // Handling ids: if received id is prefixed by "_", remove it. Assuming it was added to comply with URN rules
        return context.encode(id.startsWith("_") ? id.substring(1) : id);
    }

    public static String getValidName(String name) {
        // In CGMES, name shouldn't be longer than 32 characters.
        if (name.length() > 32) {
            return name.substring(0, 32);
        }
        return name;
    }

    public static void writeStartId(String className, String id, boolean writeMasterResourceId, XMLStreamWriter writer, CgmesExportContext context) throws XMLStreamException {
        String namespace = context.getCim().getNamespace();
        writer.writeStartElement(namespace, className);
        // Writing mRID was optional in CIM 16, but is required since CIM 100
        // Only classes extending IdentifiedObject have an mRID
        // points of tables and curve data objects do not have mRID, although they have an RDF:ID
        writer.writeAttribute(RDF_NAMESPACE, CgmesNames.ID, toRdfId(id, context));
        if (writeMasterResourceId && context.getCim().getVersion() >= 100) {
            writeAttribute(namespace, CgmesNames.MRID, toMasterResourceId(id, context), writer);
        }
    }

    public static void writeStartAbout(String className, String id, XMLStreamWriter writer, CgmesExportContext context) throws XMLStreamException {
        writer.writeStartElement(context.getCim().getNamespace(), className);
        writer.writeAttribute(RDF_NAMESPACE, CgmesNames.ABOUT, toRdfAbout(id, context));
    }

    public static void writeAttribute(String namespace, String attributeName, String attributeValue, XMLStreamWriter writer) throws XMLStreamException {
        writer.writeStartElement(namespace, attributeName);
        writer.writeCharacters(attributeValue);
        writer.writeEndElement();
    }

    public static void writeResource(String namespace, String resourceName, String resourceValue, XMLStreamWriter writer) throws XMLStreamException {
        writer.writeEmptyElement(namespace, resourceName);
        writer.writeAttribute(RDF_NAMESPACE, CgmesNames.RESOURCE, resourceValue);
    }

    public static void writeEnd(XMLStreamWriter writer) throws XMLStreamException {
        writer.writeEndElement();
    }

    public static String loadClassName(Load load) {
        String originalClassName = load.getProperty(PROPERTY_CGMES_ORIGINAL_CLASS, "undefined");
        double p0 = load.getP0();
        LoadDetail loadDetail = load.getExtension(LoadDetail.class);
        if (originalClassName.equals(CgmesNames.ASYNCHRONOUS_MACHINE)
                || originalClassName.equals(CgmesNames.SV_INJECTION)
                || originalClassName.equals(CgmesNames.ENERGY_SOURCE) && p0 <= 0.0
                || originalClassName.equals(CgmesNames.ENERGY_CONSUMER) && p0 >= 0.0 && !isConformLoad(loadDetail) && !isNonConformLoad(loadDetail)
                || originalClassName.equals(CgmesNames.CONFORM_LOAD) && p0 >= 0.0 && !isNonConformLoad(loadDetail)
                || originalClassName.equals(CgmesNames.NONCONFORM_LOAD) && p0 >= 0.0 && !isConformLoad(loadDetail)
                || originalClassName.equals(CgmesNames.STATION_SUPPLY) && p0 >= 0.0 && !isConformLoad(loadDetail) && !isNonConformLoad(loadDetail)) {
            return originalClassName;
        }
        return calculatedLoadClassName(p0, loadDetail);
    }

    private static String calculatedLoadClassName(double p0, LoadDetail loadDetail) {
        // As negative loads are not allowed, they are modeled as energy source.
        // Note that negative loads can be the result of network reduction and could be modeled
        // as equivalent injections.
        return p0 < 0 ? CgmesNames.ENERGY_SOURCE : loadDetailClassName(loadDetail);
    }

    public static String loadDetailClassName(LoadDetail loadDetail) {
        if (loadDetail != null) {
            if (isConformLoad(loadDetail)) {
                return CgmesNames.CONFORM_LOAD;
            } else if (isNonConformLoad(loadDetail)) {
                return CgmesNames.NONCONFORM_LOAD;
            } else {
                return CgmesNames.NONCONFORM_LOAD;
            }
        }
        LOG.warn("It is not possible to determine the type of load");
        return CgmesNames.ENERGY_CONSUMER;
    }

    private static boolean isConformLoad(LoadDetail loadDetail) {
        // Conform load if fixed part is zero and variable part is non-zero
        return loadDetail != null
                && loadDetail.getFixedActivePower() == 0
                && loadDetail.getFixedReactivePower() == 0
                && (loadDetail.getVariableActivePower() != 0 || loadDetail.getVariableReactivePower() != 0);
    }

    private static boolean isNonConformLoad(LoadDetail loadDetail) {
        // NonConform load if fixed part is non-zero and variable part is all zero
        return loadDetail != null
                && loadDetail.getVariableActivePower() == 0
                && loadDetail.getVariableReactivePower() == 0
                && (loadDetail.getFixedActivePower() != 0 || loadDetail.getFixedReactivePower() != 0);
    }

    public static boolean hasDifferentTNsAtBothEnds(Switch sw) {
        // The exported Topological Nodes come from IIDM bus/breaker view buses
        Bus bus1 = sw.getVoltageLevel().getBusBreakerView().getBus1(sw.getId());
        Bus bus2 = sw.getVoltageLevel().getBusBreakerView().getBus2(sw.getId());
        return bus1 != bus2;
    }

    public static String switchClassname(SwitchKind kind) {
        return switch (kind) {
            case BREAKER -> "Breaker";
            case DISCONNECTOR -> "Disconnector";
            case LOAD_BREAK_SWITCH -> "LoadBreakSwitch";
        };
    }

    public static int getTerminalSequenceNumber(Terminal t) {
        Connectable<?> c = t.getConnectable();
        if (c.getTerminals().size() == 1) {
            return 1;
        } else if (c instanceof Branch<?> branch) {
            return branch.getSide(t).getNum();
        } else if (c instanceof ThreeWindingsTransformer twt) {
            return twt.getSide(t).getNum();
        } else if (c instanceof AcDcConverter<?> converter) {
            return converter.getTerminalNumber(t).getNum();
        } else {
            throw new PowsyblException("Unexpected Connectable instance: " + c.getClass());
        }
    }

    public static int getDcTerminalSequenceNumber(DcTerminal t) {
        DcConnectable<?> c = t.getDcConnectable();
        if (c.getDcTerminals().size() == 1) {
            return 1;
        } else if (c instanceof DcLine dcl) {
            return dcl.getSide(t).getNum();
        } else if (c instanceof AcDcConverter<?> converter) {
            return converter.getTerminalNumber(t).getNum();
        } else {
            throw new PowsyblException("Unexpected Connectable instance: " + c.getClass());
        }
    }

    public static boolean isConverterStationRectifier(HvdcConverterStation<?> converterStation) {
        HvdcLine hvdcLine = converterStation.getHvdcLine();
        return isRectifierSide(hvdcLine.getConvertersMode(), hvdcLine.getConverterStation1().equals(converterStation));
    }

    /**
     * True if the converter station at the given side of an HVDC line is the rectifier.
     */
    static boolean isRectifierSide(HvdcLine.ConvertersMode convertersMode, boolean side1) {
        return HvdcLine.ConvertersMode.SIDE_1_RECTIFIER_SIDE_2_INVERTER.equals(convertersMode) == side1;
    }

    public static String converterClassName(Identifiable<?> converter) {
        if (converter instanceof LccConverterStation || converter instanceof LineCommutatedConverter) {
            return "CsConverter";
        } else if (converter instanceof VscConverterStation || converter instanceof VoltageSourceConverter) {
            return "VsConverter";
        } else {
            throw new PowsyblException("Invalid converter type");
        }
    }

    public static <C extends Connectable<C>> String getPhaseTapChangerType(C transformer, String cgmesTapChangerId) {
        return getCgmesTapChanger(transformer, cgmesTapChangerId)
            .map(CgmesTapChanger::getType)
            .orElse(CgmesNames.PHASE_TAP_CHANGER_TABULAR);
    }

    static boolean hasTapChangerControlCapability(PhaseTapChanger ptc) {
        return ptc.hasLoadTapChangingCapabilities()
                && ptc.getRegulationMode() != null;
    }

    static <C extends Connectable<C>> String getTapChangerControlId(C transformer, Part part, int endNumber, String cgmesTapChangerId, CgmesExportContext context) {
        String cgmesTapChangerControlId = getCgmesTapChanger(transformer, cgmesTapChangerId).map(CgmesTapChanger::getControlId).orElse(null);
        if (cgmesTapChangerControlId != null) {
            return context.getNamingStrategy().getCgmesId(cgmesTapChangerControlId);
        }
        return context.getNamingStrategy().getCgmesId(ref(transformer), part, ref(endNumber), REGULATING_CONTROL);
    }

    static <C extends Connectable<C>> Optional<CgmesTapChanger> getHiddenCombinedTapChanger(C transformer, String cgmesTapChangerId) {
        if (cgmesTapChangerId != null) {
            CgmesTapChangers<C> cgmesTapChangers = transformer.getExtension(CgmesTapChangers.class);
            if (cgmesTapChangers != null) {
                for (CgmesTapChanger tapChanger : cgmesTapChangers.getTapChangers()) {
                    if (tapChanger.isHidden() && tapChanger.getCombinedTapChangerId().equals(cgmesTapChangerId)) {
                        return Optional.of(tapChanger);
                    }
                }
            }
        }
        return Optional.empty();
    }

    static boolean targetDeadbandIsDefined(double targetDeadband) {
        return !Double.isNaN(targetDeadband) && targetDeadband >= 0.0;
    }

    private static final Logger LOG = LoggerFactory.getLogger(CgmesExportUtil.class);

    public static String getPhaseTapChangerAliasType(String endNumber) {
        return switch (endNumber) {
            case "" -> ALIAS_PHASE_TAP_CHANGER;
            case "1" -> ALIAS_PHASE_TAP_CHANGER1;
            case "2" -> ALIAS_PHASE_TAP_CHANGER2;
            case "3" -> ALIAS_PHASE_TAP_CHANGER3;
            default -> throw new IllegalStateException("Unexpected phase tap changer end number: " + endNumber);
        };
    }

    public static String getRatioTapChangerAliasType(String endNumber) {
        return switch (endNumber) {
            case "" -> ALIAS_RATIO_TAP_CHANGER;
            case "1" -> ALIAS_RATIO_TAP_CHANGER1;
            case "2" -> ALIAS_RATIO_TAP_CHANGER2;
            case "3" -> ALIAS_RATIO_TAP_CHANGER3;
            default -> throw new IllegalStateException("Unexpected ratio tap changer end number: " + endNumber);
        };
    }

    public static String getTransformerEndAliasType(String endNumber) {
        return switch (endNumber) {
            case "1" -> ALIAS_TRANSFORMER_END1;
            case "2" -> ALIAS_TRANSFORMER_END2;
            case "3" -> ALIAS_TRANSFORMER_END3;
            default -> throw new IllegalStateException("Unexpected transformer end number: " + endNumber);
        };
    }

    public static String getTerminalAliasType(String endNumber) {
        return switch (endNumber) {
            case "1" -> ALIAS_TERMINAL1;
            case "2" -> ALIAS_TERMINAL2;
            case "3" -> ALIAS_TERMINAL3;
            default -> throw new IllegalStateException("Unexpected terminal end number: " + endNumber);
        };
    }

    public static String getTerminalId(Terminal t, CgmesExportContext context) {
        int sequenceNumber = getTerminalSequenceNumber(t);
        String aliasType = switch (sequenceNumber) {
            case 1 -> ALIAS_TERMINAL1;
            case 2 -> ALIAS_TERMINAL2;
            case 3 -> ALIAS_TERMINAL3;
            default -> throw new IllegalStateException("Unexpected sequence number: " + sequenceNumber);
        };
        return context.getNamingStrategy().getCgmesIdFromAlias(t.getConnectable(), aliasType);
    }

    public static String getTerminalSignPropertyName(String endNumber) {
        return switch (endNumber) {
            case "" -> PROPERTY_TERMINAL_SIGN;
            case "1" -> PROPERTY_TERMINAL_SIGN1;
            case "2" -> PROPERTY_TERMINAL_SIGN2;
            case "3" -> PROPERTY_TERMINAL_SIGN3;
            default -> throw new IllegalStateException("Unexpected end number: " + endNumber);
        };
    }

    public static String getDcTerminalId(DcTerminal dcTerminal, CgmesExportContext context) {
        String aliasType = getDcTerminalSequenceNumber(dcTerminal) == 1 ? ALIAS_DC_TERMINAL1 : ALIAS_DC_TERMINAL2;
        return context.getNamingStrategy().getCgmesIdFromAlias(dcTerminal.getDcConnectable(), aliasType);
    }

    public static String getBoundaryLineBoundaryTerminalId(BoundaryLine boundaryLine, CgmesExportContext context) {
        // Legacy: in previous versions, boundary terminal id was stored in the tie line.
        if (boundaryLine.getAliasFromType(ALIAS_TERMINAL_BOUNDARY).isEmpty()
            && boundaryLine.getTieLine().flatMap(tl -> tl.getAliasFromType(ALIAS_TERMINAL_BOUNDARY)).isPresent()) {
            return context.getNamingStrategy().getCgmesIdFromAlias(boundaryLine.getTieLine().orElseThrow(), ALIAS_TERMINAL_BOUNDARY);
        }
        return context.getNamingStrategy().getCgmesIdFromAlias(boundaryLine, ALIAS_TERMINAL_BOUNDARY);
    }

    public static List<BoundaryLine> getBoundaryBoundaryLines(Network network) {
        return network.getBoundaryElements().stream()
                .filter(BoundaryLine.class::isInstance)
                .map(BoundaryLine.class::cast)
                .sorted(Comparator.comparing(Identifiable::getId))
                .toList();
    }

    public static boolean isEquivalentShuntWithZeroSectionCount(Connectable<?> c) {
        if (c instanceof ShuntCompensator shuntCompensator) {
            return isEquivalentShuntOutOfService("true".equals(c.getProperty(PROPERTY_IS_EQUIVALENT_SHUNT)),
                    shuntCompensator.getSectionCount());
        }
        return false;
    }

    /**
     * True if the shunt compensator is an equivalent shunt with no section in service.
     */
    static boolean isEquivalentShuntOutOfService(boolean equivalentShunt, int sectionCount) {
        return equivalentShunt && sectionCount == 0;
    }

    static <I extends ReactiveLimitsHolder & Injection<I>> ReactiveCapabilityCurve obtainCurve(I i) {
        return curveOf(i.getReactiveLimits());
    }

    /**
     * The reactive capability curve of the given reactive limits, or null if they are not a curve.
     */
    static ReactiveCapabilityCurve curveOf(ReactiveLimits reactiveLimits) {
        return reactiveLimits != null && reactiveLimits.getKind() == ReactiveLimitsKind.CURVE ? (ReactiveCapabilityCurve) reactiveLimits : null;
    }

    public static <I extends ReactiveLimitsHolder & Injection<I>> String obtainSynchronousMachineKind(I i) {
        if (i instanceof Battery battery) {
            return obtainSynchronousMachineKind(battery, battery.getMinP(), battery.getMaxP(), obtainCurve(battery), true);
        } else if (i instanceof Generator generator) {
            return obtainSynchronousMachineKind(generator, generator.getMinP(), generator.getMaxP(), obtainCurve(generator), generator.isCondenser());
        }
        throw new IllegalStateException("Unexpected machine kind: " + i.getClass().getName());
    }

    // Original synchronous machine kind it is only preserved if it is compatible with the calculated synchronous machine kind
    // calculated synchronous machine kind is based on the present limits
    static <I extends ReactiveLimitsHolder & Injection<I>> String obtainSynchronousMachineKind(I i, double minP, double maxP, ReactiveCapabilityCurve curve, boolean isCondenser) {
        return synchronousMachineKind(i, CgmesExportUtil.obtainCalculatedSynchronousMachineKind(minP, maxP, curve, isCondenser));
    }

    /**
     * The synchronous machine kind of the given machine, from its calculated kind.
     * The original kind of the machine is kept only if the calculated kind contains it.
     */
    static String synchronousMachineKind(Injection<?> i, String calculatedKind) {
        String kind = i.getProperty(PROPERTY_SYNCHRONOUS_MACHINE_TYPE);
        if (kind == null) {
            return calculatedKind;
        } else if (calculatedKind.contains(kind)) {
            return kind;
        } else {
            LOG.warn("original synchronousMachineKind {} has been modified to {} according to the limits", kind, calculatedKind);
            return calculatedKind;
        }
    }

    static String obtainCalculatedSynchronousMachineKind(double minP, double maxP, ReactiveCapabilityCurve curve, boolean isCondenser) {
        double min = curve != null ? curve.getMinP() : minP;
        double max = curve != null ? curve.getMaxP() : maxP;

        String kind;
        if (!isCondenser) {
            kind = getKindNotCondenser(min, max);
        } else {
            kind = getKindCondenser(min, max);
        }
        return kind;
    }

    private static String getKindCondenser(double min, double max) {
        if (min >= 0 && max > 0) {
            return "generatorOrCondenser";
        } else if (max <= 0 && min < 0) {
            return "motorOrCondenser";
        } else if (min == 0 && max == 0) {
            return "condenser";
        }
        return "generatorOrCondenserOrMotor";
    }

    private static String getKindNotCondenser(double min, double max) {
        if (min >= 0) {
            return "generator";
        } else if (max <= 0) {
            return "motor";
        }
        return "generatorOrMotor";
    }

    public static String generatingUnitClassName(EnergySource energySource) {
        if (EnergySource.HYDRO.equals(energySource)) {
            return "HydroGeneratingUnit";
        } else if (EnergySource.NUCLEAR.equals(energySource)) {
            return "NuclearGeneratingUnit";
        } else if (EnergySource.THERMAL.equals(energySource)) {
            return "ThermalGeneratingUnit";
        } else if (EnergySource.WIND.equals(energySource)) {
            return "WindGeneratingUnit";
        } else if (EnergySource.SOLAR.equals(energySource)) {
            return "SolarGeneratingUnit";
        } else if (EnergySource.OTHER.equals(energySource)) {
            return GENERATING_UNIT;
        }
        return GENERATING_UNIT;
    }

    public static String shuntCompensatorClassName(ShuntCompensatorModelType modelType) {
        if (ShuntCompensatorModelType.LINEAR.equals(modelType)) {
            return LINEAR_SHUNT_COMPENSATOR;
        } else if (ShuntCompensatorModelType.NON_LINEAR.equals(modelType)) {
            return NONLINEAR_SHUNT_COMPENSATOR;
        }
        return LINEAR_SHUNT_COMPENSATOR;
    }

    public static String loadingLimitClassName(LoadingLimits loadingLimits) {
        if (loadingLimits instanceof CurrentLimits) {
            return CURRENT_LIMIT;
        } else if (loadingLimits instanceof ActivePowerLimits) {
            return ACTIVE_POWER_LIMIT;
        } else if (loadingLimits instanceof ApparentPowerLimits) {
            return APPARENT_POWER_LIMIT;
        }
        throw new PowsyblException("Unsupported loading limits " + loadingLimits.getClass().getSimpleName());
    }

    public static String reactiveLimitsHolderClassName(ReactiveLimitsHolder holder) {
        if (holder instanceof Generator || holder instanceof Battery) {
            return REACTIVE_CAPABILITY_CURVE;
        } else if (holder instanceof VscConverterStation || holder instanceof VoltageSourceConverter) {
            return VS_CAPABILITY_CURVE;
        }
        throw new PowsyblException("Unexpected holder type " + holder.getClass().getName());
    }

    public static String getRegulatingControlMode(VoltageRegulation voltageRegulation) {
        return regulatingControlMode(voltageRegulation.getMode());
    }

    /**
     * The CGMES regulating control mode of the given IIDM regulation mode.
     */
    static String regulatingControlMode(RegulationMode regulationMode) {
        return switch (regulationMode) {
            case VOLTAGE, VOLTAGE_PER_REACTIVE_POWER -> REGULATING_CONTROL_VOLTAGE;
            case REACTIVE_POWER -> REGULATING_CONTROL_REACTIVE_POWER;
            case null, default -> throw new IllegalStateException("Unexpected regulation mode: " + regulationMode);
        };
    }

    static String getEffectivePairingKey(BoundaryLine bl) {
        String pairingKey = bl.getPairingKey();
        return pairingKey != null ? pairingKey : bl.getTieLine().orElseThrow().getId();

    }

    /**
     * Get the id of the DCConverterUnit at a given side of an HVDC line.
     *
     * @param line    An IIDM HVDC line (reduced DC model)
     * @param side    The side of the HVDC line which DCConverterUnit must be retrieved
     * @param context CGMES export context
     * @return The id of the DCConverterUnit at the selected side of the HVDC line
     */
    static String getDcConverterUnitId(HvdcLine line, int side, CgmesExportContext context) {
        return context.getNamingStrategy().getCgmesId(refTyped(line), DC_CONVERTER_UNIT, ref(side));
    }

    // DC detailed model
    public record DCConverterUnit(String id, String name, String substation) {
    }

    static Map<AcDcConverter<?>, DCConverterUnit> getAcDcConvertersUnit(Network network, CgmesExportContext context) {
        Map<AcDcConverter<?>, DCConverterUnit> acDcConvertersUnit = new HashMap<>();

        Stream.concat(network.getLineCommutatedConverterStream(), network.getVoltageSourceConverterStream())
                .forEach(converter -> {
                    // Multiple ACDCConverter can be contained in the same DCConverterUnit if this property value is common.
                    String unitId = converter.getProperty(PROPERTY_DC_CONVERTER_UNIT,
                            context.getNamingStrategy().getCgmesId(refTyped(converter), DC_CONVERTER_UNIT));

                    // Only create a new DCConverterUnit if it hasn't been created already for another AcDcConverter.
                    DCConverterUnit dcConverterUnit = acDcConvertersUnit.values().stream()
                            .filter(u -> u.id().equals(unitId))
                            .findFirst()
                            .orElseGet(() -> new DCConverterUnit(
                                    unitId,
                                    converter.getNameOrId() + " Unit",
                                    context.getNamingStrategy().getCgmesId(converter.getTerminal1().getVoltageLevel().getNullableSubstation())
                            ));

                    acDcConvertersUnit.put(converter, dcConverterUnit);
                });

        return acDcConvertersUnit;
    }

    /**
     * Build the IIDM DcNode to DCConverterUnit association by traversing the DC network using a breadth first search
     * starting from ACDCConverter DCNodes and using only DcSwitches (regardless of their open/closed state) to navigate
     * from one DC node to another.
     * DcNodes that are connected to a converter through DcLines rather than DcSwitches are not included.
     * This is used to infer the DCConverterUnit operation mode, which requires *only* the DC Nodes that can be
     * connected to the converter.
     * <p>
     * Tie-break rule, which makes the result deterministic:
     *  - Converters are sorted by id, so a DcNode shared by several converters (e.g. the neutral node of a bipole)
     *  is associated to the converter with the lowest id.
     *
     * @param network            An IIDM network
     * @param acDcConvertersUnit A map associating each IIDM AcDcConverter with a DCConverterUnit
     * @return A map whose key are all DcNodes that are adjacent to DCConverterUnits, and that maps them to one of their
     * adjacent DCConverterUnits.
     */
    public static Map<DcNode, DCConverterUnit> getConvertersDcNodeConvertersUnit(Network network, Map<AcDcConverter<?>, DCConverterUnit> acDcConvertersUnit) {
        List<DCEquipment> dcSwitches = getDCEquipmentSwitches(network);
        return getDcNodesConverterUnit(network, acDcConvertersUnit, dcSwitches);
    }

    /**
     * Build the IIDM DcNode to DCConverterUnit association by traversing the DC network using a breadth first search
     * starting from ACDCConverter DCNodes with both DcSwitches (regardless of their open/closed state) and DcLines
     * (regardless of their connected/disconnected state) to navigate from one DC node to another.
     * As a result, DcNodes that are connected to a converter through DcLines are included.
     * This is used to compute the dcEquipmentContainerId field of DC Nodes
     * <p>
     * Tie-break rules, which make the result deterministic:
     *  - Converters are sorted by id, so a DcNode shared by several converters (e.g. the neutral node of a bipole)
     *  is associated to the converter with the lowest id.
     *  - A DcNode that is not connected to a converter (e.g. an intermediate node of an MTDC grid) is associated to
     *  the nearest converter, in number of switches/lines crossed. At equal distance, the converter with the lowest
     *  id wins, since its DcNodes are queued first.
     *
     * @param network            An IIDM network
     * @param acDcConvertersUnit A map associating each IIDM AcDcConverter with a DCConverterUnit
     * @return A map whose key are all DcNodes of the network, and that maps them to the nearest DCConverterUnit.
     */
    public static Map<DcNode, DCConverterUnit> getAllDcNodesConvertersUnit(Network network, Map<AcDcConverter<?>, DCConverterUnit> acDcConvertersUnit) {
        List<DCEquipment> dcSwitches = getDCEquipmentSwitches(network);
        List<DCEquipment> dcLines = getDCEquipmentLines(network);
        List<DCEquipment> dcSwitchesAndDcLines = Stream.concat(dcSwitches.stream(), dcLines.stream()).toList();
        return getDcNodesConverterUnit(network, acDcConvertersUnit, dcSwitchesAndDcLines);
    }

    private static Map<DcNode, DCConverterUnit> getDcNodesConverterUnit(Network network, Map<AcDcConverter<?>, DCConverterUnit> acDcConvertersUnit, List<DCEquipment> dcEquipmentForTraversal) {
        // Build the DcNode to AcDcConverter associations by traversing the dc network
        // using a breadth first search starting from ACDCConverter DCNodes.
        List<DCEquipment> converters = getDCEquipmentConverters(network);
        Map<String, String> dcNodesConverter = new HashMap<>();
        Queue<String> queue = new LinkedList<>();
        converters.forEach(converter -> {
            if (dcNodesConverter.putIfAbsent(converter.node1(), converter.id()) == null) {
                queue.add(converter.node1());
            }
            if (dcNodesConverter.putIfAbsent(converter.node2(), converter.id()) == null) {
                queue.add(converter.node2());
            }
        });
        while (!queue.isEmpty()) {
            String node = queue.poll();
            String converter = dcNodesConverter.get(node);
            List<String> adjacentNodes = getAdjacentNodes(dcEquipmentForTraversal, node);
            for (String adjacentNode : adjacentNodes) {
                if (dcNodesConverter.putIfAbsent(adjacentNode, converter) == null) {
                    queue.add(adjacentNode);
                }
            }
        }

        // Build the DcNode to DCConverterUnit associations.
        return dcNodesConverter.entrySet().stream()
                .collect(Collectors.toMap(e -> network.getDcNode(e.getKey()),
                        e -> acDcConvertersUnit.get(getAcDcConverter(network, e.getValue()))));
    }

    /**
     * Create a map matching each DcBus with a DCConverterUnit based on a map matching each DcNode with a DcConverterUnit.
     * If the DcBus contains several DcNodes (which may be mapped to different DCConverterUnit), the DcConverterUnit of
     * the DcNode with the lowest-id is kept.
     *
     * @param network              An IIDM network
     * @param dcNodesConverterUnit A map matching each DcNode with a DCConverterUnit
     * @return A map matching each DcBus with a DCConverterUnit
     */
    static Map<DcBus, DCConverterUnit> getDcBusesConverterUnit(Network network, Map<DcNode, DCConverterUnit> dcNodesConverterUnit) {
        Map<DcBus, DCConverterUnit> dcBusesConverterUnit = new HashMap<>();
        for (DcBus dcBus : network.getDcBuses()) {
            dcBus.getDcNodeStream()
                    .filter(dcNodesConverterUnit::containsKey)
                    .min(Comparator.comparing(DcNode::getId))
                    .ifPresent(dcNode -> dcBusesConverterUnit.put(dcBus, dcNodesConverterUnit.get(dcNode)));
        }
        return dcBusesConverterUnit;
    }

    private static AcDcConverter<?> getAcDcConverter(Network network, String converterId) {
        LineCommutatedConverter lcc = network.getLineCommutatedConverter(converterId);
        if (lcc != null) {
            return lcc;
        }
        return network.getVoltageSourceConverter(converterId);
    }

    static List<DCEquipment> getDCEquipmentConverters(Network network) {
        return Stream.concat(network.getLineCommutatedConverterStream(), network.getVoltageSourceConverterStream())
                .sorted(Comparator.comparing(AcDcConverter::getId))
                .map(c -> new DCEquipment(
                        c.getId(),
                        CgmesNames.ACDC_CONVERTER,
                        c.getDcTerminal1().getDcNode().getId(),
                        c.getDcTerminal2().getDcNode().getId()))
                .toList();
    }

    static List<DCEquipment> getDCEquipmentSwitches(Network network) {
        return network.getDcSwitchStream()
                .sorted(Comparator.comparing(DcSwitch::getId))
                .map(s -> new DCEquipment(
                        s.getId(),
                        CgmesNames.DC_SWITCH,
                        s.getDcNode1().getId(),
                        s.getDcNode2().getId()))
                .toList();
    }

    static List<DCEquipment> getDCEquipmentLines(Network network) {
        return network.getDcLineStream()
                .sorted(Comparator.comparing(DcLine::getId))
                .map(l -> new DCEquipment(
                        l.getId(),
                        CgmesNames.DC_LINE_SEGMENT,
                        l.getDcTerminal1().getDcNode().getId(),
                        l.getDcTerminal2().getDcNode().getId()))
                .toList();
    }

    static List<String> getAdjacentNodes(List<DCEquipment> dcEquipments, String node) {
        // Get the list of nodes adjacent through the given dc equipments.
        return dcEquipments.stream()
                .filter(eq -> node.equals(eq.node1()) || node.equals(eq.node2()))
                .map(eq -> node.equals(eq.node1()) ? eq.node2() : eq.node1())
                .filter(Objects::nonNull)
                .toList();
    }
}
