/*
 * ATLauncher - https://github.com/ATLauncher/ATLauncher
 * Copyright (C) 2026 ATLauncher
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
package com.atlauncher.repository.impl;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import com.atlauncher.Gsons;
import com.atlauncher.data.Instance;
import com.atlauncher.managers.LogManager;
import com.atlauncher.utils.Utils;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;

class InstanceMetadataRepositoryTest {
    @TempDir
    Path root;

    private Path file() {
        return root.resolve("instance.json");
    }

    private Instance seed() throws IOException {
        String json = "{\"id\":\"1.20\","
            + "\"launcher\":{\"name\":\"Example\",\"isPlayable\":true},"
            + "\"mainClass\":\"net.minecraft.client.main.Main\","
            + "\"libraries\":[],"
            + "\"downloads\":{\"client\":{\"url\":\"https://example.org/client.jar\"}},"
            + "\"assetIndex\":{\"id\":\"1.20\",\"url\":\"https://example.org/assets.json\"},"
            + "\"extra\":null}";
        Files.write(file(), json.getBytes(StandardCharsets.UTF_8));
        return InstanceMetadataRepository.load(root).instance;
    }

    private Path backup() {
        return root.resolve("instance.json.bak");
    }

    @Test
    void seedsExistingInstancesAndRestoresWithoutKeepingDamagedBytes() throws IOException {
        seed();
        byte[] good = Files.readAllBytes(file());
        assertArrayEquals(good, Files.readAllBytes(backup()));
        byte[] broken = new byte[] { '{', 0, 0 };
        Files.write(file(), broken);
        InstanceMetadataRepository.LoadResult result = InstanceMetadataRepository.load(root);
        assertNotNull(result.restoredFrom);
        assertTrue(result.instance.launcher.isPlayable);
        assertArrayEquals(good, Files.readAllBytes(file()));
        assertFalse(Files.exists(root.resolve(".atlauncher")));
        assertNull(InstanceMetadataRepository.load(root).restoredFrom);
    }

    @Test
    void missingPrimaryRestoresLatestSaveFromSingleBackup() throws IOException {
        Instance instance = seed();
        for (int i = 1; i <= 4; i++) {
            instance.launcher.name = "Pack" + i;
            InstanceMetadataRepository.save(instance);
        }
        try (Stream<Path> files = Files.list(root)) {
            assertEquals(2, files.count());
        }
        assertArrayEquals(Files.readAllBytes(file()), Files.readAllBytes(backup()));
        Files.delete(file());
        assertTrue(Utils.getInstanceFileFilter().accept(root.getParent().toFile(), root.getFileName().toString()));
        assertEquals("Pack4", InstanceMetadataRepository.load(root).instance.launcher.name);
    }

    @Test
    void failedValidationLeavesPrimaryAndBackupAlone() throws IOException {
        Instance instance = seed();
        byte[] good = Files.readAllBytes(file());
        instance.launcher = null;
        assertThrows(JsonParseException.class, () -> InstanceMetadataRepository.save(instance));
        assertArrayEquals(good, Files.readAllBytes(file()));
        assertArrayEquals(good, Files.readAllBytes(backup()));
    }

    @Test
    void launchStatisticsRefreshCorruptBackupAndPreserveUnknownFields() throws IOException {
        seed();
        Files.write(backup(), new byte[] { 1, 2, 3 });
        InstanceMetadataRepository.updateLaunchState(root, json -> {
            json.getAsJsonObject("launcher").addProperty("numPlays", 3);
            return false;
        });
        assertArrayEquals(Files.readAllBytes(file()), Files.readAllBytes(backup()));
        assertTrue(new String(Files.readAllBytes(file()), StandardCharsets.UTF_8).contains("\"extra\": null"));
        Files.delete(file());
        assertEquals(3L, InstanceMetadataRepository.load(root).instance.launcher.numPlays.longValue());
        assertArrayEquals(Files.readAllBytes(file()), Files.readAllBytes(backup()));
    }

    @Test
    void noValidCopyLeavesDamagedFileInPlace() throws IOException {
        seed();
        Files.write(backup(), new byte[0]);
        Files.write(file(), new byte[] { '{', '}' });
        assertThrows(IOException.class, () -> InstanceMetadataRepository.load(root));
        assertEquals(2, Files.size(file()));
    }

    @Test
    void malformedTimestampTriggersRecovery() throws IOException {
        seed();
        JsonObject json = readSettings();
        json.getAsJsonObject("launcher").add("lastPlayed", new JsonObject());
        writeSettings(json);
        assertNotNull(InstanceMetadataRepository.load(root).restoredFrom);
    }

    @Test
    void readErrorsDoNotTriggerReplacement() throws IOException {
        seed();
        Files.delete(file());
        Files.createDirectory(file());
        assertThrows(IOException.class, () -> InstanceMetadataRepository.load(root));
        assertTrue(Files.isDirectory(file()));
        assertFalse(Files.exists(root.resolve(".atlauncher")));
    }

    @Test
    void launchMetadataChangesAreRecoverable() throws IOException {
        seed();
        InstanceMetadataRepository.updateLaunchState(root, json -> {
            json.addProperty("id", "1.21");
            return true;
        });
        Files.write(file(), new byte[0]);
        assertEquals("1.21", InstanceMetadataRepository.load(root).instance.id);
    }

    private JsonObject readSettings() throws IOException {
        return Gsons.DEFAULT.fromJson(new String(Files.readAllBytes(file()), StandardCharsets.UTF_8), JsonObject.class);
    }

    private void writeSettings(JsonObject settings) throws IOException {
        Files.write(file(), Gsons.DEFAULT.toJson(settings).getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void emptyBackupIsRecreatedOnLoad() throws IOException {
        seed();
        Files.write(backup(), new byte[0]);
        assertNull(InstanceMetadataRepository.load(root).restoredFrom);
        assertArrayEquals(Files.readAllBytes(file()), Files.readAllBytes(backup()));
    }

    @Test
    void acceptsCommentsAndLegacyArgumentsWithoutRestoringOlderBackup() throws IOException {
        seed();
        JsonObject settings = readSettings();
        settings.addProperty("minecraftArguments", "--demo");
        settings.getAsJsonObject("launcher").addProperty("name", "Edited");
        byte[] edited = ("// local settings\n" + Gsons.DEFAULT.toJson(settings)).getBytes(StandardCharsets.UTF_8);
        Files.write(file(), edited);
        InstanceMetadataRepository.LoadResult result = InstanceMetadataRepository.load(root);
        assertNull(result.restoredFrom);
        assertEquals("Edited", result.instance.launcher.name);
        assertEquals("--demo", result.instance.minecraftArguments);
        assertArrayEquals(edited, Files.readAllBytes(file()));
    }

    @Test
    void restoresIncompleteMinecraftMetadata() throws IOException {
        seed();
        for (String field : new String[] { "downloads", "libraries", "assetIndex", "mainClass" }) {
            JsonObject settings = readSettings();
            settings.remove(field);
            writeSettings(settings);
            assertEquals(backup(), InstanceMetadataRepository.load(root).restoredFrom, field);
        }
        JsonObject settings = readSettings();
        settings.getAsJsonObject("downloads").remove("client");
        writeSettings(settings);
        assertEquals(backup(), InstanceMetadataRepository.load(root).restoredFrom);
    }

    @Test
    void invalidLaunchMergeCannotOverwriteGoodBackup() throws IOException {
        seed();
        byte[] original = Files.readAllBytes(file());
        assertThrows(JsonParseException.class, () -> InstanceMetadataRepository.updateLaunchState(root, json -> {
            json.remove("downloads");
            return true;
        }));
        assertArrayEquals(original, Files.readAllBytes(backup()));
        assertArrayEquals(original, Files.readAllBytes(file()));
    }

    @Test
    void logsBackupChangesAndRecoveryAtNormalLogLevels() throws IOException {
        try (MockedStatic<LogManager> logs = Mockito.mockStatic(LogManager.class)) {
            Instance instance = seed();
            logs.verify(() -> LogManager.info("Created initial instance backup: " + backup()));
            logs.clearInvocations();
            InstanceMetadataRepository.load(root);
            logs.verifyNoInteractions();

            Files.write(backup(), new byte[0]);
            InstanceMetadataRepository.load(root);
            logs.verify(() -> LogManager.warn("Empty instance backup: " + backup()));
            logs.verify(() -> LogManager.info("Recreated instance backup: " + backup()));

            InstanceMetadataRepository.save(instance);
            logs.verify(() -> LogManager.info("Updated instance backup: " + backup()));

            Files.delete(file());
            InstanceMetadataRepository.load(root);
            logs.verify(() -> LogManager.error("Missing instance metadata: " + file()));
            logs.verify(() -> LogManager.info("Attempting to restore " + file() + " from instance.json.bak"));
            logs.verify(() -> LogManager.info("Restored " + file() + " from instance.json.bak"));
        }
    }

    @Test
    void logsCorruptionLocallyAndDoesNotAnnounceFailedRecovery() throws IOException {
        seed();
        Files.write(file(), new byte[0]);
        Files.write(backup(), new byte[0]);
        try (MockedStatic<LogManager> logs = Mockito.mockStatic(LogManager.class)) {
            IOException failure = assertThrows(IOException.class, () -> InstanceMetadataRepository.load(root));
            assertTrue(failure.getMessage().contains("instance.json.bak is corrupt"));
            logs.verify(() -> LogManager.logStackTrace(Mockito.eq("Corrupt instance metadata: " + file()),
                Mockito.any(JsonParseException.class), Mockito.eq(false)));
            logs.verify(() -> LogManager.info("Attempting to restore " + file() + " from instance.json.bak"));
            logs.verifyNoMoreInteractions();
        }
    }
}
