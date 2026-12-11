/**
 * Copyright (c) 2021, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.measurements;

import com.google.auto.service.AutoService;
import com.powsybl.cgmes.conversion.CgmesImportPostProcessor;
import com.powsybl.cgmes.model.CgmesModel;
import com.powsybl.commons.config.PlatformConfig;
import com.powsybl.commons.parameters.Parameter;
import com.powsybl.commons.parameters.ParameterDefaultValueConfig;
import com.powsybl.commons.parameters.ParameterType;
import com.powsybl.iidm.network.Network;
import com.powsybl.triplestore.api.PropertyBag;
import com.powsybl.triplestore.api.PropertyBags;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * @author Miora Ralambotiana {@literal <miora.ralambotiana at rte-france.com>}
 * @author Šime Pavlić {@literal <sime.pavlic at kickstage.com>}
 */
@AutoService(CgmesImportPostProcessor.class)
public class CgmesMeasurementsPostProcessor implements CgmesImportPostProcessor {

    private static final Logger LOG = LoggerFactory.getLogger(CgmesMeasurementsPostProcessor.class);

    private static final String FORMAT = "CGMES";
    private static final String SOURCE_NAME = "sourceName";

    public static final String ANALOG_TYPES_MAPPING = "iidm.import.cgmes.analog-types-mapping";
    public static final String DISCRETE_TYPES_MAPPING = "iidm.import.cgmes.discrete-types-mapping";
    public static final String MEASUREMENT_VALUE_SOURCE = "iidm.import.cgmes.measurement-value-source";

    private static final Parameter ANALOG_TYPES_MAPPING_PARAMETER = new Parameter(ANALOG_TYPES_MAPPING,
            ParameterType.STRING_LIST,
            "maps CGMES analog types with IIDM measurement types",
            Collections.emptyList());

    private static final Parameter DISCRETE_TYPES_MAPPING_PARAMETER = new Parameter(DISCRETE_TYPES_MAPPING,
            ParameterType.STRING_LIST,
            "maps CGMES discrete types with IIDM discrete measurement types",
            Collections.emptyList());

    private static final Parameter MEASUREMENT_VALUE_SOURCE_PARAMETER = new Parameter(MEASUREMENT_VALUE_SOURCE,
            ParameterType.STRING,
            "name of the CGMES measurement value source from which the values of the measurements are read",
            null);

    private final ParameterDefaultValueConfig defaultValueConfig;

    public CgmesMeasurementsPostProcessor(PlatformConfig platformConfig) {
        defaultValueConfig = new ParameterDefaultValueConfig(Objects.requireNonNull(platformConfig));
    }

    public CgmesMeasurementsPostProcessor() {
        this(PlatformConfig.defaultConfig());
    }

    @Override
    public String getName() {
        return "measurements";
    }

    @Override
    public void process(Network network, CgmesModel cgmesModel) {
        CgmesMeasurementsModel model = new CgmesMeasurementsModel(cgmesModel.tripleStore());
        PropertyBags bays = model.bays();
        Map<String, PropertyBag> idToBayBag = bays.stream().collect(Collectors.toMap(b -> b.getId("Bay"), b -> b));
        Map<String, String> analogTypesMapping = createTypesMapping(
                Parameter.readStringList(FORMAT, null, ANALOG_TYPES_MAPPING_PARAMETER, defaultValueConfig));
        processAnalogs(network, model, idToBayBag, analogTypesMapping);
        Map<String, String> discreteTypesMapping = createTypesMapping(
                Parameter.readStringList(FORMAT, null, DISCRETE_TYPES_MAPPING_PARAMETER, defaultValueConfig));
        for (PropertyBag discrete : model.discretes()) {
            CgmesDiscretePostProcessor.process(network, discrete.getId("Discrete"), discrete.getId("Terminal"),
                    discrete.getId("powerSystemResource"),
                    discrete.getId("type"),
                    idToBayBag,
                    discreteTypesMapping);
        }
    }

    /**
     * Creates the measurement of each Analog. The value of the measurement is read from one AnalogValue of the Analog:
     * <ul>
     *     <li>If a source is selected, from the AnalogValue of that source.</li>
     *     <li>If no source is selected, from the only AnalogValue of the Analog.</li>
     * </ul>
     * If two or more AnalogValue objects qualify, the measurement gets no value.
     */
    private void processAnalogs(Network network, CgmesMeasurementsModel model, Map<String, PropertyBag> idToBayBag, Map<String, String> typesMapping) {
        String valueSource = Parameter.readString(FORMAT, null, MEASUREMENT_VALUE_SOURCE_PARAMETER, defaultValueConfig);
        boolean sourceSelected = valueSource != null && !valueSource.isEmpty();
        PropertyBags analogValues = model.analogValues();
        if (sourceSelected && analogValues.stream().noneMatch(v -> valueSource.equals(v.get(SOURCE_NAME)))) {
            LOG.warn("No measurement value has the source {}. The sources of the measurement values are {}", valueSource,
                    analogValues.stream().map(v -> v.get(SOURCE_NAME)).filter(Objects::nonNull).collect(Collectors.toCollection(TreeSet::new)));
        }
        Map<String, List<PropertyBag>> analogToValueBags = analogValues.stream()
                .filter(v -> !sourceSelected || valueSource.equals(v.get(SOURCE_NAME)))
                .collect(Collectors.groupingBy(v -> v.getId("Analog")));
        int ambiguous = 0;
        for (PropertyBag analog : model.analogs()) {
            List<PropertyBag> values = analogToValueBags.getOrDefault(analog.getId("Analog"), List.of());
            // the query can return several rows for one AnalogValue
            long valueCount = values.stream().map(v -> v.getId("AnalogValue")).distinct().count();
            if (valueCount > 1) {
                ambiguous++;
            }
            CgmesAnalogPostProcessor.process(network, analog, valueCount == 1 ? values.get(0) : null, idToBayBag, typesMapping);
        }
        if (ambiguous > 0 && sourceSelected) {
            LOG.warn("{} measurements get no value: their Analog has several AnalogValue objects of the source {}", ambiguous, valueSource);
        } else if (ambiguous > 0) {
            LOG.warn("{} measurements get no value: their Analog has several AnalogValue objects. Set {} to select the source",
                    ambiguous, MEASUREMENT_VALUE_SOURCE);
        }
    }

    protected static Map<String, String> createTypesMapping(List<String> typesMappingList) {
        if (typesMappingList.isEmpty()) {
            return Collections.emptyMap();
        }
        return typesMappingList.stream()
                .collect(Collectors.toMap(s -> s.split(",")[0].replaceAll("\\s+", ""), s -> s.split(",")[1].replaceAll("\\s+", "")));
    }
}
