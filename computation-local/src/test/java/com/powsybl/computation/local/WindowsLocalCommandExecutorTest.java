/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.computation.local;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Most OS-independent tests of the command line built by {@link WindowsLocalCommandExecutor}.
 * Most tests intercept the launch of the process, so that no {@code cmd} is required and these tests are OS-independent
 */
class WindowsLocalCommandExecutorTest {

    private static final class CapturingWindowsExecutor extends WindowsLocalCommandExecutor {
        private int exitCode = 0;
        private int callCount = 0;
        private List<String> cmdLs;
        private Path workingDir;
        private Path outFile;
        private Path errFile;
        private long timeout;

        @Override
        protected int execute(List<String> cmdLs, Path workingDir, Path outFile, Path errFile, long timeout) {
            this.callCount++;
            this.cmdLs = cmdLs;
            this.workingDir = workingDir;
            this.outFile = outFile;
            this.errFile = errFile;
            this.timeout = timeout;
            return exitCode;
        }
    }

    @TempDir
    Path tempDir;

    private Path outFile;
    private Path errFile;
    private String wd;
    private CapturingWindowsExecutor capturingWindowsExecutor;

    @BeforeEach
    void setUp() {
        outFile = tempDir.resolve("out");
        errFile = tempDir.resolve("err");
        wd = tempDir.toAbsolutePath().toString();
        capturingWindowsExecutor = new CapturingWindowsExecutor();
    }

    private String defaultEnvPrefix() {
        return "set \"TEMP=" + wd + "\" & set \"TMP=" + wd + "\" & ";
    }

    private String internalCmd() {
        assertEquals(3, capturingWindowsExecutor.cmdLs.size());
        assertEquals("cmd", capturingWindowsExecutor.cmdLs.get(0));
        assertEquals("/c", capturingWindowsExecutor.cmdLs.get(1));
        return capturingWindowsExecutor.cmdLs.get(2);
    }

    @Test
    void testWithoutTimeout() throws IOException, InterruptedException {
        int exitCode = capturingWindowsExecutor.execute("echo", List.of("a", "b"), outFile, errFile, tempDir, Map.of());

        assertEquals(0, exitCode);
        assertEquals(1, capturingWindowsExecutor.callCount);
        assertEquals(-1L, capturingWindowsExecutor.timeout);
        assertEquals(tempDir, capturingWindowsExecutor.workingDir);
        assertEquals(outFile, capturingWindowsExecutor.outFile);
        assertEquals(errFile, capturingWindowsExecutor.errFile);
        assertEquals(defaultEnvPrefix() + "echo \"a\" \"b\"", internalCmd());
    }

    @Test
    void testWithTimeout() throws IOException, InterruptedException {
        capturingWindowsExecutor.exitCode = 0;
        int exitCode = capturingWindowsExecutor.execute("echo", 42, List.of("Hello World"), outFile, errFile, tempDir, Map.of());

        assertEquals(0, exitCode);
        assertEquals(42L, capturingWindowsExecutor.timeout);
        assertEquals(defaultEnvPrefix() + "echo \"Hello World\"", internalCmd());
    }

    @Test
    void testExitCodeIsPropagated() throws IOException, InterruptedException {
        capturingWindowsExecutor.exitCode = 37;
        assertEquals(37, capturingWindowsExecutor.execute("echo", 5, List.of(), outFile, errFile, tempDir, Map.of()));
        assertNotNull(capturingWindowsExecutor.cmdLs);
    }

    @Test
    void testNonZeroLog() {
        List<String> cmdLs = List.of("cmd", "/c", "echo");
        assertDoesNotThrow(() -> capturingWindowsExecutor.nonZeroLog(cmdLs, 1));
    }

    @Test
    void testProgramWithoutArgs() throws IOException, InterruptedException {
        capturingWindowsExecutor.execute("my_batch-1.bat", 5, List.of(), outFile, errFile, tempDir, Map.of());

        assertEquals(defaultEnvPrefix() + "my_batch-1.bat", internalCmd());
    }

    @Test
    void testQuotedProgramWithSpaces() throws IOException, InterruptedException {
        capturingWindowsExecutor.execute("my @ batch (copy).bat", 5, List.of(), outFile, errFile, tempDir, Map.of());

        assertEquals(defaultEnvPrefix() + "\"my @ batch (copy).bat\"", internalCmd());
    }

    @Test
    void testQuotedProgramWithPath() throws IOException, InterruptedException {
        String program = Path.of("some", "dir", "program.exe").toString();
        capturingWindowsExecutor.execute(program, 5, List.of("x"), outFile, errFile, tempDir, Map.of());

        assertEquals(defaultEnvPrefix() + "\"" + program + "\" \"x\"", internalCmd());
    }

    @Test
    void testQuotedProgramWithInvalidPath() {
        String program = "program\u0000.exe";
        IllegalArgumentException illegalArgEx = assertThrows(IllegalArgumentException.class, () -> capturingWindowsExecutor.execute(program, 5, List.of("x"), outFile, errFile, tempDir, Map.of()));
        assertEquals("Program path is invalid", illegalArgEx.getMessage());
        assertEquals(InvalidPathException.class, illegalArgEx.getCause().getClass());
    }

    @Test
    void testEmptyProgram() {
        String program = "";
        IllegalArgumentException illegalArgEx = assertThrows(IllegalArgumentException.class, () -> capturingWindowsExecutor.execute(program, 5, List.of("x"), outFile, errFile, tempDir, Map.of()));
        assertEquals("Program path must not be empty", illegalArgEx.getMessage());
    }

    @Test
    void testArgsEscaping() throws IOException, InterruptedException {
        List<String> args = List.of("a^b", "50%", "hi!", "say \"x\"", "C:\\dir\\", "l1\nl2\r", "");
        capturingWindowsExecutor.execute("echo", 5, args, outFile, errFile, tempDir, Map.of());

        String expected = defaultEnvPrefix() +
                          """
                                  echo \
                                  "a^^b" \
                                  "50^%" \
                                  "hi^!" \
                                  "say ""x""\" \
                                  "C:\\dir\\\\" \
                                  "l1l2" \
                                  "\"""";
        assertEquals(expected, internalCmd());
    }

    @Test
    void testEnvValueEscaping() throws IOException, InterruptedException {
        capturingWindowsExecutor.execute("echo", 5, List.of(), outFile, errFile, tempDir, Map.of("MY_VAR", "a%b!c\"d\ne\rf^&|<>"));

        assertEquals("set \"MY_VAR=a%%b^!c\"\"def^&|<>\" & " + defaultEnvPrefix() + "echo", internalCmd());
    }

    @Test
    void testEnvVarEndingWithPathIsAppended() throws IOException, InterruptedException {
        capturingWindowsExecutor.execute("echo", 5, List.of(), outFile, errFile, tempDir, Map.of("MYPATH", "C:\\bin"));

        String expected = "set \"MYPATH=C:\\bin" + File.pathSeparator + "%MYPATH%\" & " + defaultEnvPrefix() + "echo";
        assertEquals(expected, internalCmd());
    }

    @Test
    void testEnvVarNotEndingWithPathHasNoSuffix() throws IOException, InterruptedException {
        capturingWindowsExecutor.execute("echo", 5, List.of(), outFile, errFile, tempDir, Map.of("PATH_DIR", "C:\\bin"));

        assertEquals("set \"PATH_DIR=C:\\bin\" & " + defaultEnvPrefix() + "echo", internalCmd());
    }

    @Test
    void testMultipleEnvVarsKeepOrder() throws IOException, InterruptedException {
        Map<String, String> env = new LinkedHashMap<>();
        env.put("A", "1");
        env.put("_B2", "2");
        env.put("LD_LIBRARY_PATH", "/lib");
        capturingWindowsExecutor.execute("echo", 5, List.of("x"), outFile, errFile, tempDir, env);

        String expected = "set \"A=1\" & set \"_B2=2\" & set \"LD_LIBRARY_PATH=/lib" + File.pathSeparator
                          + "%LD_LIBRARY_PATH%\" & " + defaultEnvPrefix() + "echo \"x\"";
        assertEquals(expected, internalCmd());
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void testRealExecution() throws IOException, InterruptedException {
        Path script = tempDir.resolve("script.bat");
        Files.writeString(script, "@echo off\r\necho %MY_VAR%;%~1;%TEMP%;%TMP%\r\n");

        WindowsLocalCommandExecutor executor = new WindowsLocalCommandExecutor();
        int exitCode = executor.execute(script.toString(), List.of("it's c"),
                                        outFile, errFile, tempDir, Map.of("MY_VAR", "a'b"));

        assertEquals(0, exitCode);
        assertEquals("a'b;it's c;" + wd + ";" + wd, Files.readString(outFile).trim());
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void testRealExecutionNonZeroExitCode() throws IOException, InterruptedException {
        Path script = tempDir.resolve("script.bat");
        Files.writeString(script, "@echo off\r\necho oops 1>&2\r\nexit /b 3\r\n");

        WindowsLocalCommandExecutor executor = new WindowsLocalCommandExecutor();
        int exitCode = executor.execute(script.toString(), 10, List.of(), outFile, errFile, tempDir, Map.of());

        assertEquals(3, exitCode);
        assertEquals("oops", Files.readString(errFile).trim());
    }
}
