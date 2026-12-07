/*
 * Copyright (c) 2024, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.commons.datasource;

import com.google.common.jimfs.Configuration;
import com.google.common.jimfs.Jimfs;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * @author Nicolas Rol {@literal <nicolas.rol at rte-france.com>}
 */
abstract class AbstractArchiveDataSourceTest extends AbstractFileSystemDataSourceTest {
    protected final Set<String> filesInArchive = Set.of(
        "foo", "foo.txt", "foo.iidm", "foo.xiidm", "foo.v3.iidm", "foo.v3", "foo_bar.iidm", "foo_bar", "bar.iidm", "bar");
    protected String archiveWithSubfolders;
    protected String appendException;
    protected ArchiveFormat archiveFormat;

    @BeforeEach
    void setUp() throws Exception {
        fileSystem = Jimfs.newFileSystem(Configuration.unix());
        testDir = fileSystem.getPath("/tmp");
        Files.createDirectories(testDir);
        existingFiles = Set.of(
            "foo", "foo.txt", "foo.iidm", "foo.xiidm", "foo.v3.iidm", "foo.v3", "foo_bar.iidm", "foo_bar", "bar.iidm", "bar");
    }

    @AfterEach
    void tearDown() throws Exception {
        fileSystem.close();
    }

    protected void checkDataSource(AbstractArchiveDataSource dataSource, String zipFileName, String baseName,
                                   String dataExtension, ArchiveFormat archiveFormat,
                                   CompressionFormat compressionFormat, DataSourceObserver observer) {
        assertEquals(testDir, dataSource.getDirectory());
        assertEquals(zipFileName, assertDoesNotThrow(dataSource::getArchiveFilePath).getFileName().toString());
        assertEquals(baseName, dataSource.getBaseName());
        assertEquals(dataExtension, dataSource.getDataExtension());
        assertEquals(archiveFormat, dataSource.getArchiveFormat());
        assertEquals(compressionFormat, dataSource.getCompressionFormat());
        assertEquals(observer, dataSource.getObserver());
    }

    @Test
    void testFileInSubfolder() throws IOException, URISyntaxException {
        // File (through toURI(): URL.getFile() keeps the percent-encoding, e.g. %20 for a space)
        Path path = Path.of(Objects.requireNonNull(getClass().getClassLoader().getResource(archiveWithSubfolders)).toURI());

        // Create the datasource
        DataSource dataSource = DataSource.fromPath(path);

        // All the files are listed, no filter is applied
        Set<String> files = dataSource.listNames(".*");
        assertEquals(4, files.size());
        assertTrue(files.contains("foo.iidm"));
        assertTrue(files.contains("foo_bar.iidm"));
        assertFalse(files.contains("foo_baz.iidm"));
        assertTrue(files.contains("subfolder/foo_baz.iidm"));
        assertTrue(files.contains("subfolder/subsubfolder/foo.v3.iidm"));
    }

    @Test
    void testStreams() throws IOException {
        // Create file
        createFiles(archiveWithSubfolders);
        Path path = fileSystem.getPath(archiveWithSubfolders);

        // Datasource with an observer
        DataSourceObserver observer = new DefaultDataSourceObserver();
        DataSource dataSource = DataSourceUtil.createDataSource(fileSystem.getPath(".").resolve(archiveWithSubfolders), observer);
        assertInstanceOf(ObservableInputStream.class, dataSource.newInputStream("foo.iidm"));
        assertInstanceOf(ObservableOutputStream.class, dataSource.newOutputStream("test.iidm", false));

        // Datasource without an observer
        dataSource = DataSource.fromPath(path);
        try (InputStream inputStream = dataSource.newInputStream("foo.iidm");
             OutputStream outputStream = dataSource.newOutputStream("test.iidm", false)) {
            assertFalse(inputStream instanceof ObservableInputStream);
            assertFalse(outputStream instanceof ObservableOutputStream);
        }
    }

    @Test
    void testErrorOnAppend() throws IOException {
        // File
        Path path = testDir.resolve(archiveWithSubfolders);
        Files.createFile(path);

        // Create the datasource
        DataSource dataSource = DataSource.fromPath(path);

        UnsupportedOperationException exception = assertThrows(UnsupportedOperationException.class, () -> {
            try (OutputStream ignored = dataSource.newOutputStream("foo.bar", true)) {
                fail();
            }
        });
        assertEquals(appendException, exception.getMessage());
    }

    protected abstract AbstractArchiveDataSource createArchiveDataSource();

    protected abstract AbstractArchiveDataSource createArchiveDataSource(String archiveFileName, String baseName, String dataExtension);

    private void writeEntries(String archiveFileName, String... entries) throws IOException {
        DataSource writer = createArchiveDataSource(archiveFileName, "writer", null);
        for (String entry : entries) {
            try (OutputStream os = writer.newOutputStream(entry, false)) {
                os.write(entry.getBytes(StandardCharsets.UTF_8));
            }
        }
    }

    private static void writeXiidm(DataSource dataSource, String content) throws IOException {
        try (OutputStream os = dataSource.newOutputStream(null, "xiidm", false)) {
            os.write(content.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static String read(ReadOnlyDataSource dataSource, String suffix, String ext) throws IOException {
        try (InputStream is = dataSource.newInputStream(suffix, ext)) {
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void testUniqueEntryWithOtherBaseNameIsResolved() throws IOException {
        writeEntries("archive.bin", "network.xiidm", "network_mapping.csv", "other.txt");
        AbstractArchiveDataSource dataSource = createArchiveDataSource("archive.bin", "renamed", null);

        assertTrue(dataSource.exists(null, "xiidm"));
        assertEquals("network.xiidm", read(dataSource, null, "xiidm"));
        assertTrue(dataSource.exists("_mapping", "csv"));
        assertEquals("network_mapping.csv", read(dataSource, "_mapping", "csv"));
        assertFalse(dataSource.exists(null, "json"));
        assertNull(dataSource.newInputStream(null, "json"));
        assertFalse(dataSource.exists("_other", "csv"));
    }

    @Test
    void testExactEntryWinsOverOtherCandidates() throws IOException {
        writeEntries("archive.bin", "network.xiidm", "renamed.xiidm");
        AbstractArchiveDataSource dataSource = createArchiveDataSource("archive.bin", "renamed", null);

        assertEquals("renamed.xiidm", read(dataSource, null, "xiidm"));
    }

    @Test
    void testResolutionListsTheArchiveOnce() throws IOException {
        writeEntries("archive.bin", "network.xiidm", "renamed.json");
        AbstractArchiveDataSource spied = spy(createArchiveDataSource("archive.bin", "renamed", null));

        assertEquals("renamed.json", spied.resolveEntryName(null, "json"));
        assertEquals("network.xiidm", spied.resolveEntryName(null, "xiidm"));
        assertEquals("renamed.csv", spied.resolveEntryName(null, "csv"));

        verify(spied, times(3)).listNames(".*");
        verify(spied, never()).exists(anyString());
    }

    @Test
    void testAmbiguousEntriesAreNotResolved() throws IOException {
        writeEntries("archive.bin", "first.xiidm", "second.xiidm");
        AbstractArchiveDataSource dataSource = createArchiveDataSource("archive.bin", "renamed", null);

        assertFalse(dataSource.exists(null, "xiidm"));
        assertNull(dataSource.newInputStream(null, "xiidm"));
    }

    @Test
    void testNoFallbackWithoutExtension() throws IOException {
        writeEntries("archive.bin", "network", "network.xiidm");
        AbstractArchiveDataSource dataSource = createArchiveDataSource("archive.bin", "renamed", null);

        assertFalse(dataSource.exists(null, null));
        assertFalse(dataSource.exists(null, ""));
        assertFalse(dataSource.exists("_mapping", null));
    }

    @Test
    void testOutputOverwritesUniqueEntryWithOtherBaseName() throws IOException {
        writeEntries("archive.bin", "network.xiidm", "other.txt");
        AbstractArchiveDataSource dataSource = createArchiveDataSource("archive.bin", "renamed", null);

        writeXiidm(dataSource, "updated");

        assertEquals(Set.of("network.xiidm", "other.txt"), dataSource.listNames(".*"));
        assertEquals("updated", read(dataSource, null, "xiidm"));
    }

    @Test
    void testOutputCreatesExactEntryWhenNoCandidate() throws IOException {
        writeEntries("archive.bin", "other.txt");
        AbstractArchiveDataSource dataSource = createArchiveDataSource("archive.bin", "renamed", null);

        writeXiidm(dataSource, "new");

        assertEquals(Set.of("renamed.xiidm", "other.txt"), dataSource.listNames(".*"));
    }

    @Test
    void testClosingTheOutputStreamTwiceIsHarmless() throws IOException {
        AbstractArchiveDataSource dataSource = createArchiveDataSource("archive.bin", "base", null);
        OutputStream os = dataSource.newOutputStream("foo.txt", false);
        os.write(1);
        os.close();

        assertDoesNotThrow(os::close);
        assertTrue(dataSource.exists("foo.txt"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"../outside.bin", "sub/../../outside.bin", "/outside.bin"})
    void testArchiveOutsideTheDirectoryIsRejected(String archiveFileName) throws IOException {
        AbstractArchiveDataSource dataSource = createArchiveDataSource(archiveFileName, "base", null);

        IOException e = assertThrows(IOException.class, () -> dataSource.newOutputStream("foo.txt", false));
        assertTrue(e.getMessage().contains("is not located inside the data source directory"));
        assertThrows(IOException.class, () -> dataSource.exists("foo.txt"));
        assertThrows(IOException.class, () -> dataSource.listNames(".*"));
        assertEquals(0, countFilesIn(testDir));
        assertFalse(Files.exists(fileSystem.getPath("/outside.bin")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"../base", "sub/../../base", "/base"})
    void testEntryOutsideTheArchiveIsRejected(String baseName) throws IOException {
        AbstractArchiveDataSource dataSource = createArchiveDataSource("archive.bin", baseName, null);

        IOException e = assertThrows(IOException.class, () -> dataSource.newOutputStream(null, "xiidm", false));
        assertTrue(e.getMessage().contains("is not a valid archive entry name"));
        assertEquals(0, countFilesIn(testDir));
    }

    @Test
    void testEntryInSubfolderIsAccepted() throws IOException {
        AbstractArchiveDataSource dataSource = createArchiveDataSource("archive.bin", "sub/base", null);

        writeXiidm(dataSource, "content");

        assertEquals(Set.of("sub/base.xiidm"), dataSource.listNames(".*"));
    }

    private static long countFilesIn(Path directory) throws IOException {
        try (Stream<Path> files = Files.list(directory)) {
            return files.count();
        }
    }

    @Test
    void testMissingArchiveHasNoCandidate() throws IOException {
        AbstractArchiveDataSource dataSource = createArchiveDataSource("missing.bin", "renamed", null);

        assertFalse(dataSource.exists(null, "xiidm"));
        assertNull(dataSource.newInputStream(null, "xiidm"));
    }

    @Test
    void testDataExtensionOfTheArchiveNameIsNotAFilter() throws IOException {
        writeEntries("archive.bin", "archive.xiidm");
        AbstractArchiveDataSource dataSource = createArchiveDataSource("archive.bin", "archive", "v2");

        assertEquals("v2", dataSource.getDataExtension());
        assertTrue(dataSource.isDataExtension("v2"));
        assertTrue(dataSource.isDataExtension("xiidm"));
    }

    @Test
    void testDataExtensionCarriedByAnEntryIsAFilter() throws IOException {
        writeEntries("archive.bin", "archive.jiidm", "archive.xiidm");
        AbstractArchiveDataSource dataSource = createArchiveDataSource("archive.bin", "archive", "xiidm");

        assertTrue(dataSource.isDataExtension("xiidm"));
        assertFalse(dataSource.isDataExtension("jiidm"));
    }

    @Test
    void testDataExtensionWithMissingArchiveIsAFilter() {
        AbstractArchiveDataSource dataSource = createArchiveDataSource("missing.bin", "archive", "v2");

        assertTrue(dataSource.isDataExtension("v2"));
        assertFalse(dataSource.isDataExtension("xiidm"));
    }

    @Test
    void testRenamedArchiveCreatedFromPath() throws IOException {
        String archiveFileName = getFileName("archive", null, compressionFormat);
        writeEntries(archiveFileName, "network.xiidm");

        DataSource dataSource = DataSource.fromPath(testDir.resolve(archiveFileName));

        assertEquals("archive", dataSource.getBaseName());
        assertTrue(dataSource.exists(null, "xiidm"));
        assertEquals("network.xiidm", read(dataSource, null, "xiidm"));
    }

    @Test
    void testDottedArchiveNameCreatedFromPath() throws IOException {
        String archiveFileName = getFileName("out.v2", null, compressionFormat);
        writeEntries(archiveFileName, "out.v2.xiidm");

        DataSource dataSource = DataSource.fromPath(testDir.resolve(archiveFileName));

        assertEquals("out", dataSource.getBaseName());
        assertEquals("v2", dataSource.getDataExtension());
        assertTrue(dataSource.isDataExtension("xiidm"));
        assertTrue(dataSource.exists(null, "xiidm"));
        assertEquals("out.v2.xiidm", read(dataSource, null, "xiidm"));
    }

    @Test
    void testMissingArchive() throws IOException {
        AbstractArchiveDataSource dataSource = createArchiveDataSource();
        assertFalse(dataSource.exists("test.bar"));
        assertNull(dataSource.newInputStream("test.bar"));
    }

    @Test
    void testWrongTypeOfFile() throws IOException {
        Files.createFile(testDir.resolve("foo.bar"));
        AbstractArchiveDataSource dataSource = createArchiveDataSource();
        assertThrows(IOException.class, () -> dataSource.exists("test.bar"));
    }

    @Override
    protected String getContainerPath(String containerFileName, String baseName, String dataExtension,
                                      CompressionFormat compressionFormat) {
        return testDir + "/" + (containerFileName != null ?
            containerFileName : getFileName(baseName, dataExtension, compressionFormat));
    }

    @Override
    protected String getDatasourcePath(String containerFileName, String baseName, String dataExtension,
                                       CompressionFormat compressionFormat) {
        return getContainerPath(containerFileName, baseName, dataExtension, compressionFormat);
    }

}
