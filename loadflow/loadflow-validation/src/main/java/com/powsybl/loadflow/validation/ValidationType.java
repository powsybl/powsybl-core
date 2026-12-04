/**
 * Copyright (c) 2017-2018, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.loadflow.validation;

import com.powsybl.iidm.network.Network;
import com.powsybl.loadflow.validation.io.ValidationWriter;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;

/**
 *
 * @author Massimo Ferraro {@literal <massimo.ferraro@techrain.eu>}
 */
public enum ValidationType {
    FLOWS("branches_flows.csv", FlowsValidation::checkFlows),
    GENERATORS("generators.csv", GeneratorsValidation::checkGenerators),
    BUSES("buses.csv", BusesValidation::checkBuses),
    SVCS("svcs.csv", StaticVarCompensatorsValidation::checkSVCs),
    SHUNTS("shunts.csv", ShuntCompensatorsValidation::checkShunts),
    TWTS("twt.csv", TransformersValidation::checkTransformers),
    TWTS3W("twt3w.csv", Transformers3WValidation::checkTransformers);

    private final String file;
    private final ValidationUtils.Check<Network> check;

    ValidationType(String file, ValidationUtils.Check<Network> check) {
        this.file = Objects.requireNonNull(file);
        this.check = Objects.requireNonNull(check);
    }

    public boolean check(Network network, ValidationConfig config, Path folder) throws IOException {
        Objects.requireNonNull(network);
        Objects.requireNonNull(config);
        Objects.requireNonNull(folder);
        return ValidationUtils.check(network, config, getOutputFile(folder), this);
    }

    public boolean check(Network network, ValidationConfig config, ValidationWriter validationWriter) {
        Objects.requireNonNull(network);
        Objects.requireNonNull(config);
        Objects.requireNonNull(validationWriter);
        return check.check(network, config, validationWriter);
    }

    public Path getOutputFile(Path folder) {
        return folder.resolve(file);
    }

}
