/**
 * Copyright (c) 2016, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.commons.datasource;

import java.io.IOException;
import java.io.InputStream;
import java.util.Set;

/**
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
public interface ReadOnlyDataSource {

    String getBaseName();

    default String getDataExtension() {
        return null;
    }

    /**
     * Check if a file exists in the datasource. The file name will be constructed as:
     * {@code <basename><suffix>.<ext>}
     *
     * <p>Datasources whose files all belong to a single container (archives) also accept, when no file has that exact
     * name, the only file whose name ends with {@code <suffix>.<ext>}: the name of the container is not required to
     * match the name of the files it holds.</p>
     * @param suffix Suffix to add to the basename of the datasource
     * @param ext Extension of the file (for example: iidm, xml, txt, etc.)
     * @return true if the file exists, else false
     */
    boolean exists(String suffix, String ext) throws IOException;

    /**
     * Check if a file exists in the datasource.
     * @param fileName Name of the file
     * @return true if the file exists, else false
     */
    boolean exists(String fileName) throws IOException;

    /**
     * Check if the provided extension is a data extension for the datasource
     * <p>For an existing archive, a data extension carried by no entry of the archive (e.g. {@code v2} in
     * {@code out.v2.zip}) is part of the archive name and is not a filter on its content: any extension is accepted.</p>
     * @param ext Extension to compare to the data extension of the datasource
     * @return true if the datasource data extension is null, empty or equal to {@code ext}, else false
     */
    boolean isDataExtension(String ext);

    InputStream newInputStream(String suffix, String ext) throws IOException;

    InputStream newInputStream(String fileName) throws IOException;

    /**
     * Returns a set of Strings corresponding to the name of the different files in the datasource.
     * @param regex regex used to identify files in the datasource
     * @return a set of filenames
     * @throws IOException exception thrown during file opening
     */
    Set<String> listNames(String regex) throws IOException;
}
