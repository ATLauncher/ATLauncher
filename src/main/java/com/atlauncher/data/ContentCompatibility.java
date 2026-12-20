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

import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.atlauncher.data.minecraft.loaders.LoaderVersion;
import com.atlauncher.data.modrinth.ModrinthProject;
import com.atlauncher.data.modrinth.ModrinthProjectType;
import com.atlauncher.data.modrinth.ModrinthVersion;
import com.atlauncher.exceptions.InvalidMinecraftVersion;
import com.atlauncher.managers.ConfigManager;
import com.atlauncher.managers.LogManager;
import com.atlauncher.managers.MinecraftManager;

public final class ContentCompatibility {
    private ContentCompatibility() {}

    public static List<ModrinthVersion> modrinth(ModManagement instanceOrServer, ModrinthProject project,
        List<ModrinthVersion> versionsData, Type installType, AddModRestriction restriction) {
        Stream<ModrinthVersion> modrinthVersionsStream = versionsData.stream()
            .sorted(Comparator.comparing((ModrinthVersion version) -> version.datePublished).reversed());

        LoaderVersion loaderVersion = instanceOrServer.getLoaderVersion();
        String minecraftVersion = instanceOrServer.getMinecraftVersion();

        if (installType == Type.datapack) {
            modrinthVersionsStream = modrinthVersionsStream
                .filter(v -> v.loaders != null && v.loaders.contains("datapack"));
        }

        if (restriction == AddModRestriction.STRICT) {
            modrinthVersionsStream = modrinthVersionsStream.filter(v -> v.gameVersions.contains(minecraftVersion));
        } else if (restriction == AddModRestriction.LAX) {
            try {
                List<String> minecraftVersionsToSearch = MinecraftManager
                    .getMajorMinecraftVersions(minecraftVersion).stream().map(mv -> mv.id)
                    .collect(Collectors.toList());

                modrinthVersionsStream = modrinthVersionsStream.filter(
                    v -> v.gameVersions.stream().anyMatch(minecraftVersionsToSearch::contains));
            } catch (InvalidMinecraftVersion e) {
                LogManager.logStackTrace(e);
            }
        }

        List<ModrinthVersion> candidates = modrinthVersionsStream.collect(Collectors.toList());
        // A project can publish both mods and plugins, including proxy-only builds.
        if (loaderVersion != null && (installType == Type.plugins || project.projectType == ModrinthProjectType.PLUGIN
            || (restriction != AddModRestriction.NONE && project.projectType == ModrinthProjectType.MOD
                && installType != Type.datapack))) {
            Predicate<List<String>> matches = compatibleLoader(instanceOrServer, candidates.stream()
                .map(v -> v.loaders), false);
            return candidates.stream().filter(v -> matches.test(v.loaders)).collect(Collectors.toList());
        }
        return candidates;
    }

    // Decide Connector fallback once per project, using only releases for the requested Minecraft versions.
    public static Predicate<List<String>> compatibleLoader(ModManagement target, Stream<List<String>> releases,
        boolean curseForge) {
        LoaderVersion loader = target.getLoaderVersion();
        Set<String> accepted = new HashSet<>();
        String forge = curseForge ? "Forge" : "forge";
        String neo = curseForge ? "NeoForge" : "neoforge";
        String fabric = curseForge ? "Fabric" : "fabric";
        String quilt = curseForge ? "Quilt" : "quilt";
        if (loader != null) {
            if (loader.isForge() || loader.isNeoForge()) {
                if (loader.isNeoForge()) {
                    accepted.add(neo);
                }
                if (loader.isForge() || ConfigManager.getConfigItem("loaders.neoforge.forgeCompatibleMinecraftVersions",
                    Collections.emptyList()).contains(target.getMinecraftVersion())) {
                    accepted.add(forge);
                }
                if (target.isForgeLikeAndHasInstalledSinytraConnector()
                    && releases.noneMatch(tags -> tags != null && !Collections.disjoint(tags, accepted))) {
                    accepted.add(fabric);
                }
            } else if (loader.isFabric() || loader.isLegacyFabric() || loader.isQuilt()) {
                accepted.add(fabric);
                if (loader.isLegacyFabric()) {
                    accepted.add("legacy-fabric");
                }
                if (loader.isQuilt()) {
                    accepted.add(quilt);
                }
            } else if (loader.isPaper() || loader.isPurpur()) {
                Collections.addAll(accepted, "paper", "bukkit", "spigot");
                if (loader.isPurpur()) {
                    accepted.add("purpur");
                }
            }
        }
        // Older CurseForge files often carry only the Minecraft version.
        return tags -> tags != null && (!Collections.disjoint(tags, accepted)
            || (curseForge && !tags.contains(forge) && !tags.contains(neo)
                && !tags.contains(fabric) && !tags.contains(quilt)));
    }
}
