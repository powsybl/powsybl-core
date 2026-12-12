/**
 * Copyright (c) 2016, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.commons.datasource;

import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
public interface DataSourceUtil {

    static String getFileName(String baseName, String suffix, String ext) {
        Objects.requireNonNull(baseName);
        return baseName + (suffix != null ? suffix : "") + (ext == null || ext.isEmpty() ? "" : "." + ext);
    }

    static OpenOption[] getOpenOptions(boolean append) {
        OpenOption[] defaultOpenOptions = {StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE};
        OpenOption[] appendOpenOptions = {StandardOpenOption.APPEND, StandardOpenOption.WRITE};

        return append ? appendOpenOptions : defaultOpenOptions;
    }

    static String getBaseName(Path file) {
        return getBaseName(file.getFileName().toString());
    }

    static String getBaseName(String fileName) {
        Objects.requireNonNull(fileName);
        FileInformation fileInformation = new FileInformation(fileName);
        return fileInformation.getBaseName();
    }

    static DataSource createDataSource(Path directory, String basename, CompressionFormat compressionExtension, DataSourceObserver observer) {
        return createDataSource(directory, basename, null, compressionExtension, observer);
    }

    static DataSource createDataSource(Path directory, String basename, String dataExtension, CompressionFormat compressionFormat, DataSourceObserver observer) {
        return createDataSource(directory, basename, dataExtension, null, compressionFormat, observer);
    }

    /**
     * Creates a {@link DataSource} writing {@code <basename>[.<dataExtension>][.<archiveFormat>][.<compressionFormat>]}
     * in the given directory, without parsing any file name: the base name is used as given.
     * A {@code null} archive format means no archive, except for the ZIP compression format which is a ZIP archive.
     *
     * @throws com.powsybl.commons.PowsyblException if the archive and compression formats are incoherent
     */
    static DataSource createDataSource(Path directory, String basename, String dataExtension, ArchiveFormat archiveFormat,
                                       CompressionFormat compressionFormat, DataSourceObserver observer) {
        Objects.requireNonNull(directory);
        Objects.requireNonNull(basename);

        return new DataSourceBuilder()
            .withDirectory(directory)
            .withBaseName(basename)
            .withDataExtension(dataExtension)
            .withArchiveFormat(archiveFormat)
            .withCompressionFormat(compressionFormat)
            .withObserver(observer)
            .build();
    }

    /**
     * Creates a {@link DataSource} from the given path. Note that the basename of the created {@link DataSource} is
     * <ul>
     *     <li>the file name if the path is a directory</li>
     *     <li>the base name guessed by {@link FileInformation} if the path is not a directory</li>
     * </ul>
     */
    static DataSource createDataSource(Path path, DataSourceObserver observer) {
        return createDataSource(path, List.of(), "", observer);
    }

    /**
     * Creates a {@link DataSource} to write the file requested by the given path.
     *
     * <p>The trailing compression and archive extensions are parsed from the file name. The remaining name is split
     * as <code>&lt;baseName&gt;.&lt;extension&gt;</code>: the extension is kept as the data extension only if it is one of the
     * given <code>allowedDataExtensions</code>, typically the ones of an
     * <code>Exporter</code>, otherwise the whole remaining name is the base name, so that the exporter can append its own
     * extension (<code>out.v2.zip</code> contains <code>out.v2.xiidm</code>). An empty collection means that the data extensions are
     * unknown: the parsed extension is then always kept.
     *
     * @param allowedDataExtensions the data extensions the data source writer is able to write, compared case-sensitively
     * @param usualDataExtension the data extension to use if the parsed extension is allowed
     */
    static DataSource createDataSource(Path path, Collection<String> allowedDataExtensions, String usualDataExtension, DataSourceObserver observer) {
        Objects.requireNonNull(path);
        Objects.requireNonNull(allowedDataExtensions);

        DataSourceBuilder dataSourceBuilder = new DataSourceBuilder().withObserver(observer);
        if (Files.isDirectory(path)) {
            dataSourceBuilder.withDirectory(path)
                .withBaseName(path.getFileName().toString()) // note that we use the full directory name here instead of a parsed representation using FileInformation
                .withAllFiles(true);
        } else {
            Path absFile = path.toAbsolutePath();
            String fileName = absFile.getFileName().toString();

            // Get the file information
            FileInformation fileInformation = new FileInformation(fileName);
            String baseName = fileInformation.getBaseName();
            String dataExtension = fileInformation.getDataExtension();
            if (!dataExtension.isEmpty() && !allowedDataExtensions.isEmpty() && usualDataExtension != null) {
                if (!allowedDataExtensions.contains(dataExtension)) {
                    baseName += "." + dataExtension;
                    dataExtension = "";
                } else {
                    dataExtension = usualDataExtension;
                }
            }

            dataSourceBuilder
                .withDirectory(absFile.getParent())
                .withArchiveFileName(fileName)
                .withBaseName(baseName)
                .withDataExtension(dataExtension)
                .withCompressionFormat(fileInformation.getCompressionFormat())
                .withArchiveFormat(fileInformation.getArchiveFormat());
        }

        return dataSourceBuilder.build();
    }
}
