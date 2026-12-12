/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.iidm.network;

import com.powsybl.commons.PowsyblException;
import com.powsybl.commons.datasource.ArchiveFormat;
import com.powsybl.commons.datasource.CompressionFormat;
import com.powsybl.commons.datasource.DataSource;
import com.powsybl.commons.datasource.DirectoryDataSource;
import com.powsybl.commons.datasource.TarArchiveDataSource;
import com.powsybl.commons.datasource.ZipArchiveDataSource;
import com.powsybl.commons.report.PowsyblCoreReportResourceBundle;
import com.powsybl.commons.report.ReportNode;
import com.powsybl.commons.test.PowsyblTestReportResourceBundle;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mockito;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Nicolas Rol {@literal <nicolas.rol at rte-france.com>}
 */
class NetworkWriterTest extends AbstractConvertersTest {

    private static class RecordingExporter implements Exporter {
        private final List<String> supportedExtensions;
        private final List<DataSource> dataSources = new ArrayList<>();
        private Properties parameters;
        private ReportNode reportNode;

        RecordingExporter(List<String> supportedExtensions) {
            this.supportedExtensions = supportedExtensions;
        }

        @Override
        public String getFormat() {
            return TEST_FORMAT;
        }

        @Override
        public String getComment() {
            return "Recording exporter";
        }

        @Override
        public String getExtension() {
            return supportedExtensions.isEmpty() ? null : supportedExtensions.getFirst();
        }

        @Override
        public List<String> getSupportedExtensions() {
            return supportedExtensions;
        }

        @Override
        public void export(Network network, Properties parameters, DataSource dataSource, ReportNode reportNode) {
            this.dataSources.add(dataSource);
            this.parameters = parameters;
            this.reportNode = reportNode;
        }

        DataSource dataSource() {
            assertEquals(1, dataSources.size());
            return dataSources.getFirst();
        }
    }

    private final Network network = Mockito.spy(Network.class);

    private static Network.Writer writerOf(Network network, Path file, RecordingExporter exporter) {
        return network.newWriter(file).setFormat(TEST_FORMAT).setExportersLoader(new ExportersLoaderList(exporter));
    }

    static Stream<Arguments> provideRequestedFiles() {
        List<String> tst = List.of("tst");
        return Stream.of(
            // requested file, extensions declared by the exporter, base name, data extension of the data source
            Arguments.of("out", tst, "out", ""),
            Arguments.of("out.tst", tst, "out", "tst"),
            Arguments.of("out.v2", tst, "out.v2", ""),
            Arguments.of("out.v2.zip", tst, "out.v2", ""),
            Arguments.of("out.tst.tar.gz", tst, "out", "tst"),
            Arguments.of("out.v2", List.of(), "out", "v2"),
            Arguments.of("out.v2.zip", List.of(), "out", "v2")
        );
    }

    @ParameterizedTest
    @MethodSource("provideRequestedFiles")
    void testRequestedFileIsSplitWithTheExtensionsOfTheExporter(String fileName, List<String> extensions, String baseName, String dataExtension) {
        RecordingExporter exporter = new RecordingExporter(extensions);

        writerOf(network, fileSystem.getPath(WORK_FOLDER + fileName), exporter).write();

        assertEquals(baseName, exporter.dataSource().getBaseName());
        assertEquals(dataExtension, exporter.dataSource().getDataExtension());
    }

    @Test
    void testRequestedDirectory() throws IOException {
        Path directory = Files.createDirectories(fileSystem.getPath(WORK_FOLDER + "my.dir"));
        RecordingExporter exporter = new RecordingExporter(List.of("tst"));

        writerOf(network, directory, exporter).write();

        assertInstanceOf(DirectoryDataSource.class, exporter.dataSource());
        assertEquals("my.dir", exporter.dataSource().getBaseName());
    }

    @Test
    void testBaseNameIsNotParsed() throws IOException {
        Path directory = Files.createDirectories(fileSystem.getPath(WORK_FOLDER + "dir"));
        RecordingExporter exporter = new RecordingExporter(List.of("tst"));

        network.newWriter(directory, "out.v2.tst")
            .setFormat(TEST_FORMAT).setExportersLoader(new ExportersLoaderList(exporter)).write();

        assertInstanceOf(DirectoryDataSource.class, exporter.dataSource());
        assertEquals("out.v2.tst", exporter.dataSource().getBaseName());
    }

    @Test
    void testArchiveAndCompressionFormats() throws IOException {
        Path directory = Files.createDirectories(fileSystem.getPath(WORK_FOLDER + "dir"));
        RecordingExporter exporter = new RecordingExporter(List.of("tst"));
        Network.Writer writer = network.newWriter(directory, "out").setFormat(TEST_FORMAT).setExportersLoader(new ExportersLoaderList(exporter));

        writer.setArchiveFormat(ArchiveFormat.TAR).setCompressionFormat(CompressionFormat.GZIP).write();
        writer.setArchiveFormat(ArchiveFormat.ZIP).setCompressionFormat(null).write();

        assertInstanceOf(TarArchiveDataSource.class, exporter.dataSources.get(0));
        assertInstanceOf(ZipArchiveDataSource.class, exporter.dataSources.get(1));
    }

    @Test
    void testFormatsRequireADirectoryAndABaseName() {
        RecordingExporter exporter = new RecordingExporter(List.of("tst"));
        Network.Writer fileWriter = writerOf(network, path, exporter).setArchiveFormat(ArchiveFormat.ZIP);
        Network.Writer dataSourceWriter = network.newWriter(new DirectoryDataSource(fileSystem.getPath(WORK_FOLDER), "out"))
            .setFormat(TEST_FORMAT).setExportersLoader(new ExportersLoaderList(exporter)).setCompressionFormat(CompressionFormat.GZIP);

        PowsyblException e = assertThrows(PowsyblException.class, fileWriter::write);
        assertEquals("Archive and compression formats can only be set when writing to a directory and a base name", e.getMessage());
        e = assertThrows(PowsyblException.class, dataSourceWriter::write);
        assertEquals("Archive and compression formats can only be set when writing to a directory and a base name", e.getMessage());
    }

    @Test
    void testDataSourceIsUsedAsIs() {
        DataSource dataSource = new DirectoryDataSource(fileSystem.getPath(WORK_FOLDER), "out");
        RecordingExporter exporter = new RecordingExporter(List.of("tst"));

        network.newWriter(dataSource).setFormat(TEST_FORMAT).setExportersLoader(new ExportersLoaderList(exporter)).write();

        assertSame(dataSource, exporter.dataSource());
    }

    @Test
    void testParametersAndReportNodeAreGivenToTheExporter() {
        RecordingExporter exporter = new RecordingExporter(List.of());
        Properties parameters = new Properties();
        ReportNode reportNode = ReportNode.newRootReportNode()
            .withResourceBundles(PowsyblTestReportResourceBundle.TEST_BASE_NAME, PowsyblCoreReportResourceBundle.BASE_NAME)
            .withMessageTemplate("reportTest")
            .build();

        writerOf(network, path, exporter).setParameters(parameters).setReportNode(reportNode).write();

        assertSame(parameters, exporter.parameters);
        assertSame(reportNode, exporter.reportNode);
    }

    @Test
    void testFormatIsMandatory() {
        Network.Writer writer = network.newWriter(path);

        PowsyblException e = assertThrows(PowsyblException.class, writer::write);
        assertEquals("No export format specified for network export", e.getMessage());
    }

    @Test
    void testUnsupportedFormat() {
        Network.Writer writer = network.newWriter(path).setFormat(UNSUPPORTED_FORMAT).setExportersLoader(new ExportersLoaderList(new RecordingExporter(List.of())));

        PowsyblException e = assertThrows(PowsyblException.class, writer::write);
        assertEquals("Export format " + UNSUPPORTED_FORMAT + " not supported", e.getMessage());
    }

    @Test
    void testDestinationIsMandatory() {
        assertThrows(NullPointerException.class, () -> network.newWriter((Path) null));
        assertThrows(NullPointerException.class, () -> network.newWriter(null, "out"));
        assertThrows(NullPointerException.class, () -> network.newWriter(path, null));
        assertThrows(NullPointerException.class, () -> network.newWriter((DataSource) null));
        Properties parameters = new Properties();
        assertThrows(NullPointerException.class, () -> network.write(TEST_FORMAT, parameters, (Path) null));
    }

    @Test
    void testMissingDirectory() {
        Path missingDirectory = fileSystem.getPath(WORK_FOLDER + "missing");
        ExportersLoader loader = new ExportersLoaderList(new TestExporter());

        Network.Writer writer = network.newWriter(missingDirectory, "out")
            .setExportersLoader(loader)
            .setFormat(TEST_FORMAT)
            .setParameters(new Properties());
        PowsyblException e = assertThrows(PowsyblException.class, writer::write);
        assertEquals("Datasource directory has to be a directory", e.getMessage());
    }

    @Test
    void testWriteToDirectoryAndBaseName() throws IOException {
        Path directory = Files.createDirectories(fileSystem.getPath(WORK_FOLDER + "dir"));
        ExportersLoader loader = new ExportersLoaderList(new TestExporter());

        Properties parameters = new Properties();
        network.newWriter(directory, "out.v2")
            .setExportersLoader(loader)
            .setFormat(TEST_FORMAT)
            .setParameters(parameters)
            .setArchiveFormat(ArchiveFormat.ZIP)
            .setCompressionFormat(CompressionFormat.ZIP)
            .write();
        network.newWriter(directory, "other")
            .setExportersLoader(loader)
            .setFormat(TEST_FORMAT)
            .setParameters(parameters)
            .setArchiveFormat(ArchiveFormat.TAR)
            .setCompressionFormat(CompressionFormat.GZIP)
            .write();

        assertTrue(Files.exists(directory.resolve("out.v2.zip")));
        assertTrue(Files.exists(directory.resolve("other.tar.gz")));
    }
}
