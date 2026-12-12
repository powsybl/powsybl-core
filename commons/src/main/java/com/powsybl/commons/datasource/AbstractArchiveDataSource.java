/*
 * Copyright (c) 2024, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.commons.datasource;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * A data source whose files are the entries of an archive.
 *
 * <p>An archive owns all its entries, so the name of the archive is only a hint to find the main file. The entry
 * designated by {@code (suffix, ext)} is resolved by {@link #resolveEntryName(String, String)}: the entry
 * {@code <baseName><suffix>.<ext>} if it exists, else the only entry whose name ends with {@code <suffix>.<ext>}.
 * For the same reason, the data extension parsed from the archive name is a filter (see
 * {@link #isDataExtension(String)}) only when an entry of the archive carries it.</p>
 *
 * @author Nicolas Rol {@literal <nicolas.rol at rte-france.com>}
 */
public abstract class AbstractArchiveDataSource extends AbstractFileSystemDataSource {

    private final String archiveFileName;
    final ArchiveFormat archiveFormat;

    AbstractArchiveDataSource(Path directory, String archiveFileName, String baseName, String dataExtension,
                              CompressionFormat compressionFormat, ArchiveFormat archiveFormat, DataSourceObserver observer) {
        super(directory, baseName, dataExtension, compressionFormat, observer);
        this.archiveFileName = archiveFileName;
        this.archiveFormat = archiveFormat;
    }

    protected Path getArchiveFilePath() throws IOException {
        Path archiveFilePath = directory.resolve(archiveFileName);
        // Same containment rule as DirectoryDataSource: the archive cannot be located outside the data source directory
        if (!archiveFilePath.toAbsolutePath().normalize().startsWith(directory.toAbsolutePath().normalize())) {
            throw new IOException("Archive file name '" + archiveFileName + "' is not located inside the data source directory '" + directory.getFileName() + "'");
        }
        return archiveFilePath;
    }

    /**
     * Rejects the names of entries that would be extracted outside the destination by a naive extractor (zip-slip).
     */
    static void checkEntryName(String entryName) throws IOException {
        if (entryName.startsWith("/") || entryName.startsWith("\\") || Arrays.asList(entryName.split("[/\\\\]")).contains("..")) {
            throw new IOException("'" + entryName + "' is not a valid archive entry name");
        }
    }

    protected ArchiveFormat getArchiveFormat() {
        return archiveFormat;
    }

    protected abstract boolean entryExists(Path archiveFilePath, String fileName) throws IOException;

    @Override
    public boolean exists(String fileName) throws IOException {
        Objects.requireNonNull(fileName);
        Path archiveFilePath = getArchiveFilePath();
        return entryExists(archiveFilePath, fileName);
    }

    /**
     * Resolves the name of the entry designated by {@code <baseName><suffix>.<ext>}:
     * <ol>
     *     <li>the entry {@code <baseName><suffix>.<ext>}, if it exists;</li>
     *     <li>else, if {@code ext} is not empty, the only entry whose name ends with {@code <suffix>.<ext>};</li>
     *     <li>else {@code <baseName><suffix>.<ext>}, which is the name to create when writing.</li>
     * </ol>
     * Ambiguity is never guessed: with several candidates, the second rule does not apply.
     */
    String resolveEntryName(String suffix, String ext) throws IOException {
        String entryName = DataSourceUtil.getFileName(baseName, suffix, ext);
        if (ext == null || ext.isEmpty() || !Files.exists(getArchiveFilePath())) {
            return entryName;
        }
        Set<String> names = listNames(".*");
        if (names.contains(entryName)) {
            return entryName;
        }
        String entryNameEnd = DataSourceUtil.getFileName("", suffix, ext);
        List<String> candidates = names.stream().filter(name -> name.endsWith(entryNameEnd)).toList();
        return candidates.size() == 1 ? candidates.get(0) : entryName;
    }

    /**
     * Same rule as for other data sources, except that a data extension carried by no entry of the archive
     * (e.g. {@code v2} in {@code out.v2.zip}) is part of the archive name and not a filter on its content.
     */
    @Override
    public boolean isDataExtension(String ext) {
        if (super.isDataExtension(ext)) {
            return true;
        }
        try {
            if (!Files.exists(getArchiveFilePath())) {
                return false;
            }
            String entryNameEnd = "." + dataExtension;
            return listNames(".*").stream().noneMatch(name -> name.endsWith(entryNameEnd));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public boolean exists(String suffix, String ext) throws IOException {
        return exists(resolveEntryName(suffix, ext));
    }

    @Override
    public InputStream newInputStream(String suffix, String ext) throws IOException {
        return newInputStream(resolveEntryName(suffix, ext));
    }

    @Override
    public OutputStream newOutputStream(String suffix, String ext, boolean append) throws IOException {
        return newOutputStream(resolveEntryName(suffix, ext), append);
    }
}
