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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;

import com.atlauncher.data.DisableableMod;
import com.atlauncher.data.ModManagement;
import com.atlauncher.data.Type;
import com.atlauncher.managers.LogManager;

/** Reads a single tab's files without changing the live mod list or its metadata on the worker thread. */
final class ModTableLoader {
    private final ModManagement target;
    private final List<Path> folders;
    private final List<Type> types;
    private final List<DisableableMod> tracked;
    private final Map<DisableableMod, Map<String, String>> cacheUpdates = new IdentityHashMap<>();
    final List<DisableableMod> discovered = new ArrayList<>();
    final List<Object[]> rows = new ArrayList<>();

    ModTableLoader(ModManagement target, List<Path> folders, List<Type> types) {
        this.target = target;
        this.folders = folders;
        this.types = types;
        tracked = new ArrayList<>(target.getMods());
    }

    void scan() {
        Set<Path> seen = new HashSet<>();
        for (DisableableMod mod : tracked) {
            checkCancelled();
            if (!mod.wasSelected || mod.skipped) {
                continue;
            }
            File file = mod.getActualFile(target);
            if (file == null) {
                continue;
            }
            Path path = file.toPath();
            if (seen.add(path) && types.contains(mod.type) && file.isFile()) {
                DisableableMod metadata = mod.copyForMetadataLookup();
                rows.add(row(target, path, mod, metadata));
                if (metadata.internalModMetadata.size() != mod.internalModMetadata.size()) {
                    cacheUpdates.put(mod, metadata.internalModMetadata);
                }
            }
        }

        Path legacyDisabled = target.getRoot().resolve("disabledmods");
        for (Path path : target.getModPathsFromFilesystem(folders)) {
            checkCancelled();
            if (!seen.add(path)) {
                continue;
            }
            Type type = types.get(folders.indexOf(path.getParent()));
            DisableableMod mod = DisableableMod.generateMod(path.toFile(), type, !legacyDisabled.equals(path.getParent()));
            mod.scanInternalModMetadata(path);
            discovered.add(mod);
            rows.add(row(target, path, mod, mod));
        }
    }

    // Only publish cached JAR metadata once the editor has accepted this scan on the EDT.
    void applyMetadata() {
        cacheUpdates.forEach((mod, metadata) -> mod.internalModMetadata.putAll(metadata));
    }

    private static void checkCancelled() {
        if (Thread.currentThread().isInterrupted()) {
            throw new CancellationException();
        }
    }

    static Object[] row(ModManagement target, Path path, DisableableMod mod, DisableableMod metadata) {
        Date modified;
        try {
            modified = new Date(Files.getLastModifiedTime(path).toMillis());
        } catch (IOException e) {
            modified = new Date();
        }
        String name = mod.name;
        String version = mod.version;
        try {
            name = metadata.getNameFromFile(target, path);
            version = metadata.getVersionFromFile(target, path);
        } catch (RuntimeException e) {
            LogManager.logStackTrace("Failed to read mod details from " + path, e, false);
        }
        return new Object[] { mod, !mod.disabled, name, version, modified };
    }
}
