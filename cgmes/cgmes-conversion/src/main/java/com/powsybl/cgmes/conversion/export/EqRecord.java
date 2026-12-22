/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.conversion.export;

import com.powsybl.cgmes.model.statement.CgmesObject;

/**
 * The EQ data of one CGMES object, collected by the EQ export from the network.
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
public interface EqRecord {

    /**
     * Get the EQ statements of this record that an EQ difference can change, grouped in one object.
     * The values are the values that the EQ export writes.
     *
     * @param context the context of the export, for the CIM version and the references to other objects
     */
    CgmesObject normalize(CgmesExportContext context);
}
