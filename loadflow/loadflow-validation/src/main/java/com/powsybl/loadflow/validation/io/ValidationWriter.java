/**
 * Copyright (c) 2017-2018, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.loadflow.validation.io;

import com.powsybl.iidm.network.util.BranchData;
import com.powsybl.iidm.network.util.TwtData;
import com.powsybl.loadflow.validation.data.*;

import java.io.IOException;

/**
 *
 * @author Massimo Ferraro {@literal <massimo.ferraro@techrain.it>}
 */
public interface ValidationWriter extends AutoCloseable {

    void writeBranch(ValidationResult<BranchData> validatedBranchData) throws IOException;

    void writeGenerator(ValidationResult<GeneratorData> validatedGeneratorData) throws IOException;

    void writeBus(ValidationResult<BusData> validatedBusData) throws IOException;

    void writeSvc(ValidationResult<SvcData> validatedSvcData) throws IOException;

    void writeShunt(ValidationResult<ShuntData> validatedShuntData) throws IOException;

    void writeT2wt(ValidationResult<TransformerData> validatedT2wtData) throws IOException;

    void writeT3wt(ValidationResult<TwtData> validatedTwtData) throws IOException;

    void setValidationCompleted();

    @Override
    void close() throws IOException;

}
