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
package com.atlauncher.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import java.net.SocketTimeoutException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;

import com.atlauncher.App;
import com.atlauncher.data.curseforge.CurseForgeFile;
import com.atlauncher.data.curseforge.CurseForgeProject;
import com.atlauncher.data.curseforge.pack.CurseForgeManifest;
import com.atlauncher.data.ftb.FTBPackManifest;
import com.atlauncher.data.ftb.FTBPackVersionManifest;
import com.atlauncher.data.minecraft.MinecraftVersion;
import com.atlauncher.data.minecraft.loaders.LoaderVersion;
import com.atlauncher.data.modrinth.ModrinthProject;
import com.atlauncher.data.modrinth.ModrinthProjectType;
import com.atlauncher.data.modrinth.ModrinthVersion;
import com.atlauncher.data.modrinth.pack.ModrinthModpackManifest;
import com.atlauncher.data.multimc.MultiMCManifest;
import com.atlauncher.data.technic.TechnicModpack;
import com.atlauncher.gui.dialogs.CurseForgeProjectFileSelectorDialog;
import com.atlauncher.gui.dialogs.ModrinthVersionSelectorDialog;
import com.atlauncher.managers.PackManager;
import com.atlauncher.network.Download;
import com.atlauncher.utils.CurseForgeApi;
import com.atlauncher.utils.ModrinthApi;

import okhttp3.OkHttpClient;

class EditorCompatibilityTest {
    private final ModManagement target = mock(ModManagement.class);

    private InstanceLauncher pack(Instance instance) {
        instance.launcher = new InstanceLauncher();
        return instance.launcher;
    }

    @Test
    void distinguishesModAndDataPackReleasesOfTheSameProject() {
        DisableableMod installed = new DisableableMod();
        installed.type = Type.datapack;
        installed.modrinthProject = new ModrinthProject();
        installed.modrinthProject.id = "both";
        assertTrue(installed.matchesModrinthProject("both", Type.datapack));
        assertFalse(installed.matchesModrinthProject("both", Type.mods));
    }

    @Test
    void downloadStopsAfterThreeRetries(@TempDir Path directory) {
        AtomicInteger attempts = new AtomicInteger();
        OkHttpClient client = new OkHttpClient.Builder().addInterceptor(chain -> {
            attempts.incrementAndGet();
            throw new SocketTimeoutException();
        }).build();
        Settings previous = App.settings;
        try {
            App.settings = new Settings();
            Download download = Download.build().setUrl("https://example.invalid/file.jar")
                .downloadTo(directory.resolve("file.jar")).withHttpClient(client);
            assertThrows(SocketTimeoutException.class, download::downloadFile);
            assertEquals(4, attempts.get());
        } finally {
            App.settings = previous;
        }
    }

    @Test
    void packActionsRequireAReinstallSource() throws Exception {
        Instance instance = new Instance(new MinecraftVersion());
        pack(instance).vanillaInstance = true;
        assertTrue(instance.isUpdatable());
        pack(instance).packId = null;
        assertFalse(instance.isUpdatable());
        try (MockedStatic<PackManager> packs = mockStatic(PackManager.class)) {
            packs.when(() -> PackManager.getPackByID(10)).thenReturn(new Pack());
            pack(instance).packId = 10;
            assertTrue(instance.isUpdatable());
        }
        pack(instance).curseForgeManifest = new CurseForgeManifest();
        assertFalse(instance.isUpdatable());
        pack(instance).curseForgeProject = new CurseForgeProject();
        instance.launcher.curseForgeFile = new CurseForgeFile();
        assertTrue(instance.isUpdatable());
        pack(instance).multiMCManifest = new MultiMCManifest();
        assertFalse(instance.isUpdatable());
        pack(instance).modrinthManifest = new ModrinthModpackManifest();
        assertFalse(instance.isUpdatable());
        instance.launcher.modrinthProject = new ModrinthProject();
        instance.launcher.modrinthVersion = new ModrinthVersion();
        assertTrue(instance.isUpdatable());
        pack(instance).ftbPackManifest = new FTBPackManifest();
        instance.launcher.ftbPackVersionManifest = new FTBPackVersionManifest();
        assertTrue(instance.isUpdatable());
        pack(instance).technicModpack = new TechnicModpack();
        assertTrue(instance.isUpdatable());
        instance.launcher.technicModpack.solder = "solder";
        assertTrue(instance.isTechnicSolderPack());
        assertTrue(instance.isUpdatable());
    }

    private ModrinthVersion version(String tag, int day) {
        ModrinthVersion result = new ModrinthVersion();
        result.datePublished = "2025-01-0" + day + "T00:00:00Z";
        result.id = tag + day;
        result.gameVersions = Collections.singletonList("1.21.1");
        result.loaders = Collections.singletonList(tag);
        return result;
    }

    @Test
    void browseUpdateAndReinstallRejectForeignLoaders() {
        when(target.getMinecraftVersion()).thenReturn("1.21.1");
        Settings previous = App.settings;
        try (MockedStatic<ModrinthApi> api = mockStatic(ModrinthApi.class)) {
            App.settings = new Settings();
            App.settings.addModRestriction = AddModRestriction.STRICT;
            for (String loader : Arrays.asList("Fabric", "LegacyFabric", "Quilt", "Forge", "NeoForge",
                "Paper", "Purpur")) {
                LoaderVersion installed = new LoaderVersion("1", false, loader);
                when(target.getLoaderVersion()).thenReturn(installed);
                boolean plugin = installed.isPaper() || installed.isPurpur();
                ModrinthProject project = new ModrinthProject();
                project.id = loader;
                project.projectType = plugin ? ModrinthProjectType.PLUGIN : ModrinthProjectType.MOD;
                DisableableMod mod = new DisableableMod();
                mod.type = plugin ? Type.plugins : Type.mods;
                String tag = installed.isLegacyFabric() ? "legacy-fabric" : loader.toLowerCase(java.util.Locale.ROOT);
                ModrinthVersion current = version(tag, 1);
                mod.modrinthVersion = current;
                ModrinthVersion next = version(tag, 2);
                ModrinthVersion wrong = version(installed.isPaper() ? "purpur" : "velocity", 3);
                List<ModrinthVersion> releases = Arrays.asList(current, wrong, next);
                api.when(() -> ModrinthApi.getVersions(loader, "1.21.1", null)).thenReturn(releases);
                assertEquals(Arrays.asList(next, current), ModrinthVersionSelectorDialog.compatibleFiles(target,
                    project, releases, mod.type), loader);
                assertEquals(Arrays.asList(next, current),
                    mod.checkForUpdateOnModrinth(target, project, false).right().right(), loader);
                mod.modrinthVersion = next;
                assertFalse(mod.checkForUpdateOnModrinth(target, project, false).left(), loader);
                assertTrue(mod.checkForUpdateOnModrinth(target, project, true).left(), loader);
            }
        } finally {
            App.settings = previous;
        }
    }

    @Test
    void connectorPrefersNativeBuildsForTheTargetMinecraftVersionOnly() {
        when(target.getMinecraftVersion()).thenReturn("1.21.1");
        when(target.getLoaderVersion()).thenReturn(new LoaderVersion("1", false, "NeoForge"));
        when(target.isForgeLikeAndHasInstalledSinytraConnector()).thenReturn(true);
        ModrinthVersion nativeBuild = version("neoforge", 1);
        ModrinthVersion fabric = version("fabric", 2);
        List<ModrinthVersion> versions = Arrays.asList(nativeBuild, fabric);
        assertEquals(Collections.singletonList(nativeBuild), ContentCompatibility.modrinth(target,
            new ModrinthProject(), versions, Type.mods, AddModRestriction.STRICT));
        nativeBuild.gameVersions = Collections.singletonList("1.21.2");
        assertEquals(Collections.singletonList(fabric), ContentCompatibility.modrinth(target,
            new ModrinthProject(), versions, Type.mods, AddModRestriction.STRICT));
        Settings previous = App.settings;
        try (MockedStatic<CurseForgeApi> api = mockStatic(CurseForgeApi.class)) {
            App.settings = new Settings();
            App.settings.addModRestriction = AddModRestriction.STRICT;
            CurseForgeProject project = new CurseForgeProject();
            project.categories = Collections.emptyList();
            CurseForgeFile file = new CurseForgeFile();
            file.id = 2;
            file.gameVersions = Arrays.asList("1.21.1", "Fabric");
            CurseForgeFile other = new CurseForgeFile();
            other.id = 3;
            other.gameVersions = Arrays.asList("1.21.2", "NeoForge");
            List<CurseForgeFile> files = Arrays.asList(file, other);
            api.when(() -> CurseForgeApi.getFilesForProject(project.id)).thenReturn(files);
            DisableableMod installed = new DisableableMod();
            installed.type = Type.mods;
            installed.curseForgeFileId = 1;
            assertEquals(Collections.singletonList(file),
                CurseForgeProjectFileSelectorDialog.compatibleFiles(target, project, files));
            assertEquals(Collections.singletonList(file),
                installed.checkforUpdateOnCurseForge(target, project, false).right().right());
            installed.curseForgeFileId = 2;
            assertFalse(installed.checkforUpdateOnCurseForge(target, project, false).left());
            assertTrue(installed.checkforUpdateOnCurseForge(target, project, true).left());
        } finally {
            App.settings = previous;
        }
    }
}
