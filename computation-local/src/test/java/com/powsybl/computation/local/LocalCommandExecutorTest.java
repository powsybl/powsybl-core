/**
 * Copyright (c) 2019, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.computation.local;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @author Yichen TANG {@literal <yichen.tang at rte-france.com>}
 */
class LocalCommandExecutorTest {

    private static final class FakeUnixLocalCommandExecutor extends UnixLocalCommandExecutor {
        @Override
        protected int execute(List<String> cmdLs, Path workingDir, Path outFile, Path errFile, long timeout) throws IOException, InterruptedException {
            return 0;
        }
    }

    private static final class FakeWinLocalCommandExecutor extends WindowsLocalCommandExecutor {
        @Override
        protected int execute(List<String> cmdLs, Path workingDir, Path outFile, Path errFile, long timeout) throws IOException, InterruptedException {
            return 0;
        }
    }

    @Test
    void testUnix(@TempDir Path workdir) throws IOException, InterruptedException {
        FakeUnixLocalCommandExecutor unixFake = new FakeUnixLocalCommandExecutor();
        Path errFile = workdir.resolve("outFile");
        Path outFile = workdir.resolve("errFile");
        // Simple program
        unixFake.execute("program", Collections.emptyList(), outFile, errFile, workdir, Collections.emptyMap());
        // Program with space
        unixFake.execute("program with space", Collections.emptyList(), outFile, errFile, workdir, Collections.emptyMap());
        // Program with args
        unixFake.execute("program", List.of("arg1"), outFile, errFile, workdir, Collections.emptyMap());
    }

    @Test
    void testWindows(@TempDir Path workdir) throws IOException, InterruptedException {
        FakeWinLocalCommandExecutor winFake = new FakeWinLocalCommandExecutor();
        Path errFile = workdir.resolve("outFile");
        Path outFile = workdir.resolve("errFile");
        // Simple program
        winFake.execute("program", Collections.emptyList(), outFile, errFile, workdir, Collections.emptyMap());
        // Program with space
        winFake.execute("program with space", Collections.emptyList(), outFile, errFile, workdir, Collections.emptyMap());
        // Program with args
        winFake.execute("program", List.of("arg1"), outFile, errFile, workdir, Collections.emptyMap());
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void testWindowsLocalCommandExecutor(@TempDir Path tempDir) throws IOException, InterruptedException {
        WindowsLocalCommandExecutor windowsLocalCommandExecutor = new WindowsLocalCommandExecutor();
        Path outPath = tempDir.resolve("out");
        Path errPath = tempDir.resolve("err");
        int exitCode;

        // Built-in command
        exitCode = windowsLocalCommandExecutor.execute("echo", 5, List.of("Hello World"), outPath, errPath, tempDir, Collections.emptyMap());
        assertTrue(Files.readString(outPath).contains("Hello World"));
        assertTrue(Files.readString(errPath).isEmpty());
        assertEquals(0, exitCode);

        // Executable
        Files.delete(outPath);
        exitCode = windowsLocalCommandExecutor.execute("whoami.exe", 5, List.of(), outPath, errPath, tempDir, Collections.emptyMap());
        // whoami output uses the OEM code page; user/domain names may be non-ASCII
        assertFileHasContent(outPath);
        assertTrue(Files.readString(errPath).isEmpty());
        assertEquals(0, exitCode);

        // Batch file, and environment variable
        Files.delete(outPath);
        Files.writeString(tempDir.resolve("my_batch.bat"), "@echo %~1%MY_VAR% !");
        exitCode = windowsLocalCommandExecutor.execute("my_batch.bat", 5, List.of("Hello"), outPath, errPath, tempDir, Map.of("MY_VAR", " World"));
        assertTrue(Files.readString(outPath).contains("Hello World !"));
        assertTrue(Files.readString(errPath).isEmpty());
        assertEquals(0, exitCode);

        // Spaces and some special characters
        Files.delete(outPath);
        Files.writeString(tempDir.resolve("my @ batch (copy).bat"), "@echo Hello, World");
        exitCode = windowsLocalCommandExecutor.execute("my @ batch (copy).bat", 5, List.of(), outPath, errPath, tempDir, Collections.emptyMap());
        assertTrue(Files.readString(outPath).contains("Hello, World"));
        assertTrue(Files.readString(errPath).isEmpty());
        assertEquals(0, exitCode);

        // Non zero exit code
        Files.delete(outPath);
        Files.writeString(tempDir.resolve("my_batch_which_fails.bat"), "@exit /B 37");
        exitCode = windowsLocalCommandExecutor.execute("my_batch_which_fails.bat", 5, List.of(), outPath, errPath, tempDir, Map.of("MY_VAR", " World"));
        assertTrue(Files.readString(outPath).isEmpty());
        assertTrue(Files.readString(errPath).isEmpty());
        assertEquals(37, exitCode);

        // Program not found
        Files.delete(outPath);
        Path nonExistentProgram = tempDir.resolve("non_existent_program.exe");
        exitCode = windowsLocalCommandExecutor.execute(nonExistentProgram.toString(), 5, List.of(), outPath, errPath, tempDir, Map.of("MY_VAR", " World"));
        assertTrue(Files.readString(outPath).isEmpty());
        // cmd.exe writes its error message in the OEM code page which may not be
        // valid UTF-8: check the byte size rather than decoding the content.
        assertFileHasContent(errPath);
        assertEquals(1, exitCode);
    }

    private static void assertFileHasContent(Path path) throws IOException {
        // Checking the byte size handles any encoding. More than 3 bytes so that
        // a lone line break ("\r\n") is not mistaken for actual content.
        assertTrue(Files.size(path) > 3);
    }

}
