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

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.atlauncher.data.DisableableMod;
import com.atlauncher.data.ModFileMetadata;
import com.atlauncher.data.ModManagement;
import com.atlauncher.data.curseforge.CurseForgeFile;
import com.atlauncher.data.curseforge.CurseForgeFingerprint;
import com.atlauncher.data.curseforge.CurseForgeProject;
import com.atlauncher.data.modrinth.ModrinthProject;
import com.atlauncher.data.modrinth.ModrinthVersion;
import com.atlauncher.managers.LogManager;
import com.atlauncher.utils.CurseForgeApi;
import com.atlauncher.utils.Hashing;
import com.atlauncher.utils.ModrinthApi;
import com.atlauncher.utils.Pair;

final class ModMetadataLookup {
    private final Map<DisableableMod, Path> files = new HashMap<>();

    ModMetadataLookup(ModManagement instanceOrServer, List<DisableableMod> mods) {
        for (DisableableMod mod : mods) {
            File file = mod.getActualFile(instanceOrServer);
            if (file != null && file.isFile()) {
                files.put(mod, file.toPath());
            }
        }
    }

    Map<DisableableMod, ModFileMetadata> readArchives() {
        Map<DisableableMod, ModFileMetadata> metadata = new HashMap<>();
        files.forEach((mod, path) -> {
            if (!Thread.currentThread().isInterrupted()) {
                DisableableMod scannedMod = new DisableableMod();
                scannedMod.type = mod.type;
                scannedMod.scanInternalModMetadata(path);
                metadata.put(mod, scannedMod.fileMetadata);
            }
        });
        return metadata;
    }

    Map<DisableableMod, Pair<CurseForgeProject, CurseForgeFile>> findOnCurseForge() {
        Map<DisableableMod, Pair<CurseForgeProject, CurseForgeFile>> results = new HashMap<>();
        Map<DisableableMod, Long> fingerprints = new HashMap<>();
        files.forEach((mod, path) -> {
            if (!Thread.currentThread().isInterrupted()) {
                try {
                    fingerprints.put(mod, Hashing.murmur(path));
                } catch (IOException e) {
                    LogManager.logStackTrace("Failed to fingerprint " + path, e);
                }
            }
        });
        if (fingerprints.isEmpty() || Thread.currentThread().isInterrupted()) {
            return results;
        }

        CurseForgeFingerprint matches = CurseForgeApi.checkFingerprints(
            fingerprints.values().stream().distinct().toArray(Long[]::new));
        if (matches == null || matches.exactMatches == null || matches.exactMatches.isEmpty()) {
            return results;
        }

        int[] projectIds = matches.exactMatches.stream().filter(Objects::nonNull)
            .mapToInt(match -> match.id).distinct().toArray();
        if (projectIds.length == 0 || Thread.currentThread().isInterrupted()) {
            return results;
        }
        Map<Integer, CurseForgeProject> projects = CurseForgeApi.getProjectsAsMap(projectIds);
        if (projects == null) {
            return results;
        }

        Map<Long, Pair<CurseForgeProject, CurseForgeFile>> matchesByFingerprint = new HashMap<>();
        matches.exactMatches.forEach(match -> {
            if (match != null && match.file != null && projects.containsKey(match.id)) {
                matchesByFingerprint.put(match.file.packageFingerprint, new Pair<>(projects.get(match.id), match.file));
            }
        });
        fingerprints.forEach((mod, fingerprint) -> {
            if (matchesByFingerprint.containsKey(fingerprint)) {
                results.put(mod, matchesByFingerprint.get(fingerprint));
            }
        });
        return results;
    }

    Map<DisableableMod, Pair<ModrinthProject, ModrinthVersion>> findOnModrinth() {
        Map<DisableableMod, Pair<ModrinthProject, ModrinthVersion>> results = new HashMap<>();
        Map<DisableableMod, String> hashes = new HashMap<>();
        files.forEach((mod, path) -> {
            if (!Thread.currentThread().isInterrupted()) {
                String hash = Hashing.sha1(path).toString();
                if (hash.length() == 40) {
                    hashes.put(mod, hash);
                }
            }
        });
        if (hashes.isEmpty() || Thread.currentThread().isInterrupted()) {
            return results;
        }

        Map<String, ModrinthVersion> versions = ModrinthApi.getVersionsFromSha1Hashes(
            hashes.values().stream().distinct().toArray(String[]::new));
        if (versions == null || versions.isEmpty() || Thread.currentThread().isInterrupted()) {
            return results;
        }
        Map<String, ModrinthProject> projects = ModrinthApi.getProjectsAsMap(
            versions.values().stream().map(version -> version.projectId).distinct().toArray(String[]::new));
        if (projects == null) {
            return results;
        }

        hashes.forEach((mod, hash) -> {
            ModrinthVersion version = versions.get(hash);
            if (version != null && projects.containsKey(version.projectId)) {
                results.put(mod, new Pair<>(projects.get(version.projectId), version));
            }
        });
        return results;
    }
}
