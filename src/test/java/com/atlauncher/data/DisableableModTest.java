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

import com.atlauncher.data.curseforge.CurseForgeAttachment;
import com.atlauncher.data.curseforge.CurseForgeProject;
import com.atlauncher.data.minecraft.MinecraftVersion;
import com.atlauncher.network.Download;
import com.atlauncher.utils.Hashing;
import com.atlauncher.workers.BackgroundImageWorker;

class DisableableModTest {
    @TempDir
    Path root;

    @Test
    void failedOrConflictingInstallsLeaveBothFilesAlone() throws Exception {
        Server server = new Server();
        server.ROOT = root;
        Path mods = Files.createDirectory(root.resolve("mods"));
        Path original = Files.write(mods.resolve("installed.jar"), new byte[] { 1 });
        Path other = Files.write(mods.resolve("other.jar"), new byte[] { 2 });
        DisableableMod mod = DisableableMod.generateMod(original.toFile(), Type.mods, true);
        Path cached = root.resolve("download");
        assertFalse(DisableableMod.installDownloaded(server, Collections.singletonList(mod), cached, original));
        Files.write(cached, new byte[] { 3 });
        assertFalse(DisableableMod.installDownloaded(server, Collections.singletonList(mod), cached, other));
        assertFalse(DisableableMod.installDownloaded(server, Collections.emptyList(), cached, other));
        assertEquals(1, Files.readAllBytes(original)[0]);
        assertEquals(2, Files.readAllBytes(other)[0]);
        assertTrue(DisableableMod.installDownloaded(server, Collections.singletonList(mod), cached, original));
        assertEquals(3, Files.readAllBytes(original)[0]);
    }

    @Test
    void usesFullLogoWhenCurseForgeThumbnailIsMissing() {
        DisableableMod mod = new DisableableMod();
        mod.curseForgeProject = new CurseForgeProject();
        CurseForgeAttachment logo = new CurseForgeAttachment();
        mod.curseForgeProject.logo = logo;
        logo.url = "https://example.com/logo.png";

        assertEquals(logo.url, mod.getIconUrl());
        logo.thumbnailUrl = " ";
        assertEquals(logo.url, mod.getIconUrl());
        logo.thumbnailUrl = "https://example.com/thumbnail.png";
        assertEquals(logo.thumbnailUrl, mod.getIconUrl());
    }

    @Test
    void singleAndBulkAddsQueueProviderIcons() {
        DisableableMod mod = new DisableableMod();
        mod.curseForgeProject = new CurseForgeProject();
        mod.curseForgeProject.logo = new CurseForgeAttachment();
        mod.curseForgeProject.logo.url = "https://example.com/project.png";
        Server server = new Server();
        Instance instance = new Instance(new MinecraftVersion());
        instance.launcher = new InstanceLauncher();
        instance.launcher.mods = new java.util.ArrayList<>();
        try (org.mockito.MockedStatic<BackgroundImageWorker> images = org.mockito.Mockito.mockStatic(BackgroundImageWorker.class)) {
            server.addMod(mod);
            instance.addMods(Collections.singletonList(mod));
            images.verify(() -> BackgroundImageWorker.prefetchProjectIcon("https://example.com/project.png"),
                org.mockito.Mockito.times(2));
        }
    }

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

    @Test
    void installsOnlyVerifiedBrowserDownloadsAndPreservesDisabledState() throws Exception {
        Path installed = Files.write(root.resolve("old.jar.disabled"), new byte[] { 1 });
        Path replacement = root.resolve("new.jar.disabled");
        Path expected = Files.write(root.resolve("expected.jar"), new byte[] { 2 });
        String sha1 = Hashing.sha1(expected).toString();
        Path downloaded = root.resolve("new.jar");

        assertFalse(DisableableMod.installBrowserReplacement(downloaded, installed, replacement, sha1, 1));

        Files.write(downloaded, new byte[] { 3 });
        assertFalse(DisableableMod.installBrowserReplacement(downloaded, installed, replacement, sha1, 1));
        assertEquals(1, Files.readAllBytes(installed)[0]);
        assertFalse(Files.exists(replacement));

        Files.write(downloaded, new byte[] { 2 });
        assertTrue(DisableableMod.installBrowserReplacement(downloaded, installed, replacement, sha1, 1));
        assertFalse(Files.exists(installed));
        assertEquals(2, Files.readAllBytes(replacement)[0]);
        assertTrue(Files.isRegularFile(downloaded));
    }
}
