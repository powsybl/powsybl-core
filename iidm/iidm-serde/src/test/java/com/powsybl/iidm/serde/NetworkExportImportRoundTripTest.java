/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.iidm.serde;

import com.powsybl.commons.PowsyblException;
import com.powsybl.commons.datasource.ArchiveFormat;
import com.powsybl.commons.datasource.CompressionFormat;
import com.powsybl.commons.datasource.DataSource;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.test.EurostagTutorialExample1Factory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Exports a network to a file name chosen by the caller, optionally renames the produced file, and reads it back.
 *
 * @author Nicolas Rol {@literal <nicolas.rol at rte-france.com>}
 */
class NetworkExportImportRoundTripTest extends AbstractIidmSerDeTest {

    static Stream<Arguments> provideRequestedAndProducedNames() {
        return Stream.of(
            // requested name, produced file, entry of the produced archive (null if the file is not an archive)
            Arguments.of("out", "out.xiidm", null),
            Arguments.of("out.xiidm", "out.xiidm", null),
            Arguments.of("network.xml", "network.xiidm", null),
            Arguments.of("out.json", "out.json.xiidm", null),
            Arguments.of("out.v2", "out.v2.xiidm", null),
            Arguments.of("out.gz", "out.xiidm.gz", null),
            Arguments.of("out.xiidm.gz", "out.xiidm.gz", null),
            Arguments.of("out.json.gz", "out.json.xiidm.gz", null),
            Arguments.of("out.zip", "out.zip", "out.xiidm"),
            Arguments.of("out.xiidm.zip", "out.xiidm.zip", "out.xiidm"),
            Arguments.of("out.v2.zip", "out.v2.zip", "out.v2.xiidm"),
            Arguments.of("out.tar.gz", "out.tar.gz", "out.xiidm"),
            Arguments.of("out.xiidm.tar.gz", "out.xiidm.tar.gz", "out.xiidm"),
            Arguments.of("out.v2.tar.gz", "out.v2.tar.gz", "out.v2.xiidm")
        );
    }

    private Network export(String requestedName) {
        Network network = EurostagTutorialExample1Factory.create();
        network.write("XIIDM", new Properties(), tmpDir.resolve(requestedName));
        return network;
    }

    private Set<String> filesInTmpDir() throws IOException {
        try (Stream<Path> files = Files.list(tmpDir)) {
            return files.map(file -> file.getFileName().toString()).collect(Collectors.toSet());
        }
    }

    private static void assertSameNetwork(Network expected, Network actual) {
        assertEquals(serialize(expected), serialize(actual));
    }

    private static String serialize(Network network) {
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        NetworkSerDe.write(network, os);
        return os.toString(StandardCharsets.UTF_8);
    }

    @ParameterizedTest
    @MethodSource("provideRequestedAndProducedNames")
    void testProducedFile(String requestedName, String producedName, String archiveEntry) throws IOException {
        export(requestedName);

        assertEquals(Set.of(producedName), filesInTmpDir());
        if (archiveEntry != null) {
            assertEquals(Set.of(archiveEntry), DataSource.fromPath(tmpDir.resolve(producedName)).listNames(".*"));
        }
    }

    @ParameterizedTest
    @MethodSource("provideRequestedAndProducedNames")
    void testRoundTrip(String requestedName, String producedName) {
        Network network = export(requestedName);

        assertSameNetwork(network, Network.read(tmpDir.resolve(producedName)));
    }

    @ParameterizedTest
    @MethodSource("provideRequestedAndProducedNames")
    void testRoundTripAfterRename(String requestedName, String producedName) throws IOException {
        Network network = export(requestedName);
        Path renamed = Files.move(tmpDir.resolve(producedName), tmpDir.resolve("renamed_" + producedName));

        assertSameNetwork(network, Network.read(renamed));
    }

    static Stream<Arguments> provideBaseNameAndFormats() {
        return Stream.of(
            // base name, archive format, compression format, produced file, entry of the produced archive
            Arguments.of("out", null, null, "out.xiidm", null),
            Arguments.of("out", null, CompressionFormat.GZIP, "out.xiidm.gz", null),
            Arguments.of("out", ArchiveFormat.ZIP, null, "out.zip", "out.xiidm"),
            Arguments.of("out", null, CompressionFormat.ZIP, "out.zip", "out.xiidm"),
            Arguments.of("out", ArchiveFormat.TAR, null, "out.tar", "out.xiidm"),
            Arguments.of("out", ArchiveFormat.TAR, CompressionFormat.GZIP, "out.tar.gz", "out.xiidm"),
            Arguments.of("out", ArchiveFormat.TAR, CompressionFormat.XZ, "out.tar.xz", "out.xiidm"),
            Arguments.of("out", ArchiveFormat.TAR, CompressionFormat.ZSTD, "out.tar.zst", "out.xiidm"),
            Arguments.of("out.v2", null, null, "out.v2.xiidm", null),
            Arguments.of("out.v2", ArchiveFormat.ZIP, null, "out.v2.zip", "out.v2.xiidm"),
            Arguments.of("out.v2", ArchiveFormat.TAR, CompressionFormat.GZIP, "out.v2.tar.gz", "out.v2.xiidm"),
            Arguments.of("out.xiidm", null, null, "out.xiidm.xiidm", null)
        );
    }

    @ParameterizedTest
    @MethodSource("provideBaseNameAndFormats")
    void testBaseNameRoundTrip(String baseName, ArchiveFormat archiveFormat, CompressionFormat compressionFormat,
                               String producedName, String archiveEntry) throws IOException {
        Network network = EurostagTutorialExample1Factory.create();

        network.newWriter(tmpDir, baseName)
            .setParameters(new Properties())
            .setFormat("XIIDM")
            .setArchiveFormat(archiveFormat)
            .setCompressionFormat(compressionFormat)
            .write();

        assertEquals(Set.of(producedName), filesInTmpDir());
        if (archiveEntry != null) {
            assertEquals(Set.of(archiveEntry), DataSource.fromPath(tmpDir.resolve(producedName)).listNames(".*"));
        }
        assertSameNetwork(network, Network.read(tmpDir.resolve(producedName)));
    }

    @Test
    void testArchiveWithSeveralEntriesIsReadWithTheExtensionOfItsName() throws IOException {
        Network network = export("out.zip");
        byte[] xiidm;
        try (var is = DataSource.fromPath(tmpDir.resolve("out.zip")).newInputStream("out.xiidm")) {
            xiidm = is.readAllBytes();
        }
        try (var zos = new java.util.zip.ZipOutputStream(Files.newOutputStream(tmpDir.resolve("out.xiidm.zip")))) {
            zos.putNextEntry(new java.util.zip.ZipEntry("out.jiidm"));
            zos.write("{}".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            zos.putNextEntry(new java.util.zip.ZipEntry("out.xiidm"));
            zos.write(xiidm);
            zos.closeEntry();
        }

        assertSameNetwork(network, Network.read(tmpDir.resolve("out.xiidm.zip")));
    }

    @Test
    void testWriterRoundTrip() throws IOException {
        Network network = EurostagTutorialExample1Factory.create();

        network.newWriter(tmpDir, "out.v2").setFormat("XIIDM").setArchiveFormat(ArchiveFormat.TAR)
            .setCompressionFormat(CompressionFormat.GZIP).write();

        assertEquals(Set.of("out.v2.tar.gz"), filesInTmpDir());
        assertSameNetwork(network, Network.read(tmpDir.resolve("out.v2.tar.gz")));
    }

    @ParameterizedTest
    @CsvSource({"JIIDM,json,jiidm", "BIIDM,bin,biidm"})
    void testOtherFormatsRoundTrip(String format, String extension, String usedExtension) throws IOException {
        Network network = EurostagTutorialExample1Factory.create();

        network.write(format, new Properties(), tmpDir.resolve("out." + extension));
        network.write(format, new Properties(), tmpDir.resolve("other.v2.zip"));

        assertThat(filesInTmpDir()).containsExactlyInAnyOrder("out." + usedExtension, "other.v2.zip");
        assertSameNetwork(network, Network.read(tmpDir.resolve("out." + usedExtension)));
        assertSameNetwork(network, Network.read(tmpDir.resolve("other.v2.zip")));
    }

    @Test
    void testSingleFileCompressedWithoutDataExtensionIsNotReadable() throws IOException {
        export("out.xiidm.gz");
        Path renamed = Files.move(tmpDir.resolve("out.xiidm.gz"), tmpDir.resolve("renamed.gz"));

        PowsyblException e = assertThrows(PowsyblException.class, () -> Network.read(renamed));
        assertEquals("Unsupported file format or invalid file.", e.getMessage());
    }
}
