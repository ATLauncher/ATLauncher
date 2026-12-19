/*
 * ATLauncher - https://github.com/ATLauncher/ATLauncher
 * Copyright (C) 2013-2022 ATLauncher
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <http://www.gnu.org/licenses/>.
 */
package com.atlauncher.writer;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;

import com.atlauncher.FileSystem;
import com.atlauncher.constants.Constants;
import com.atlauncher.data.Instance;
import com.atlauncher.data.InstanceLauncher;
import com.atlauncher.data.MicrosoftAccount;
import com.atlauncher.data.minecraft.loaders.LoaderVersion;
import com.atlauncher.managers.LogManager;

class MinecraftLogTest {
    @TempDir
    Path root;
    private Instance instance;
    private MicrosoftAccount account;

    @BeforeEach
    void setUp() {
        instance = mock(Instance.class);
        instance.ROOT = root;
        instance.launcher = new InstanceLauncher();
        instance.launcher.name = "Test Pack";
        when(instance.getMinecraftVersion()).thenReturn("1.21.1");
        account = mock(MicrosoftAccount.class);
        account.username = "test+player@example.org";
        account.minecraftUsername = "TestPlayer";
        account.uuid = "12345678-abcd-1234-abcd-123456789abc";
        when(account.getUUIDNoDashes()).thenReturn(account.uuid.replace("-", ""));
        when(account.getAccessToken()).thenReturn("secret.$token");
    }

    private MinecraftLog open() {
        return new MinecraftLog(instance, account, "OfflinePlayer", "21.0.8");
    }

    private String read() throws IOException {
        return new String(Files.readAllBytes(root.resolve("logs/launcher_log.txt")), StandardCharsets.UTF_8);
    }

    @Test
    void writesCurrentSessionWithHeaderAndExitStatus() throws IOException {
        try (MinecraftLog log = open()) {
            log.accept("previous launch");
        }
        instance.launcher.loaderVersion = new LoaderVersion("21.1.200", true, "NeoForge");
        try (MinecraftLog log = open()) {
            assertTrue(read().startsWith("# Minecraft launcher log started at "));
            log.accept("JVM warning – café");
            log.accept("java.lang.module.ResolutionException: conflict");
            log.accept("\tat java.base/Resolver.resolve(Resolver.java:42)");
            log.finish(1);
        }
        String text = read();
        assertFalse(text.contains("previous launch"));
        assertTrue(text.contains("# Instance: Test Pack\n# Launcher: ATLauncher " + Constants.VERSION.toStringForLogging()));
        assertTrue(text.contains("# Minecraft: 1.21.1\n# Loader: NeoForge 21.1.200\n# Java: 21.0.8"));
        assertTrue(text.contains("JVM warning – café\njava.lang.module.ResolutionException: conflict\n\tat java.base/"));
        assertTrue(text.endsWith("# Process exited with status: 1\n"));
    }

    @Test
    void formatsXmlWithMultilineThrowable() throws IOException {
        try (MinecraftLog log = open()) {
            log.accept("<log4j:Event logger=\"mixin\" timestamp=\"1700000000000\" level=\"ERROR\" thread=\"main\">");
            log.accept("  <log4j:Message><![CDATA[Loading failed]]></log4j:Message>");
            log.accept("  <log4j:Throwable><![CDATA[java.lang.Error: bad mixin");
            log.accept("\tat example.Mod.run(Mod.java:1)");
            log.accept("Caused by: missing class]]></log4j:Throwable>");
            log.accept("</log4j:Event>");
        }
        String text = read();
        assertTrue(text.contains("# Loader: Vanilla"));
        assertTrue(text.contains("[main] [mixin/ERROR]: Loading failed\njava.lang.Error: bad mixin\n"
            + "\tat example.Mod.run(Mod.java:1)\nCaused by: missing class"), text);
        assertFalse(text.contains("<log4j:"));
    }

    @Test
    void routesPrefixedXmlAndPlainOutputToTheConsole() throws IOException {
        try (MockedStatic<LogManager> console = mockStatic(LogManager.class); MinecraftLog log = open()) {
            log.accept("JVM warning: <log4j:Event thread=\"main\" level=\"WARN\" logger=\"loader\">");
            log.accept("<log4j:Message>One &amp; two</log4j:Message>");
            log.accept("</log4j:Event>");
            log.accept("ordinary log4j: diagnostic");
            log.accept("<log4j:Event level=\"ERROR\" thread=\"worker\"><log4j:Message><![CDATA[Error]]></log4j:Message>");
            log.accept("<log4j:Throwable><![CDATA[Exception\n\tat Test.run]]></log4j:Throwable></log4j:Event>");
            console.verify(() -> LogManager.minecraft("JVM warning: "));
            console.verify(() -> LogManager.minecraftLog4j("main", "WARN", "One & two"));
            console.verify(() -> LogManager.minecraft("ordinary log4j: diagnostic"));
            console.verify(() -> LogManager.minecraftLog4j("worker", "ERROR", "Error\nException\n\tat Test.run"));
        }
        assertTrue(read().contains("[main] [loader/WARN]: One & two"));
    }

    @Test
    void redactsEvenInDebugModeAndPreservesMalformedAndTruncatedEvents() throws IOException {
        boolean previous = LogManager.showDebug;
        LogManager.showDebug = true;
        try (MinecraftLog log = open()) {
            log.accept("Game path: " + FileSystem.BASE_DIR.toAbsolutePath());
            log.accept(account.username + " " + account.minecraftUsername + " OfflinePlayer");
            log.accept(account.uuid + " " + account.getUUIDNoDashes());
            log.accept("<log4j:Event>bad XML & secret.$token</log4j:Event>");
            log.accept("<log4j:Event level=\"ERROR\">");
            log.accept("last line 192.168.1.3");
            log.finish(1);
        } finally {
            LogManager.showDebug = previous;
        }
        String text = read();
        assertTrue(text.contains("Game path: **USERSDIR**"));
        assertTrue(text.contains("**MINECRAFTUSERNAME** **MINECRAFTUSERNAME** **MINECRAFTUSERNAME**"));
        assertTrue(text.contains("**UUID** **UUID**"));
        assertTrue(text.contains("bad XML & **ACCESSTOKEN**"));
        assertTrue(text.contains("last line **IPADDRESS**\n\n# Process exited"));
        assertFalse(text.contains("secret.$token"));
    }

    @Test
    void unavailableLogDirectoryDoesNotInterruptOutputProcessing() throws IOException {
        Files.createFile(root.resolve("logs"));
        try (MinecraftLog log = open()) {
            log.accept("still running");
            log.finish(0);
        }
        assertTrue(Files.isRegularFile(root.resolve("logs")));
    }
}
