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

import java.awt.Window;
import java.io.File;
import java.nio.file.Path;
import java.util.List;

import com.atlauncher.FileSystem;
import com.atlauncher.data.curseforge.CurseForgeFile;
import com.atlauncher.data.curseforge.CurseForgeFileHash;
import com.atlauncher.data.curseforge.CurseForgeProject;
import com.atlauncher.data.minecraft.loaders.LoaderVersion;
import com.atlauncher.data.modrinth.ModrinthDownloadMetadata;
import com.atlauncher.data.modrinth.ModrinthFile;
import com.atlauncher.data.modrinth.ModrinthProject;
import com.atlauncher.data.modrinth.ModrinthVersion;
import com.atlauncher.interfaces.NetworkProgressable;
import com.atlauncher.network.Download;
import com.atlauncher.utils.FileUtils;
import com.atlauncher.workers.BackgroundImageWorker;

import okhttp3.OkHttpClient;

/**
 * Interface for mod management. Used by Instances as well as Servers to manage the mods/plugins for them.
 */
public interface ModManagement {
    public abstract Path getRoot();

    public abstract String getName();

    public abstract String getVersion();

    public abstract String getMinecraftVersion();

    public abstract LoaderVersion getLoaderVersion();

    public abstract boolean supportsPlugins();

    public abstract boolean isForgeLikeAndHasInstalledSinytraConnector();

    public abstract List<DisableableMod> getMods();

    default void addMod(DisableableMod mod) {
        getMods().add(mod);
        BackgroundImageWorker.prefetchProjectIcon(mod.getIconUrl());
    }

    default void addMods(List<DisableableMod> modsToAdd) {
        getMods().addAll(modsToAdd);
        modsToAdd.forEach(mod -> BackgroundImageWorker.prefetchProjectIcon(mod.getIconUrl()));
    }

    public abstract void removeMod(DisableableMod mod);

    public abstract void addFileFromCurseForge(CurseForgeProject mod, CurseForgeFile file, NetworkProgressable dialog);

    public default void addFileFromModrinth(ModrinthProject project, ModrinthVersion version, ModrinthFile file,
            Type installType, NetworkProgressable dialog) {
        addFileFromModrinth(project, version, file, installType, ModrinthDownloadMetadata.Reason.STANDALONE, null,
            dialog);
    }

    public default void addFileFromModrinth(ModrinthProject project, ModrinthVersion version, ModrinthFile file,
            Type installType, ModrinthDownloadMetadata.Reason downloadReason, NetworkProgressable dialog) {
        addFileFromModrinth(project, version, file, installType, downloadReason, null, dialog);
    }

    public abstract void addFileFromModrinth(ModrinthProject project, ModrinthVersion version, ModrinthFile file,
            Type installType, ModrinthDownloadMetadata.Reason downloadReason, String dependentVersionId,
            NetworkProgressable dialog);

    public abstract void scanMissingMods(Window parent);

    public abstract void setNotes(String notes);

    public abstract String getNotes();

    public abstract void setShouldWrapNotes(boolean shouldWrapNotes);

    public abstract boolean shouldWrapNotes();

    public abstract String getPackName();

    public abstract String getPlatformName();

    public abstract boolean isVanillaInstance();

    public abstract void save();

    public abstract List<Path> getLogPathsFromFilesystem(List<Path> logPaths);

    public abstract List<Path> getModPathsFromFilesystem(List<Path> modPaths);

    public abstract DisableableMod reinstallModFromModrinth(DisableableMod mod, ModrinthProject project,
        ModrinthVersion version,
        OkHttpClient progressClient);

    public default DisableableMod reinstallModFromCurseForge(DisableableMod mod, CurseForgeProject project,
        CurseForgeFile version, OkHttpClient progressClient) {
        File enabledFile = mod.getFile(this);
        File installedFile = mod.getActualFile(this);
        if (enabledFile == null || installedFile == null) {
            return null;
        }

        String filename = mod.disabled ? version.fileName + ".disabled" : version.fileName;
        Path cachedFile = FileUtils.resolveInside(FileSystem.DOWNLOADS, version.fileName);
        Path oldFile = installedFile.toPath();
        Path newFile = FileUtils.resolveInside(enabledFile.toPath().getParent(), filename);
        String hash = version.hashes.stream().filter(CurseForgeFileHash::isSha1).map(h -> h.value).findFirst()
            .orElseGet(() -> version.hashes.stream().filter(CurseForgeFileHash::isMd5)
                .map(h -> h.value).findFirst().orElse(null));

        if (version.downloadUrl == null) {
            if (!DisableableMod.installBrowserReplacement(cachedFile, oldFile, newFile, hash, version.fileLength)) {
                return null;
            }
        } else {
            Download download = Download.build().setUrl(version.downloadUrl)
                .downloadTo(cachedFile).size(version.fileLength).withHttpClient(progressClient);
            if (hash != null) {
                download.hash(hash);
            }
            if (!DisableableMod.installReplacement(download, cachedFile, oldFile, newFile)) {
                return null;
            }
        }

        DisableableMod replacement = new DisableableMod(project.name, version.displayName, true, version.fileName,
            mod.type, null, project.summary, mod.disabled, mod.userAdded, true, false, project, version);
        replacement.path = mod.path;
        replacement.userChanged = true;
        replacement.scanInternalModMetadata(newFile);
        return replacement;
    }
}
