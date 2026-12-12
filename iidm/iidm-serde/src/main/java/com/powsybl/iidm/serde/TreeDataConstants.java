/*
 * Copyright (c) 2026, RTE (https://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.iidm.serde;

/**
 * @author Nicolas Rol {@literal <nicolas.rol at rte-france.com>}
 */
public final class TreeDataConstants {

    // XML exporter/importer
    static final String[] XML_EXTENSIONS = {"xiidm", "iidm", "xml"};
    static final String XML_FORMAT = "XIIDM";

    // Json exporter/importer
    static final String[] JSON_EXTENSIONS = {"jiidm", "json"};
    static final String JSON_FORMAT = "JIIDM";

    // Binary exporter/importer
    static final String[] BINARY_EXTENSIONS = {"biidm", "bin"};
    static final String BINARY_FORMAT = "BIIDM";

    private TreeDataConstants() {
        // private constructor to prevent instantiation
    }
}
