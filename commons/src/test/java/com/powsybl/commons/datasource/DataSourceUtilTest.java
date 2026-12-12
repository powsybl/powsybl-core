/**
 * Copyright (c) 2017, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.commons.datasource;

import com.google.common.jimfs.Configuration;
import com.google.common.jimfs.Jimfs;
import com.powsybl.commons.PowsyblException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static com.powsybl.commons.datasource.DataSourceUtil.createDataSource;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @author Mathieu Bague {@literal <mathieu.bague at rte-france.com>}
 * @author Nicolas Rol {@literal <nicolas.rol at rte-france.com>}
 */
class DataSourceUtilTest {
    protected FileSystem fileSystem;
    protected Path testDir;

    @BeforeEach
    void setUp() throws IOException {
        fileSystem = Jimfs.newFileSystem(Configuration.unix());
        testDir = fileSystem.getPath("/tmp");
        Files.createDirectories(testDir);
    }

    @AfterEach
    void tearDown() throws Exception {
        fileSystem.close();
    }

    @Test
    void testOnlyAnEmptyBaseNameWarns() {
        String emptyBaseNameLog = capturedLog(() -> createDataSource(testDir, "", "xiidm", null, null, null));
        assertTrue(emptyBaseNameLog.contains("Datasource base name is empty"));

        String archivesLog = capturedLog(() -> {
            createDataSource(testDir.resolve("out.zip"), null);
            createDataSource(testDir.resolve("out.tar.gz"), null);
        });
        assertFalse(archivesLog.contains("WARN"));
    }

    private static String capturedLog(Runnable action) {
        PrintStream originalErr = System.err;
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        System.setErr(new PrintStream(err, true, StandardCharsets.UTF_8));
        try {
            action.run();
        } finally {
            System.setErr(originalErr);
        }
        return err.toString(StandardCharsets.UTF_8);
    }

    @Test
    void testBaseNameCannotLeaveTheDirectory() {
        for (CompressionFormat compressionFormat : new CompressionFormat[] {null, CompressionFormat.GZIP}) {
            DataSource tar = createDataSource(testDir, "../out", null, ArchiveFormat.TAR, compressionFormat, null);
            assertThrows(IOException.class, () -> tar.newOutputStream(null, "xiidm", false));
        }
        DataSource zip = createDataSource(testDir, "../out", null, ArchiveFormat.ZIP, null, null);
        assertThrows(IOException.class, () -> zip.newOutputStream(null, "xiidm", false));
        assertFalse(Files.exists(fileSystem.getPath("/out.zip")));
        assertFalse(Files.exists(fileSystem.getPath("/out.tar")));
    }

    @Test
    void testGetBaseName() {
        assertEquals("dummy", DataSourceUtil.getBaseName("dummy.xml.gz"));
        assertEquals("dummy", DataSourceUtil.getBaseName("dummy.gz"));
        assertEquals("dummy", DataSourceUtil.getBaseName("dummy"));
        assertEquals("dummy", DataSourceUtil.getBaseName("dummy.v3.gz"));
        assertEquals("dummy.foo", DataSourceUtil.getBaseName("dummy.foo.v3.gz"));
    }

    @Test
    void testCreateDataSource() {
        assertInstanceOf(DirectoryDataSource.class, createDataSource(testDir, "dummy", null, null));
        assertInstanceOf(Bzip2DirectoryDataSource.class, createDataSource(testDir, "dummy", CompressionFormat.BZIP2, null));
        assertInstanceOf(GzDirectoryDataSource.class, createDataSource(testDir, "dummy", CompressionFormat.GZIP, null));
        assertInstanceOf(XZDirectoryDataSource.class, createDataSource(testDir, "dummy", CompressionFormat.XZ, null));
        assertInstanceOf(ZipArchiveDataSource.class, createDataSource(testDir, "dummy", CompressionFormat.ZIP, null));
        assertInstanceOf(ZstdDirectoryDataSource.class, createDataSource(testDir, "dummy", CompressionFormat.ZSTD, null));
    }

    static Stream<Arguments> provideDataSourceCreationCases() {
        return Stream.of(
            // data extension, archive format, compression format, expected class, produced file
            Arguments.of(null, null, null, DirectoryDataSource.class, "dummy.xiidm"),
            Arguments.of("xiidm", null, null, DirectoryDataSource.class, "dummy.xiidm"),
            Arguments.of(null, null, CompressionFormat.GZIP, GzDirectoryDataSource.class, "dummy.xiidm.gz"),
            Arguments.of("xiidm", null, CompressionFormat.ZSTD, ZstdDirectoryDataSource.class, "dummy.xiidm.zst"),
            Arguments.of(null, ArchiveFormat.ZIP, null, ZipArchiveDataSource.class, "dummy.zip"),
            Arguments.of(null, null, CompressionFormat.ZIP, ZipArchiveDataSource.class, "dummy.zip"),
            Arguments.of(null, ArchiveFormat.ZIP, CompressionFormat.ZIP, ZipArchiveDataSource.class, "dummy.zip"),
            Arguments.of("xiidm", ArchiveFormat.ZIP, CompressionFormat.ZIP, ZipArchiveDataSource.class, "dummy.xiidm.zip"),
            Arguments.of(null, ArchiveFormat.TAR, null, TarArchiveDataSource.class, "dummy.tar"),
            Arguments.of(null, ArchiveFormat.TAR, CompressionFormat.GZIP, TarArchiveDataSource.class, "dummy.tar.gz"),
            Arguments.of("xiidm", ArchiveFormat.TAR, CompressionFormat.XZ, TarArchiveDataSource.class, "dummy.xiidm.tar.xz"),
            Arguments.of(null, ArchiveFormat.TAR, CompressionFormat.BZIP2, TarArchiveDataSource.class, "dummy.tar.bz2"),
            Arguments.of(null, ArchiveFormat.TAR, CompressionFormat.ZSTD, TarArchiveDataSource.class, "dummy.tar.zst")
        );
    }

    @ParameterizedTest
    @MethodSource("provideDataSourceCreationCases")
    void testCreateDataSourceWithArchiveFormat(String dataExtension, ArchiveFormat archiveFormat, CompressionFormat compressionFormat,
                                               Class<? extends DataSource> expectedClass, String producedFile) throws IOException {
        DataSource dataSource = createDataSource(testDir, "dummy", dataExtension, archiveFormat, compressionFormat, null);

        assertInstanceOf(expectedClass, dataSource);
        assertEquals("dummy", dataSource.getBaseName());
        assertEquals(dataExtension, dataSource.getDataExtension());
        try (OutputStream os = dataSource.newOutputStream(null, "xiidm", false)) {
            os.write(1);
        }
        assertTrue(Files.exists(testDir.resolve(producedFile)));
        assertTrue(dataSource.exists(null, "xiidm"));
    }

    static Stream<Arguments> provideRequestedFileCases() {
        List<String> xiidm = List.of("xiidm", "xml");
        return Stream.of(
            // requested file, extensions of the exporter, expected class, base name, data extension, produced file
            Arguments.of("out", xiidm, DirectoryDataSource.class, "out", "", "out.xiidm"),
            Arguments.of("out.xiidm", xiidm, DirectoryDataSource.class, "out", "xiidm", "out.xiidm"),
            Arguments.of("network.xml", xiidm, DirectoryDataSource.class, "network", "xiidm", "network.xiidm"),
            Arguments.of("out.json", xiidm, DirectoryDataSource.class, "out.json", "", "out.json.xiidm"),
            Arguments.of("out.v2", xiidm, DirectoryDataSource.class, "out.v2", "", "out.v2.xiidm"),
            Arguments.of("out.gz", xiidm, GzDirectoryDataSource.class, "out", "", "out.xiidm.gz"),
            Arguments.of("out.xiidm.gz", xiidm, GzDirectoryDataSource.class, "out", "xiidm", "out.xiidm.gz"),
            Arguments.of("out.json.gz", xiidm, GzDirectoryDataSource.class, "out.json", "", "out.json.xiidm.gz"),
            Arguments.of("out.zip", xiidm, ZipArchiveDataSource.class, "out", "", "out.zip"),
            Arguments.of("out.xiidm.zip", xiidm, ZipArchiveDataSource.class, "out", "xiidm", "out.xiidm.zip"),
            Arguments.of("out.v2.zip", xiidm, ZipArchiveDataSource.class, "out.v2", "", "out.v2.zip"),
            Arguments.of("out.tar.gz", xiidm, TarArchiveDataSource.class, "out", "", "out.tar.gz"),
            Arguments.of("out.xiidm.tar.gz", xiidm, TarArchiveDataSource.class, "out", "xiidm", "out.xiidm.tar.gz"),
            Arguments.of("out.v2.tar.gz", xiidm, TarArchiveDataSource.class, "out.v2", "", "out.v2.tar.gz"),
            // an exporter which does not declare its extensions keeps the parsed base name and data extension
            Arguments.of("out.json", List.of(), DirectoryDataSource.class, "out", "json", "out.json"),
            Arguments.of("out.v2.zip", List.of(), ZipArchiveDataSource.class, "out", "v2", "out.v2.zip")
        );
    }

    @ParameterizedTest
    @MethodSource("provideRequestedFileCases")
    void testCreateDataSourceFromRequestedFile(String fileName, List<String> dataExtensions, Class<? extends DataSource> expectedClass,
                                               String baseName, String dataExtension, String producedFile) throws IOException {
        DataSource dataSource = createDataSource(testDir.resolve(fileName), dataExtensions, dataExtensions.isEmpty() ? null : dataExtensions.getFirst(), null);

        assertInstanceOf(expectedClass, dataSource);
        assertEquals(baseName, dataSource.getBaseName());
        assertEquals(dataExtension, dataSource.getDataExtension());
        try (OutputStream os = dataSource.newOutputStream(null, dataExtension.isEmpty() ? "xiidm" : dataExtension, false)) {
            os.write(1);
        }
        try (Stream<Path> files = Files.list(testDir)) {
            assertEquals(List.of(producedFile), files.map(f -> f.getFileName().toString()).toList());
        }
    }

    @Test
    void testCreateDataSourceFromRequestedDirectory() {
        Path directory = testDir.resolve("my.dir");
        assertDoesNotThrow(() -> Files.createDirectories(directory));

        DataSource dataSource = createDataSource(directory, List.of("xiidm"), "xiidm", null);

        assertInstanceOf(DirectoryDataSource.class, dataSource);
        assertEquals("my.dir", dataSource.getBaseName());
    }

    @Test
    void testCreateDataSourceWithIncoherentFormats() {
        PowsyblException e = assertThrows(PowsyblException.class,
            () -> createDataSource(testDir, "dummy", null, ArchiveFormat.TAR, CompressionFormat.ZIP, null));
        assertEquals("Incoherence between compression format ZIP and archive format TAR", e.getMessage());
        e = assertThrows(PowsyblException.class,
            () -> createDataSource(testDir, "dummy", null, ArchiveFormat.ZIP, CompressionFormat.GZIP, null));
        assertEquals("Incoherence between compression format GZIP and archive format ZIP", e.getMessage());
    }
}
