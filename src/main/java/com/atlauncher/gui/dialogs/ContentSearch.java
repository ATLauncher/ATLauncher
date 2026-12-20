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
package com.atlauncher.gui.dialogs;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import com.atlauncher.App;
import com.atlauncher.data.AddModRestriction;
import com.atlauncher.data.ModManagement;
import com.atlauncher.data.curseforge.CurseForgeCategoryForGame;
import com.atlauncher.data.curseforge.CurseForgeProject;
import com.atlauncher.data.modrinth.ModrinthCategory;
import com.atlauncher.data.modrinth.ModrinthSearchResult;
import com.atlauncher.exceptions.InvalidMinecraftVersion;
import com.atlauncher.managers.LogManager;
import com.atlauncher.managers.MinecraftManager;
import com.atlauncher.utils.ComboItem;
import com.atlauncher.utils.CurseForgeApi;
import com.atlauncher.utils.ModrinthApi;
import com.atlauncher.utils.Utils;

public final class ContentSearch {
    private ContentSearch() {}

    public static List<CurseForgeProject> curseForge(ModManagement instanceOrServer, String sectionValue,
        String query, int page, String sortValue, String category) {
        String versionToSearchFor = App.settings.addModRestriction == AddModRestriction.STRICT
                ? instanceOrServer.getMinecraftVersion()
                : null;

        if (sectionValue.equals("Data Packs")) {
            return CurseForgeApi.searchDataPacks(versionToSearchFor, query, page, sortValue, category);
        } else if (sectionValue.equals("Resource Packs")) {
            return CurseForgeApi.searchResourcePacks(query, page, sortValue, category);
        } else if (sectionValue.equals("Shaders")) {
            return CurseForgeApi.searchShaderPacks(query, page, sortValue, category);
        } else if (sectionValue.equals("Worlds")) {
            return CurseForgeApi.searchWorlds(versionToSearchFor, query, page, sortValue, category);
        } else if (sectionValue.equals("Plugins")) {
            return CurseForgeApi.searchPlugins(versionToSearchFor, query, page, sortValue, category);
        } else {
            if (instanceOrServer.getLoaderVersion().isFabric()
                    || instanceOrServer.getLoaderVersion().isLegacyFabric()) {
                return CurseForgeApi.searchModsForFabric(versionToSearchFor, query, page, sortValue, category);
            } else if (instanceOrServer.getLoaderVersion().isQuilt()) {
                return CurseForgeApi.searchModsForQuilt(versionToSearchFor, query, page, sortValue, category);
            } else if (instanceOrServer.isForgeLikeAndHasInstalledSinytraConnector()) {
                if (instanceOrServer.getLoaderVersion().isForge()) {
                    return CurseForgeApi.searchModsForForgeOrFabric(versionToSearchFor, query, page, sortValue, category);
                } else {
                    return CurseForgeApi.searchModsForNeoForgeOrFabric(versionToSearchFor, query, page, sortValue, category);
                }
            } else if (instanceOrServer.getLoaderVersion().isForge()) {
                return CurseForgeApi.searchModsForForge(versionToSearchFor, query, page, sortValue, category);
            } else if (instanceOrServer.getLoaderVersion().isNeoForge()) {
                return CurseForgeApi.searchModsForNeoForge(versionToSearchFor, query, page, sortValue, category);
            } else {
                return CurseForgeApi.searchMods(versionToSearchFor, query, page, sortValue, category);
            }
        }
    }

    public static ModrinthSearchResult modrinth(ModManagement instanceOrServer, String sectionValue,
        String query, int page, String sortValue, String category) {
        List<String> versionsToSearchFor = new ArrayList<>();

        if (App.settings.addModRestriction == AddModRestriction.STRICT) {
            versionsToSearchFor.add(instanceOrServer.getMinecraftVersion());
        } else if (App.settings.addModRestriction == AddModRestriction.LAX) {
            try {
                versionsToSearchFor.addAll(MinecraftManager
                        .getMajorMinecraftVersions(instanceOrServer.getMinecraftVersion()).stream()
                        .map(mv -> mv.id).collect(Collectors.toList()));
            } catch (InvalidMinecraftVersion e) {
                LogManager.logStackTrace(e);
                versionsToSearchFor = null;
            }
        } else if (App.settings.addModRestriction == AddModRestriction.NONE) {
            versionsToSearchFor = null;
        }

        if (sectionValue.equals("Data Packs")) {
            return ModrinthApi.searchDataPacks(versionsToSearchFor, query, page, sortValue, category);
        } else if (sectionValue.equals("Resource Packs")) {
            return ModrinthApi.searchResourcePacks(versionsToSearchFor, query, page, sortValue, category);
        } else if (sectionValue.equals("Shaders")) {
            return ModrinthApi.searchShaders(versionsToSearchFor, query, page, sortValue, category);
        } else if (sectionValue.equals("Plugins")) {
            if (instanceOrServer.getLoaderVersion().isPaper()) {
                return ModrinthApi.searchPluginsForPaper(versionsToSearchFor, query, page, sortValue, category);
            } else if (instanceOrServer.getLoaderVersion().isPurpur()) {
                return ModrinthApi.searchPluginsForPurpur(versionsToSearchFor, query, page, sortValue, category);
            }
        } else {
            if (instanceOrServer.getLoaderVersion().isFabric()) {
                return ModrinthApi.searchModsForFabric(versionsToSearchFor, query, page, sortValue, category);
            } else if (instanceOrServer.getLoaderVersion().isLegacyFabric()) {
                return ModrinthApi.searchModsForLegacyFabric(versionsToSearchFor, query, page, sortValue, category);
            } else if (instanceOrServer.getLoaderVersion().isQuilt()) {
                return ModrinthApi.searchModsForQuiltOrFabric(versionsToSearchFor, query, page, sortValue, category);
            } else if (instanceOrServer.isForgeLikeAndHasInstalledSinytraConnector()) {
                if (instanceOrServer.getLoaderVersion().isForge()) {
                    return ModrinthApi.searchModsForForgeOrFabric(versionsToSearchFor, query, page, sortValue, category);
                } else {
                    return ModrinthApi.searchModsForNeoForgeOrFabric(versionsToSearchFor, query, page, sortValue, category);
                }
            } else if (instanceOrServer.getLoaderVersion().isForge()) {
                return ModrinthApi.searchModsForForge(versionsToSearchFor, query, page, sortValue, category);
            } else if (instanceOrServer.getLoaderVersion().isNeoForge()) {
                return ModrinthApi.searchModsForNeoForge(versionsToSearchFor, query, page, sortValue, category);
            }
        }
        return null;
    }

    public static List<ComboItem<String>> categories(boolean isCurseForge, String sectionValue) {
        List<ComboItem<String>> result = new ArrayList<>();
        if (isCurseForge) {
            List<CurseForgeCategoryForGame> categories = new ArrayList<>();

            if (sectionValue.equals("Data Packs")) {
                categories.addAll(CurseForgeApi.getCategoriesForDataPacks());
            } else if (sectionValue.equals("Resource Packs")) {
                categories.addAll(CurseForgeApi.getCategoriesForResourcePacks());
            } else if (sectionValue.equals("Shaders")) {
                categories.addAll(CurseForgeApi.getCategoriesForShaderPacks());
            } else if (sectionValue.equals("Worlds")) {
                categories.addAll(CurseForgeApi.getCategoriesForWorlds());
            } else if (sectionValue.equals("Plugins")) {
                categories.addAll(CurseForgeApi.getCategoriesForPlugins());
            } else {
                categories.addAll(CurseForgeApi.getCategoriesForMods());
            }

            categories.forEach(
                    c -> result.add(new ComboItem<>(String.valueOf(c.id), c.name)));
        } else {
            List<ModrinthCategory> categories = new ArrayList<>();

            if (sectionValue.equals("Data Packs")) {
                categories.addAll(ModrinthApi.getCategoriesForDataPacks());
            } else if (sectionValue.equals("Resource Packs")) {
                categories.addAll(ModrinthApi.getCategoriesForResourcePacks());
            } else if (sectionValue.equals("Shaders")) {
                categories.addAll(ModrinthApi.getCategoriesForShaders());
            } else if (sectionValue.equals("Plugins")) {
                categories.addAll(ModrinthApi.getCategoriesForPlugins());
            } else {
                categories.addAll(ModrinthApi.getCategoriesForMods());
            }

            categories.forEach(
                    c -> result.add(new ComboItem<>(c.name, Utils.capitalize(c.name))));
        }
        return result;
    }
}
