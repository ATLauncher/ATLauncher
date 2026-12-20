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
package com.atlauncher.gui.dialogs.editinstancedialog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import java.util.Arrays;
import java.util.Collections;

import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import com.atlauncher.App;
import com.atlauncher.constants.Constants;
import com.atlauncher.data.Settings;
import com.atlauncher.data.modrinth.ModrinthCategory;
import com.atlauncher.data.modrinth.ModrinthProjectType;
import com.atlauncher.gui.dialogs.ContentSearch;
import com.atlauncher.utils.CurseForgeApi;
import com.atlauncher.utils.ModrinthApi;
import com.atlauncher.data.AddModRestriction;
import com.atlauncher.data.DisableableMod;
import com.atlauncher.data.ModManagement;
import com.atlauncher.data.ModPlatform;
import com.atlauncher.data.Type;
import com.atlauncher.data.curseforge.CurseForgeFile;
import com.atlauncher.data.curseforge.CurseForgeProject;
import com.atlauncher.data.minecraft.loaders.LoaderVersion;
import com.atlauncher.data.modrinth.ModrinthDependency;
import com.atlauncher.data.modrinth.ModrinthDependencyType;
import com.atlauncher.data.modrinth.ModrinthProject;
import com.atlauncher.data.modrinth.ModrinthVersion;
import com.atlauncher.gui.dialogs.CurseForgeProjectFileSelectorDialog;
import com.atlauncher.gui.dialogs.ModrinthVersionSelectorDialog;

class BrowserProjectTest {
    private final ModManagement target = mock(ModManagement.class);

    @Test
    void bukkitSearchKeepsCategoryAndPaginationWithoutAnExactGameVersion() {
        Settings previous = App.settings;
        try (MockedStatic<CurseForgeApi> api = mockStatic(CurseForgeApi.class)) {
            App.settings = new Settings();
            App.settings.addModRestriction = AddModRestriction.STRICT;
            when(target.getMinecraftVersion()).thenReturn("1.21.1");
            api.when(() -> CurseForgeApi.searchBukkitPlugins("world", 2, "Popularity", "12")).thenCallRealMethod();
            ContentSearch.curseForge(target, "Plugins", "world", 2, "Popularity", "12");
            api.verify(() -> CurseForgeApi.searchCurseForge(null, 5, "world", 2, null, "Popularity", 12));
            CurseForgeProject project = new CurseForgeProject();
            project.classId = 5;
            assertEquals("bukkit-plugins", project.getClassUrlSlug());
        } finally {
            App.settings = previous;
        }
    }

    @Test
    void pluginCategoriesUseSharedTagsAndKeepLoaderFacets() {
        ModrinthCategory shared = new ModrinthCategory();
        shared.projectType = ModrinthProjectType.MOD;
        shared.name = "management";
        ModrinthCategory duplicate = new ModrinthCategory();
        duplicate.projectType = ModrinthProjectType.PLUGIN;
        duplicate.name = shared.name;
        ModrinthCategory unrelated = new ModrinthCategory();
        unrelated.projectType = ModrinthProjectType.SHADER;
        unrelated.name = "cinematic";
        try (MockedStatic<ModrinthApi> api = mockStatic(ModrinthApi.class)) {
            api.when(ModrinthApi::getCategories).thenReturn(Arrays.asList(shared, unrelated, duplicate));
            api.when(ModrinthApi::getCategoriesForPlugins).thenCallRealMethod();
            assertEquals(1, ContentSearch.categories(false, "Plugins").size());
            assertEquals("management", ContentSearch.categories(false, "Plugins").get(0).getValue());
            api.when(() -> ModrinthApi.searchPluginsForPaper(null, "", 0, "downloads", shared.name))
                .thenCallRealMethod();
            api.when(() -> ModrinthApi.searchPluginsForPurpur(null, "", 0, "downloads", shared.name))
                .thenCallRealMethod();
            ModrinthApi.searchPluginsForPaper(null, "", 0, "downloads", shared.name);
            ModrinthApi.searchPluginsForPurpur(null, "", 0, "downloads", shared.name);
            api.verify(() -> ModrinthApi.searchModrinth(null, "", 0, "downloads",
                Arrays.asList(Collections.singletonList("management"), Arrays.asList("paper", "bukkit", "spigot")),
                ModrinthProjectType.PLUGIN));
            api.verify(() -> ModrinthApi.searchModrinth(null, "", 0, "downloads",
                Arrays.asList(Collections.singletonList("management"), Arrays.asList("purpur", "paper", "bukkit", "spigot")),
                ModrinthProjectType.PLUGIN));
        }
    }

    @Test
    void installedVersionUsesProviderFileIdsEvenWhenLabelsMatch() {
        DisableableMod installed = new DisableableMod();
        installed.curseForgeFileId = 42;
        CurseForgeFile current = file(42, "1.21.1", "Fabric");
        CurseForgeFile other = file(43, "1.21.1", "Fabric");
        other.displayName = current.displayName;
        assertTrue(ContentInstallQueue.Versions.matches(current, installed));
        assertFalse(ContentInstallQueue.Versions.matches(other, installed));
        assertFalse(ContentInstallQueue.Versions.matches(current, null));

        installed.modrinthVersion = new ModrinthVersion();
        installed.modrinthVersion.id = "active";
        ModrinthVersion choice = new ModrinthVersion();
        choice.id = "active";
        assertTrue(ContentInstallQueue.Versions.matches(choice, installed));
        choice.id = "older";
        assertFalse(ContentInstallQueue.Versions.matches(choice, installed));
    }

    @Test
    void projectLinksUseTheProviderApiAndIgnoreTrackingParameters() {
        BrowserProject.Link curse = new BrowserProject.Link("https://www.curseforge.com/minecraft/mc-mods/fabric-api/files");
        assertEquals(ModPlatform.CURSEFORGE, curse.platform);
        assertEquals("fabric-api", curse.slug);
        BrowserProject.Link modrinth = new BrowserProject.Link("https://modrinth.com/mod/sodium?ref=discover");
        assertEquals(ModPlatform.MODRINTH, modrinth.platform);
        assertEquals("sodium", modrinth.slug);
        for (String invalid : Arrays.asList("https://modrinth.com.example.org/mod/sodium", "https://modrinth.com/",
            "https://curseforge.com/minecraft/mc-mods/abc%26x", "file:///minecraft/mods/example.jar")) {
            assertThrows(IllegalArgumentException.class, () -> new BrowserProject.Link(invalid));
        }
    }

    @Test
    void newestCompatibleFileRespectsMinecraftAndLoader() {
        when(target.getMinecraftVersion()).thenReturn("1.21.1");
        when(target.getLoaderVersion()).thenReturn(new LoaderVersion("0.17", false, "Fabric"));
        CurseForgeProject project = new CurseForgeProject();
        project.categories = Collections.emptyList();
        assertEquals(3, CurseForgeProjectFileSelectorDialog.compatibleFiles(target, project, Arrays.asList(
            file(1, "1.21.1", "Fabric"), file(4, "1.21.1", "NeoForge"), file(3, "1.21.1", "Fabric"),
            file(5, "1.21.2", "Fabric")), AddModRestriction.STRICT).get(0).id);

        ModrinthVersion older = version("2026-01", "fabric");
        ModrinthVersion newest = version("2026-02", "fabric");
        ModrinthVersion forge = version("2026-03", "forge");
        ModrinthVersion data = version("2026-04", "datapack");
        assertEquals(Arrays.asList(newest, older), ModrinthVersionSelectorDialog.compatibleFiles(target,
            new ModrinthProject(), Arrays.asList(older, forge, data, newest), Type.mods, AddModRestriction.STRICT));
        assertEquals(Collections.singletonList(data), ModrinthVersionSelectorDialog.compatibleFiles(target,
            new ModrinthProject(), Arrays.asList(data, newest), Type.datapack, AddModRestriction.STRICT));
    }

    @Test
    void recognizesInstalledProjectsAndRequiredDependenciesAcrossProviders() {
        DisableableMod installed = new DisableableMod();
        installed.curseForgeProjectId = Constants.CURSEFORGE_FABRIC_MOD_ID;
        installed.curseForgeFileId = 1234;
        when(target.getMods()).thenReturn(Collections.singletonList(installed));
        CurseForgeProject project = new CurseForgeProject();
        project.id = installed.curseForgeProjectId;
        assertSame(installed, new BrowserProject(project, Type.mods).installed(target));
        ModrinthDependency dependency = new ModrinthDependency();
        dependency.dependencyType = ModrinthDependencyType.REQUIRED;
        dependency.projectId = Constants.MODRINTH_FABRIC_MOD_ID;
        ModrinthVersion version = version("2026", "fabric");
        version.dependencies = Collections.singletonList(dependency);
        assertTrue(ModrinthVersionSelectorDialog.missingDependencies(target, version).isEmpty());
        installed.curseForgeProjectId = 123;
        assertEquals(1, ModrinthVersionSelectorDialog.missingDependencies(target, version).size());
    }

    static CurseForgeFile file(int id, String minecraft, String loader) {
        CurseForgeFile file = new CurseForgeFile();
        file.id = id;
        file.displayName = "Example " + id;
        file.fileName = id + ".jar";
        file.dependencies = Collections.emptyList();
        file.gameVersions = Arrays.asList(minecraft, loader);
        return file;
    }

    private static ModrinthVersion version(String date, String loader) {
        ModrinthVersion version = new ModrinthVersion();
        version.datePublished = date;
        version.loaders = Collections.singletonList(loader);
        version.gameVersions = Collections.singletonList("1.21.1");
        return version;
    }
}
