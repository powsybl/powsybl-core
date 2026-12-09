/*
 * Copyright (c) 2026, RTE (https://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.computation.local;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Nicolas Rol {@literal <nicolas.rol at rte-france.com>}
 */
class LocalCommandExecutorSecurityTest {

    Path tempDir;
    Path outFile;
    Path errFile;
    Path pwndFileArgumentDoubleQuotes;
    Path pwndFileArgumentEscapeBypass;
    Path pwndFileArgumentTrailingBackslash;
    Path pwndFileEnvVariable;
    Path pwndFileEnvVarName;
    Path pwndFileNewline;
    Path pwndFilePercentExpansion;
    Path pwndFileUnixNewline;
    Path pwndFileUnixEnvVarName;
    Path pwndFileUnixProgramName;

    @BeforeEach
    void setUp() throws IOException {
        tempDir = Files.createTempDirectory("powsybl-repro");
        outFile = tempDir.resolve("out.log");
        errFile = tempDir.resolve("err.log");
        pwndFileArgumentDoubleQuotes = tempDir.resolve("pwned.txt");
        pwndFileArgumentEscapeBypass = tempDir.resolve("pwned2.txt");
        pwndFileArgumentTrailingBackslash = tempDir.resolve("pwned3.txt");
        pwndFileEnvVariable = tempDir.resolve("pwned4.txt");
        pwndFileEnvVarName = tempDir.resolve("pwned5.txt");
        pwndFileNewline = tempDir.resolve("pwned6.txt");
        pwndFilePercentExpansion = tempDir.resolve("pwned7.txt");
        pwndFileUnixNewline = tempDir.resolve("pwned8.txt");
        pwndFileUnixEnvVarName = tempDir.resolve("pwned9.txt");
        pwndFileUnixProgramName = tempDir.resolve("pwned10.txt");
    }

    @AfterEach
    void tearDown() throws IOException {
        Files.deleteIfExists(outFile);
        Files.deleteIfExists(errFile);
        Files.deleteIfExists(pwndFileArgumentDoubleQuotes);
        Files.deleteIfExists(pwndFileArgumentEscapeBypass);
        Files.deleteIfExists(pwndFileArgumentTrailingBackslash);
        Files.deleteIfExists(pwndFileEnvVariable);
        Files.deleteIfExists(pwndFileEnvVarName);
        Files.deleteIfExists(pwndFileNewline);
        Files.deleteIfExists(pwndFilePercentExpansion);
        Files.deleteIfExists(pwndFileUnixNewline);
        Files.deleteIfExists(pwndFileUnixEnvVarName);
        Files.deleteIfExists(pwndFileUnixProgramName);
        Files.deleteIfExists(tempDir);
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void testCommandInjectionInParametersOnUnix() {
        // Attacker-controlled contingency ID with shell substitution
        // 1. Command chaining with & after breaking out of double quotes
        String payloadDoubleQuotes = String.format("--contingencies=$(touch %s)", pwndFileArgumentDoubleQuotes);
        // 2. Command chaining attempt using escaped single-quote bypass
        String payloadSingleQuotes = String.format("--dsl-file='; touch %s; echo '", pwndFileArgumentEscapeBypass);
        // 3. Newline injection to break out of the current command
        String payloadNewline = String.format("--test=value%ntouch %s", pwndFileUnixNewline);
        Map<String, String> env = new HashMap<>();
        // 4. Environment variable injection with command chaining
        env.put("VARIABLE", String.format("$(touch %s)", pwndFileEnvVariable));
        env.put("TEST_PATH", "new_value");

        // The executor will not launch an itools command, but simulate its usage instead:
        // the command "echo" is used with options that are similar
        // to the ones that could have been used for an itools command.
        List<String> cmdArgs = new ArrayList<>();
        cmdArgs.add("action-simulator");
        cmdArgs.add("--case-file=network.xiidm");
        cmdArgs.add(payloadDoubleQuotes);
        cmdArgs.add(payloadSingleQuotes);
        cmdArgs.add(payloadNewline);

        UnixLocalCommandExecutor executor = new UnixLocalCommandExecutor();
        assertDoesNotThrow(() -> executor.execute("echo", cmdArgs, outFile, errFile, tempDir, env));

        assertFalse(Files.exists(pwndFileArgumentDoubleQuotes), String.format("[!] Command injection confirmed: %s created", pwndFileArgumentDoubleQuotes));
        assertFalse(Files.exists(pwndFileArgumentEscapeBypass), String.format("[!] Command injection confirmed: %s created", pwndFileArgumentEscapeBypass));
        assertFalse(Files.exists(pwndFileEnvVariable), String.format("[!] Command injection confirmed: %s created", pwndFileEnvVariable));
        assertFalse(Files.exists(pwndFileUnixNewline), String.format("[!] Command injection confirmed: %s created", pwndFileUnixNewline));
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void testCommandInjectionInParametersOnWindows() {
        // Attacker-controlled argument with shell substitution
        // 1. Command chaining with & after breaking out of double quotes
        String payloadDoubleQuotes = String.format("--test1=file.txt\" & type nul > \"%s\" & echo \"", pwndFileArgumentDoubleQuotes);
        // 2. Command chaining attempt using escaped double-quote bypass
        String payloadEscapeBypass = String.format("--dsl-file=file.txt\"\" & type nul > \"%s\" & echo \"\"", pwndFileArgumentEscapeBypass);
        // 3. Command injection via trailing backslash escaping the closing quote
        String payloadTrailingBackslash = String.format("--test2=C:\\path\\\" & type nul > \"%s\" & echo \\", pwndFileArgumentTrailingBackslash);
        // 4. Newline injection to break out of the current command
        String payloadNewline = String.format("--test3=value%ntype nul > \"%s\"", pwndFileNewline);
        // 5. Percent expansion injection: if %TEMP% expands to a crafted value, it could inject commands
        String payloadPercentExpansion = String.format("--test4=%%TEMP%%\" & type nul > \"%s\" & echo \"", pwndFilePercentExpansion);

        Map<String, String> env = new HashMap<>();
        // 6. Environment variable value injection with command chaining
        env.put("VARIABLE", String.format("value\" & type nul > \"%s\" & echo\"", pwndFileEnvVariable));

        // The executor will not launch an itools command but will simulate its usage instead:
        // the command "echo" is used with options that are similar to the ones that could have been used for an itools command.
        List<String> cmdArgs = new ArrayList<>();
        cmdArgs.add("testing");
        cmdArgs.add(payloadDoubleQuotes);
        cmdArgs.add(payloadEscapeBypass);
        cmdArgs.add(payloadTrailingBackslash);
        cmdArgs.add(payloadNewline);
        cmdArgs.add(payloadPercentExpansion);

        WindowsLocalCommandExecutor executor = new WindowsLocalCommandExecutor();
        assertDoesNotThrow(() -> executor.execute("echo", cmdArgs, outFile, errFile, tempDir, env));

        assertFalse(Files.exists(pwndFileArgumentDoubleQuotes), String.format("[!] Command injection confirmed: %s created", pwndFileArgumentDoubleQuotes));
        assertFalse(Files.exists(pwndFileArgumentEscapeBypass), String.format("[!] Command injection confirmed: %s created", pwndFileArgumentEscapeBypass));
        assertFalse(Files.exists(pwndFileArgumentTrailingBackslash), String.format("[!] Command injection confirmed: %s created", pwndFileArgumentTrailingBackslash));
        assertFalse(Files.exists(pwndFileNewline), String.format("[!] Command injection confirmed: %s created", pwndFileNewline));
        assertFalse(Files.exists(pwndFilePercentExpansion), String.format("[!] Command injection confirmed: %s created", pwndFilePercentExpansion));
        assertFalse(Files.exists(pwndFileEnvVariable), String.format("[!] Command injection confirmed: %s created", pwndFileEnvVariable));
    }

    // The following test can be executed on every OS.
    // It asserts that no system command is run when invalid environment variable names are detected.
    @Test
    void testCommandInjectionViaEnvVarNameOnWindows() {
        // 7. Injection via environment variable name: names cannot be safely escaped,
        //    so the executor must reject invalid names outright.
        Map<String, String> maliciousEnv = new HashMap<>();
        maliciousEnv.put(
            String.format("FOO\" & type nul > \"%s\" & set \"BAR", pwndFileEnvVarName),
            "value"
        );
        List<String> cmdArgs = List.of("test");

        WindowsLocalCommandExecutor executor = new WindowsLocalCommandExecutor();
        IllegalArgumentException exception = assertThrows(
            IllegalArgumentException.class,
            () -> executor.execute("echo", cmdArgs, outFile, errFile, tempDir, maliciousEnv)
        );
        assertEquals("Invalid environment variable name", exception.getMessage());
        assertFalse(Files.exists(pwndFileEnvVarName), String.format("[!] Command injection confirmed: %s created", pwndFileEnvVarName));
    }

    @Test
    void testCommandInjectionViaProgramNameDisallowedCharactersOnWindows() {
        WindowsLocalCommandExecutor executor = new WindowsLocalCommandExecutor();
        IllegalArgumentException ex;
        // Disallowed characters
        ex = assertThrows(IllegalArgumentException.class, () -> executor.execute("echo & type nul > %s & echo ", 5, List.of("whoami.exe"), outFile, errFile, tempDir, Map.of()));
        assertEquals("Program path must not contain these special characters: \"&|<>%!^", ex.getMessage());
        ex = assertThrows(IllegalArgumentException.class, () -> executor.execute("echo\" & type nul > \"%s\" & echo \"", 5, List.of("whoami.exe"), outFile, errFile, tempDir, Map.of()));
        assertEquals("Program path must not contain these special characters: \"&|<>%!^", ex.getMessage());
        ex = assertThrows(IllegalArgumentException.class, () -> executor.execute("\"cmd", 5, List.of("/c whoami.exe"), outFile, errFile, tempDir, Map.of()));
        assertEquals("Program path must not contain these special characters: \"&|<>%!^", ex.getMessage());
        ex = assertThrows(IllegalArgumentException.class, () -> executor.execute("whoami.exe|more", 5, List.of(), outFile, errFile, tempDir, Map.of()));
        assertEquals("Program path must not contain these special characters: \"&|<>%!^", ex.getMessage());
        ex = assertThrows(IllegalArgumentException.class, () -> executor.execute("more<input", 5, List.of(), outFile, errFile, tempDir, Map.of()));
        assertEquals("Program path must not contain these special characters: \"&|<>%!^", ex.getMessage());
        ex = assertThrows(IllegalArgumentException.class, () -> executor.execute("whoami.exe>output", 5, List.of(), outFile, errFile, tempDir, Map.of()));
        assertEquals("Program path must not contain these special characters: \"&|<>%!^", ex.getMessage());
        ex = assertThrows(IllegalArgumentException.class, () -> executor.execute("cmd&", 5, List.of(), outFile, errFile, tempDir, Map.of()));
        assertEquals("Program path must not contain these special characters: \"&|<>%!^", ex.getMessage());
        ex = assertThrows(IllegalArgumentException.class, () -> executor.execute("cmd%", 5, List.of(), outFile, errFile, tempDir, Map.of()));
        assertEquals("Program path must not contain these special characters: \"&|<>%!^", ex.getMessage());
        ex = assertThrows(IllegalArgumentException.class, () -> executor.execute("cmd!", 5, List.of(), outFile, errFile, tempDir, Map.of()));
        assertEquals("Program path must not contain these special characters: \"&|<>%!^", ex.getMessage());
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void testCommandInjectionViaProgramNameInvalidPathOnWindows() {
        WindowsLocalCommandExecutor executor = new WindowsLocalCommandExecutor();
        IllegalArgumentException ex;
        // invalid path
        ex = assertThrows(IllegalArgumentException.class, () -> executor.execute("cmd /c", 5, List.of("whoami.exe"), outFile, errFile, tempDir, Map.of()));
        assertEquals("Program path is invalid", ex.getMessage());
        ex = assertThrows(IllegalArgumentException.class, () -> executor.execute("echo:", 5, List.of("Hello world"), outFile, errFile, tempDir, Map.of()));
        assertEquals("Program path is invalid", ex.getMessage());

    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void testCommandInjectionViaProgramNameWithSpaceOnWindows() throws IOException, InterruptedException {
        WindowsLocalCommandExecutor executor = new WindowsLocalCommandExecutor();

        // program not found (program name is quoted)
        int exitCode = executor.execute("echo a", 5, List.of(), outFile, errFile, tempDir, Map.of());
        assertEquals(1, exitCode);
        assertTrue(Files.readString(outFile).isEmpty());
        // cmd.exe writes its error message in the OEM code page which may not be valid UTF-8: check the byte size rather than decoding the content.
        // Checking the byte size handles any encoding. More than 3 bytes so that a lone line break ("\r\n") is not mistaken for actual content.
        assertTrue(Files.size(errFile) > 3);
    }

    // Injection via environment variable name: a name sits before the '=' assignment
    // (and after '$' for PATH-like names) so it cannot be single-quoted like the value.
    // The Unix executor must reject invalid names outright, as the Windows one does.
    @Test
    @EnabledOnOs(OS.LINUX)
    void testCommandInjectionViaEnvVarNameOnUnix() {
        Map<String, String> maliciousEnv = new HashMap<>();
        maliciousEnv.put(
            String.format("FOO=1; touch %s; BAR", pwndFileUnixEnvVarName),
            "value"
        );
        List<String> cmdArgs = List.of("test");

        UnixLocalCommandExecutor executor = new UnixLocalCommandExecutor();
        IllegalArgumentException exception = assertThrows(
            IllegalArgumentException.class,
            () -> executor.execute("echo", cmdArgs, outFile, errFile, tempDir, maliciousEnv)
        );
        assertEquals("Invalid environment variable name", exception.getMessage());
        assertFalse(Files.exists(pwndFileUnixEnvVarName), String.format("[!] Command injection confirmed: %s created", pwndFileUnixEnvVarName));
    }

    // Injection via program name: the program word must be quoted like the other tokens
    // so a command substitution or chaining in it stays inert.
    @Test
    @EnabledOnOs(OS.LINUX)
    void testCommandInjectionViaProgramNameOnUnix() {
        String maliciousProgram = String.format("echo $(touch %s)", pwndFileUnixProgramName);
        Map<String, String> env = Map.of();
        List<String> cmdArgs = List.of();

        UnixLocalCommandExecutor executor = new UnixLocalCommandExecutor();
        assertDoesNotThrow(() -> executor.execute(maliciousProgram, cmdArgs, outFile, errFile, tempDir, env));
        assertFalse(Files.exists(pwndFileUnixProgramName), String.format("[!] Command injection confirmed: %s created", pwndFileUnixProgramName));
    }

    @Test
    void testEscapeCmdArgOnWindows() {
        assertEquals("abc\\\\\\\\", WindowsLocalCommandExecutor.escapeCmdArg("abc\\\\"));
        assertEquals("a^^b", WindowsLocalCommandExecutor.escapeCmdArg("a^b"));
        assertEquals("a^%", WindowsLocalCommandExecutor.escapeCmdArg("a%"));
        assertEquals("^!ab", WindowsLocalCommandExecutor.escapeCmdArg("!ab"));
        assertEquals("a\"\"b", WindowsLocalCommandExecutor.escapeCmdArg("a\"b"));
        assertEquals("ab", WindowsLocalCommandExecutor.escapeCmdArg("a\n\rb"));
    }
}
