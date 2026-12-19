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
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CancellationException;

import com.atlauncher.data.DisableableMod;
import com.atlauncher.data.ModFileMetadata;
import com.atlauncher.data.ModManagement;
import com.atlauncher.data.Type;
import com.atlauncher.managers.LogManager;

/** Reconcile a single content directory without changing the live instance on the worker thread. */
final class ModTableLoader {
    private final ModManagement target;
    private final List<Path> folders;
    private final List<Type> types;
    private final List<DisableableMod> tracked;
    private final IdentityHashMap<DisableableMod, ModFileMetadata> updates = new IdentityHashMap<>();
    private final IdentityHashMap<DisableableMod, Boolean> toggled = new IdentityHashMap<>();
    private final Set<DisableableMod> removed = new HashSet<>();
    private final List<DisableableMod> discovered = new ArrayList<>();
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
            if (!types.contains(mod.type)) {
                seen.add(path);
                continue;
            }
            try {
                BasicFileAttributes attributes = attributes(path);
                boolean disabled = mod.disabled;
                if (attributes == null) {
                    // An external rename to/from .disabled should retain the original provider IDs.
                    File alternate = disabled ? mod.getFile(target) : mod.getDisabledFile(target);
                    if (alternate != null && folders.contains(alternate.toPath().getParent())) {
                        Path candidate = alternate.toPath();
                        attributes = attributes(candidate);
                        if (attributes != null) {
                            path = candidate;
                            disabled = !disabled;
                        }
                    }
                }
                if (attributes == null) {
                    if (folders.contains(path.getParent()) && Files.isDirectory(path.getParent())
                        && Files.isReadable(path.getParent())) {
                        removed.add(mod);
                    }
                } else if (attributes.isRegularFile() && seen.add(path)) {
                    if (disabled != mod.disabled) {
                        toggled.put(mod, disabled);
                    }
                    addRow(mod, path, attributes, disabled);
                }
            } catch (IOException e) {
                LogManager.warn("Unable to inspect " + path + ": " + e.getMessage());
                seen.add(path);
            }
        }

        Path legacyDisabled = target.getRoot().resolve("disabledmods");
        for (Path path : target.getModPathsFromFilesystem(folders)) {
            checkCancelled();
            if (!seen.add(path)) {
                continue;
            }
            try {
                BasicFileAttributes attributes = attributes(path);
                if (attributes == null || !attributes.isRegularFile()) {
                    continue;
                }
                Type type = types.get(folders.indexOf(path.getParent()));
                DisableableMod mod = DisableableMod.generateMod(path.toFile(), type,
                    !legacyDisabled.equals(path.getParent()));
                discovered.add(mod);
                addRow(mod, path, attributes, mod.disabled);
            } catch (IOException e) {
                LogManager.warn("Unable to inspect " + path + ": " + e.getMessage());
            }
        }
    }

    private static BasicFileAttributes attributes(Path path) throws IOException {
        try {
            return Files.readAttributes(path, BasicFileAttributes.class);
        } catch (NoSuchFileException e) {
            return null;
        }
    }

    private void addRow(DisableableMod mod, Path path, BasicFileAttributes attributes, boolean disabled) {
        ModFileMetadata metadata = mod.readMetadata(path, attributes);
        if (metadata != mod.fileMetadata) {
            updates.put(mod, metadata);
        }
        rows.add(row(target, mod, metadata, disabled, attributes.lastModifiedTime().toMillis()));
    }

    static Object[] row(ModManagement target, DisableableMod mod, ModFileMetadata metadata, boolean disabled, long time) {
        return new Object[] { mod, !disabled, mod.displayName(target, metadata),
            mod.displayVersion(target, metadata), new Date(time) };
    }

    // Only commit an accepted scan on the EDT. Never remove files from disk here.
    boolean applyChanges() {
        if (updates.isEmpty() && discovered.isEmpty() && removed.isEmpty() && toggled.isEmpty()) {
            return false;
        }
        updates.forEach((mod, metadata) -> mod.fileMetadata = metadata);
        toggled.forEach((mod, disabled) -> mod.disabled = disabled);
        target.getMods().removeAll(removed);
        target.getMods().addAll(discovered);
        return true;
    }

    private static void checkCancelled() {
        if (Thread.currentThread().isInterrupted()) {
            throw new CancellationException();
        }
    }
}
