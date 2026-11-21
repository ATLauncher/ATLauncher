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
package com.atlauncher.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.atlauncher.network.Download;

class DisableableModTest {
    @TempDir
    Path root;

    @Test
    void listsTrackedPluginsFromDisk() throws Exception {
        Server server = new Server();
        server.ROOT = root;

        Path plugins = Files.createDirectory(root.resolve("plugins"));
        Path trackedPlugin = Files.createFile(plugins.resolve("tracked.jar"));
        server.mods.add(DisableableMod.generateMod(trackedPlugin.toFile(), Type.plugins, true));

        assertEquals(Collections.singletonList(trackedPlugin),
            server.getModPathsFromFilesystem(Collections.singletonList(plugins)));
    }

    @Test
    void enablesLegacyDisabledModsAndUsesAdjacentDisabledFilesAfterwards() throws Exception {
        Server server = new Server();
        server.ROOT = root;

        Path legacyFile = Files.createFile(Files.createDirectory(root.resolve("disabledmods")).resolve("old.jar"));
        DisableableMod mod = DisableableMod.generateMod(legacyFile.toFile(), Type.mods, false);
        assertEquals(legacyFile, mod.getActualFile(server).toPath());

        assertTrue(mod.enable(server));
        assertFalse(Files.exists(legacyFile));
        assertTrue(Files.isRegularFile(root.resolve("mods/old.jar")));

        assertTrue(mod.disable(server));
        assertEquals(root.resolve("mods/old.jar.disabled"), mod.getActualFile(server).toPath());
        assertTrue(mod.getActualFile(server).isFile());
    }

    @Test
    void keepsTheReplacementWhenItsFilenameIsUnchanged() throws Exception {
        Path installed = Files.write(root.resolve("mod.jar"), new byte[] { 1 });
        Path replacement = Files.write(root.resolve("download.jar"), new byte[] { 2 });

        assertTrue(DisableableMod.installReplacement(mock(Download.class), replacement, installed, installed));
        assertEquals(2, Files.readAllBytes(installed)[0]);
    }
}
