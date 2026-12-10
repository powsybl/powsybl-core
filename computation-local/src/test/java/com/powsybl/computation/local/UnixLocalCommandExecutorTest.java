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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests of the command line built by {@link UnixLocalCommandExecutor}.
 * Most tests intercept the launch of the process, so that no {@code bash} is required and these tests are OS-independent
 */
class UnixLocalCommandExecutorTest {

    private static final class CapturingUnixExecutor extends UnixLocalCommandExecutor {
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
    private CapturingUnixExecutor capturingUnixExecutor;

    @BeforeEach
    void setUp() {
        outFile = tempDir.resolve("out");
        errFile = tempDir.resolve("err");
        wd = tempDir.toAbsolutePath().toString();
        capturingUnixExecutor = new CapturingUnixExecutor();
    }

    private String defaultEnvPrefix() {
        return "TMPDIR='" + wd + "' ";
    }

    private String internalCmd() {
        assertEquals(3, capturingUnixExecutor.cmdLs.size());
        assertEquals("bash", capturingUnixExecutor.cmdLs.get(0));
        assertEquals("-c", capturingUnixExecutor.cmdLs.get(1));
        return capturingUnixExecutor.cmdLs.get(2);
    }

    @Test
    void testWithoutTimeout() throws IOException, InterruptedException {
        int exitCode = capturingUnixExecutor.execute("echo", List.of("a", "b"), outFile, errFile, tempDir, Map.of());

        assertEquals(0, exitCode);
        assertEquals(1, capturingUnixExecutor.callCount);
        assertEquals(-1L, capturingUnixExecutor.timeout);
        assertEquals(tempDir, capturingUnixExecutor.workingDir);
        assertEquals(outFile, capturingUnixExecutor.outFile);
        assertEquals(errFile, capturingUnixExecutor.errFile);
        assertEquals(defaultEnvPrefix() + "'echo' 'a' 'b'", internalCmd());
    }

    @Test
    void testWithTimeout() throws IOException, InterruptedException {
        int exitCode = capturingUnixExecutor.execute("echo", 42, List.of("Hello World"), outFile, errFile, tempDir, Map.of());

        assertEquals(0, exitCode);
        assertEquals(42L, capturingUnixExecutor.timeout);
        assertEquals(defaultEnvPrefix() + "'echo' 'Hello World'", internalCmd());
    }

    @Test
    void testExitCodeIsPropagated() throws IOException, InterruptedException {
        capturingUnixExecutor.exitCode = 37;
        assertEquals(37, capturingUnixExecutor.execute("echo", 5, List.of(), outFile, errFile, tempDir, Map.of()));
        assertNotNull(capturingUnixExecutor.cmdLs);
    }

    @Test
    void testNonZeroLog() {
        List<String> cmdLs = List.of("bash", "-c", "echo");
        assertDoesNotThrow(() -> capturingUnixExecutor.nonZeroLog(cmdLs, 1));
    }

    @Test
    void testProgramWithoutArgs() throws IOException, InterruptedException {
        capturingUnixExecutor.execute("my_script-1.sh", 5, List.of(), outFile, errFile, tempDir, Map.of());

        assertEquals(defaultEnvPrefix() + "'my_script-1.sh'", internalCmd());
    }

    @Test
    void testProgramWithSpacesAndSpecialChars() throws IOException, InterruptedException {
        capturingUnixExecutor.execute("my script $(x);&.sh", 5, List.of(), outFile, errFile, tempDir, Map.of());

        assertEquals(defaultEnvPrefix() + "'my script $(x);&.sh'", internalCmd());
    }

    @Test
    void testProgramWithSingleQuote() throws IOException, InterruptedException {
        capturingUnixExecutor.execute("it's.sh", 5, List.of(), outFile, errFile, tempDir, Map.of());

        assertEquals(defaultEnvPrefix() + "'it'\\''s.sh'", internalCmd());
    }

    @Test
    void testArgsEscaping() throws IOException, InterruptedException {
        List<String> args = List.of("a b", "it's", "$HOME", "`id`", "a;b|c&d", "say \"x\"", "back\\slash", "l1\nl2", "");
        capturingUnixExecutor.execute("echo", 5, args, outFile, errFile, tempDir, Map.of());

        String expected = defaultEnvPrefix() + "'echo'"
                          + " 'a b'"
                          + " 'it'\\''s'"
                          + " '$HOME'"
                          + " '`id`'"
                          + " 'a;b|c&d'"
                          + " 'say \"x\"'"
                          + " 'back\\slash'"
                          + " 'l1\nl2'"
                          + " ''";
        assertEquals(expected, internalCmd());
    }

    @Test
    void testEnvValueEscaping() throws IOException, InterruptedException {
        capturingUnixExecutor.execute("echo", 5, List.of(), outFile, errFile, tempDir, Map.of("MY_VAR", "a'b $c `d`"));

        assertEquals("MY_VAR='a'\\''b $c `d`' " + defaultEnvPrefix() + "'echo'", internalCmd());
    }

    @Test
    void testEnvVarEndingWithPathIsAppended() throws IOException, InterruptedException {
        capturingUnixExecutor.execute("echo", 5, List.of(), outFile, errFile, tempDir, Map.of("MYPATH", "/bin"));

        String expected = "MYPATH='/bin'" + File.pathSeparator + "$MYPATH " + defaultEnvPrefix() + "'echo'";
        assertEquals(expected, internalCmd());
    }

    @Test
    void testEnvVarNotEndingWithPathHasNoSuffix() throws IOException, InterruptedException {
        capturingUnixExecutor.execute("echo", 5, List.of(), outFile, errFile, tempDir, Map.of("PATH_DIR", "/bin"));

        assertEquals("PATH_DIR='/bin' " + defaultEnvPrefix() + "'echo'", internalCmd());
    }

    @Test
    void testMultipleEnvVarsKeepOrder() throws IOException, InterruptedException {
        Map<String, String> env = new LinkedHashMap<>();
        env.put("A", "1");
        env.put("_B2", "2");
        env.put("LD_LIBRARY_PATH", "/lib");
        capturingUnixExecutor.execute("echo", 5, List.of("x"), outFile, errFile, tempDir, env);

        String expected = "A='1' _B2='2' LD_LIBRARY_PATH='/lib'" + File.pathSeparator + "$LD_LIBRARY_PATH "
                          + defaultEnvPrefix() + "'echo' 'x'";
        assertEquals(expected, internalCmd());
    }

    @Test
    void testTmpDirIsWorkingDirAbsolutePath() throws IOException, InterruptedException {
        Path relativeWorkingDir = Path.of("some", "relative", "dir");
        capturingUnixExecutor.execute("echo", 5, List.of(), outFile, errFile, relativeWorkingDir, Map.of());

        assertEquals(relativeWorkingDir, capturingUnixExecutor.workingDir);
        assertEquals("TMPDIR='" + relativeWorkingDir.toAbsolutePath() + "' 'echo'", internalCmd());
    }

    @Test
    void testDuplicatedTmpDirInEnvIsRejected() {
        Map<String, String> env = Map.of("TMPDIR", "/custom");
        assertThrows(IllegalArgumentException.class,
            () -> capturingUnixExecutor.execute("echo", 5, List.of(), outFile, errFile, tempDir, env));
        assertEquals(0, capturingUnixExecutor.callCount);
    }

    @ParameterizedTest(name = "Invalid name [{0}]")
    @ValueSource(strings = {"", "1A", "A-B", "A B", "A;rm -rf /", "A=B", "A$(id)", "A'B", "é", "A\nB"})
    void testInvalidEnvVarNamesAreRejected(String name) {
        Map<String, String> env = Map.of(name, "value");
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
            () -> capturingUnixExecutor.execute("echo", 5, List.of(), outFile, errFile, tempDir, env),
            "Name should be rejected: '" + name + "'");
        assertEquals("Invalid environment variable name", e.getMessage());
        assertEquals(0, capturingUnixExecutor.callCount);
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void testRealExecution() throws IOException, InterruptedException {
        UnixLocalCommandExecutor executor = new UnixLocalCommandExecutor();
        int exitCode = executor.execute("bash", List.of("-c", "echo \"$MY_VAR|$0|$1|$TMPDIR\"", "c", "it's $HOME"),
            outFile, errFile, tempDir, Map.of("MY_VAR", "a'b"));

        assertEquals(0, exitCode);
        assertEquals("a'b|c|it's $HOME|" + wd, Files.readString(outFile).trim());
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void testRealExecutionNonZeroExitCode() throws IOException, InterruptedException {
        UnixLocalCommandExecutor executor = new UnixLocalCommandExecutor();
        int exitCode = executor.execute("bash", 10, List.of("-c", "echo oops >&2; exit 3"), outFile, errFile, tempDir, Map.of());

        assertEquals(3, exitCode);
        assertEquals("oops", Files.readString(errFile).trim());
    }
}
