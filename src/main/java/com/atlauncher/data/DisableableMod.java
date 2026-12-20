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

import java.awt.Color;
import java.io.File;
import java.io.IOException;
import java.io.Serializable;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.joda.time.format.ISODateTimeFormat;

import com.atlauncher.App;
import com.atlauncher.data.curseforge.CurseForgeAttachment;
import com.atlauncher.data.curseforge.CurseForgeFile;
import com.atlauncher.data.curseforge.CurseForgeProject;
import com.atlauncher.data.modrinth.ModrinthProject;
import com.atlauncher.data.modrinth.ModrinthVersion;
import com.atlauncher.exceptions.InvalidMinecraftVersion;
import com.atlauncher.managers.LogManager;
import com.atlauncher.managers.MinecraftManager;
import com.atlauncher.network.Download;
import com.atlauncher.utils.CurseForgeApi;
import com.atlauncher.utils.Hashing;
import com.atlauncher.utils.ModrinthApi;
import com.atlauncher.utils.Pair;
import com.atlauncher.utils.Utils;
import com.google.gson.annotations.SerializedName;

public class DisableableMod implements Serializable {
    private static final List<Type> nonModTypes = Arrays.asList(Type.resourcepack,
        Type.texturepack, Type.shaderpack, Type.datapack, Type.worlds);

    public String name;
    public String version;
    public boolean optional;
    public String file;
    public String path;
    public Type type;
    public Color colour;
    public String description;
    public boolean disabled;
    public boolean userAdded = false; // Default to not being user added
    public boolean userChanged = false; // Default to not being user changed
    public boolean wasSelected = true; // Default to it being selected on install
    public boolean skipped = false; // For browser download mods if they were skipped or not

    public ModFileMetadata fileMetadata;

    @SerializedName(value = "curseForgeProjectId", alternate = { "curseModId" })
    public Integer curseForgeProjectId;

    @SerializedName(value = "curseForgeFileId", alternate = { "curseFileId" })
    public Integer curseForgeFileId;

    @SerializedName(value = "curseForgeProject", alternate = { "curseMod" })
    public CurseForgeProject curseForgeProject;

    @SerializedName(value = "curseForgeFile", alternate = { "curseFile" })
    public CurseForgeFile curseForgeFile;

    @SerializedName(value = "modrinthProject", alternate = { "modrinthMod" })
    public ModrinthProject modrinthProject;
    public ModrinthVersion modrinthVersion;
    public boolean dontScanOnModrinth = false;

    public DisableableMod(String name, String version, boolean optional, String file, String path, Type type,
        Color colour, String description, boolean disabled, boolean userAdded, boolean wasSelected, boolean skipped,
        Integer curseForgeModId, Integer curseForgeFileId, CurseForgeProject curseForgeProject,
        CurseForgeFile curseForgeFile, ModrinthProject modrinthProject, ModrinthVersion modrinthVersion) {
        this.name = name;
        this.version = version;
        this.optional = optional;
        this.file = file;
        this.path = path;
        this.type = type;
        this.colour = colour;
        this.description = description;
        this.disabled = disabled;
        this.userAdded = userAdded;
        this.wasSelected = wasSelected;
        this.skipped = skipped;
        this.curseForgeProjectId = curseForgeModId;
        this.curseForgeFileId = curseForgeFileId;
        this.curseForgeProject = curseForgeProject;
        this.curseForgeFile = curseForgeFile;
        this.modrinthProject = modrinthProject;
        this.modrinthVersion = modrinthVersion;
    }

    public DisableableMod(String name, String version, boolean optional, String file, String path, Type type,
        Color colour, String description, boolean disabled, boolean userAdded, boolean wasSelected, boolean skipped,
        Integer curseForgeModId, Integer curseForgeFileId, CurseForgeProject curseForgeProject,
        CurseForgeFile curseForgeFile) {
        this(name, version, optional, file, path, type, colour, description, disabled, userAdded, wasSelected, skipped,
            curseForgeModId, curseForgeFileId, curseForgeProject, curseForgeFile, null, null);
    }

    public DisableableMod(String name, String version, boolean optional, String file, Type type, Color colour,
        String description, boolean disabled, boolean userAdded, boolean wasSelected, boolean skipped,
        Integer curseForgeModId,
        Integer curseForgeFileId, CurseForgeProject curseForgeProject, CurseForgeFile curseForgeFile) {
        this(name, version, optional, file, null, type, colour, description, disabled, userAdded, wasSelected, skipped,
            curseForgeModId, curseForgeFileId, curseForgeProject, curseForgeFile, null, null);
    }

    public DisableableMod(String name, String version, boolean optional, String file, Type type, Color colour,
        String description, boolean disabled, boolean userAdded, boolean wasSelected, boolean skipped,
        CurseForgeProject curseForgeProject, CurseForgeFile curseForgeFile) {
        this(name, version, optional, file, null, type, colour, description, disabled, userAdded, wasSelected, skipped,
            curseForgeProject.id, curseForgeFile.id, curseForgeProject, curseForgeFile);
    }

    public DisableableMod(String name, String version, boolean optional, String file, Type type, Color colour,
        String description, boolean disabled, boolean userAdded, boolean wasSelected, boolean skipped,
        ModrinthProject modrinthProject,
        ModrinthVersion modrinthVersion) {
        this(name, version, optional, file, null, type, colour, description, disabled, userAdded, wasSelected, skipped,
            null,
            null, null, null, modrinthProject, modrinthVersion);
    }

    public DisableableMod(String name, String version, boolean optional, String file, Type type, Color colour,
        String description, boolean disabled, boolean userAdded, boolean wasSelected, boolean skipped,
        Integer curseForgeModId,
        Integer curseForgeFileId) {
        this(name, version, optional, file, null, type, colour, description, disabled, userAdded, wasSelected, skipped,
            curseForgeModId, curseForgeFileId, null, null);
    }

    public DisableableMod(String name, String version, boolean optional, String file, Type type, Color colour,
        String description, boolean disabled, boolean userAdded, boolean wasSelected, boolean skipped) {
        this(name, version, optional, file, null, type, colour, description, disabled, userAdded, wasSelected, skipped,
            null,
            null, null, null);
    }

    public DisableableMod(String name, String version, boolean optional, String file, Type type, Color colour,
        String description, boolean disabled, boolean userAdded) {
        this(name, version, optional, file, null, type, colour, description, disabled, userAdded, true, false, null,
            null,
            null, null);
    }

    public DisableableMod() {
    }

    public String getName() {
        return this.name;
    }

    public String getVersion() {
        return this.version;
    }

    public boolean isOptional() {
        return this.optional;
    }

    public boolean hasColour() {
        return this.colour != null;
    }

    public Color getColour() {
        return this.colour;
    }

    public String getDescription() {
        if (this.description == null) {
            return "";
        }
        return this.description;
    }

    public boolean isDisabled() {
        return this.disabled;
    }

    public boolean wasSelected() {
        return this.wasSelected;
    }

    public void setWasSelected(boolean wasSelected) {
        this.wasSelected = wasSelected;
    }

    public boolean isUserAdded() {
        return this.userAdded;
    }

    public boolean isUpdatable() {
        return this.isFromCurseForge() || this.isFromModrinth();
    }

    public boolean isFromCurseForge() {
        return this.curseForgeProjectId != null && this.curseForgeFileId != null;
    }

    public boolean hasFullCurseForgeInformation() {
        return this.curseForgeProject != null && this.curseForgeFile != null;
    }

    public Integer getCurseForgeModId() {
        return this.curseForgeProjectId;
    }

    public Integer getCurseForgeFileId() {
        return this.curseForgeFileId;
    }

    // A single Modrinth project can publish both a mod and a data pack.
    public boolean matchesModrinthProject(String id, Type requested) {
        if (modrinthProject == null || id == null || !id.equals(modrinthProject.id)) {
            return false;
        }
        return (type == Type.datapack) == (requested == Type.datapack);
    }

    public boolean isFromModrinth() {
        return this.modrinthProject != null && this.modrinthVersion != null;
    }

    public String getFilename() {
        return this.file;
    }

    public boolean enable(ModManagement instanceOrServer) {
        if (this.disabled) {
            if (!getFile(instanceOrServer).getParentFile().exists()) {
                getFile(instanceOrServer).getParentFile().mkdir();
            }
            if (Utils.moveFile(getDisabledFile(instanceOrServer), getFile(instanceOrServer), true)) {
                this.disabled = false;
                return true;
            }
        }
        return false;
    }

    public boolean disable(ModManagement instanceOrServer) {
        if (!this.disabled) {
            if (Utils.moveFile(getFile(instanceOrServer), getDisabledFile(instanceOrServer), true)) {
                this.disabled = true;
                return true;
            }
        }
        return false;
    }

    static boolean installReplacement(Download download, Path cachedFile, Path oldFile, Path newFile) {
        try {
            if (download.needToDownload()) {
                download.downloadFile();
            }
        } catch (IOException e) {
            LogManager.logStackTrace("Failed to download replacement for " + oldFile, e);
            return false;
        }
        return installReplacement(cachedFile, oldFile, newFile);
    }

    static boolean installBrowserReplacement(Path cachedFile, Path oldFile, Path newFile, String hash,
        long expectedSize) {
        if (hash == null || !Files.isRegularFile(cachedFile)
            || (expectedSize > 0 && cachedFile.toFile().length() != expectedSize)) {
            return false;
        }
        String actualHash = (hash.length() == 32 ? Hashing.md5(cachedFile) : Hashing.sha1(cachedFile)).toString();
        if (!hash.equalsIgnoreCase(actualHash)) {
            LogManager.warn("Browser download hash does not match for " + cachedFile.getFileName());
            return false;
        }
        return installReplacement(cachedFile, oldFile, newFile);
    }

    static boolean installDownloaded(ModManagement target, List<DisableableMod> existing, Path cached, Path destination) {
        if (existing.size() > 1) {
            LogManager.warn("Multiple installed files match " + destination + ". Select a specific file to replace.");
            return false;
        }
        Path old = null;
        if (!existing.isEmpty()) {
            File installed = existing.get(0).getActualFile(target);
            if (installed == null) {
                return false;
            }
            old = installed.toPath();
        }
        return installReplacement(cached, old, destination);
    }

    private static boolean installReplacement(Path cachedFile, Path oldFile, Path newFile) {
        try {
            if (!newFile.equals(oldFile) && Files.exists(newFile)) {
                LogManager.warn("Cannot replace " + oldFile + " because " + newFile + " already exists");
                return false;
            }

            Files.createDirectories(newFile.getParent());
            Path stagedFile = Files.createTempFile(newFile.getParent(), ".mod-update-", ".tmp");
            try {
                Files.copy(cachedFile, stagedFile, StandardCopyOption.REPLACE_EXISTING);
                if (newFile.equals(oldFile)) {
                    Files.move(stagedFile, newFile, StandardCopyOption.REPLACE_EXISTING);
                } else {
                    Files.move(stagedFile, newFile);
                    try {
                        if (oldFile != null) {
                            Files.deleteIfExists(oldFile);
                        }
                    } catch (IOException e) {
                        Files.deleteIfExists(newFile);
                        throw e;
                    }
                }
            } finally {
                Files.deleteIfExists(stagedFile);
            }
            return true;
        } catch (IOException e) {
            LogManager.logStackTrace("Failed to replace " + oldFile, e);
            return false;
        }
    }

    public boolean doesFileExist(Instance instance) {
        if (isDisabled()) {
            return getDisabledFile(instance).exists();
        }

        return getFile(instance).exists();
    }

    public Path getPath(Instance instance) {
        if (isDisabled()) {
            return getDisabledFile(instance).toPath();
        }

        return getFile(instance).toPath();
    }

    public File getActualFile(ModManagement instanceOrServer) {
        return disabled ? getDisabledFile(instanceOrServer) : getFile(instanceOrServer);
    }

    public File getDisabledFile(ModManagement instanceOrServer) {
        try {
            File enabledFile = getFile(instanceOrServer.getRoot(), instanceOrServer.getMinecraftVersion());

            if (enabledFile == null) {
                return null;
            }

            File disabledFile = new File(enabledFile.getParentFile(), enabledFile.getName() + ".disabled");
            File oldDisabledFile = getOldDisabledFile(instanceOrServer);
            if (!disabledFile.exists() && oldDisabledFile != null && oldDisabledFile.exists()) {
                return oldDisabledFile;
            }
            return disabledFile;
        } catch (InvalidPathException e) {
            LogManager.warn("Invalid path for mod " + this.name);
            return null;
        }
    }

    public File getOldDisabledFile(ModManagement instanceOrServer) {
        try {
            return instanceOrServer.getRoot().resolve("disabledmods/" + this.file).toFile();
        } catch (InvalidPathException e) {
            LogManager.warn("Invalid path for mod " + this.name);
            return null;
        }
    }

    public File getFile(ModManagement instanceOrServer) {
        return getFile(instanceOrServer.getRoot(), instanceOrServer.getMinecraftVersion());
    }

    public File getFile(Server server) {
        return getFile(server.getRoot(), server.version);
    }

    public File getFile(Instance instance) {
        return getFile(instance.getRoot(), instance.id);
    }

    public File getFile(Instance instance, Path base) {
        return getFile(base, instance.id);
    }

    public File getFile(Path base) {
        return getFile(base, null);
    }

    public File getFile(Path base, String mcVersion) {
        try {
            File dir = null;
            if (path != null) {
                dir = base.resolve(path).toFile();
            } else {
                switch (type) {
                    case jar:
                    case forge:
                    case mcpc:
                        dir = base.resolve("jarmods").toFile();
                        break;
                    case texturepack:
                        dir = base.resolve("texturepacks").toFile();
                        break;
                    case resourcepack:
                        dir = base.resolve("resourcepacks").toFile();
                        break;
                    case mods:
                        dir = base.resolve("mods").toFile();
                        break;
                    case plugins:
                        dir = base.resolve("plugins").toFile();
                        break;
                    case ic2lib:
                        dir = base.resolve("mods/ic2").toFile();
                        break;
                    case denlib:
                        dir = base.resolve("mods/denlib").toFile();
                        break;
                    case coremods:
                        dir = base.resolve("coremods").toFile();
                        break;
                    case shaderpack:
                        dir = base.resolve("shaderpacks").toFile();
                        break;
                    case datapack:
                        dir = base.resolve("datapacks").toFile();
                        break;
                    case dependency:
                        if (mcVersion != null) {
                            dir = base.resolve("mods/" + mcVersion).toFile();
                        }
                        break;
                    default:
                        LogManager.warn("Unsupported mod for enabling/disabling " + this.name);
                        break;
                }
            }
            if (dir == null) {
                LogManager.warn("null path returned for mod " + this.name);
                return null;
            }
            return new File(dir, file);
        } catch (InvalidPathException e) {
            LogManager.warn("Invalid path for mod " + this.name);
            return null;
        }
    }

    public Type getType() {
        return this.type;
    }

    public String getDiscordInviteUrl() {
        if (modrinthProject != null && modrinthProject.discordUrl != null) {
            return modrinthProject.discordUrl;
        }

        return null;
    }

    public String getSupportUrl() {
        if (modrinthProject != null && modrinthProject.issuesUrl != null) {
            return modrinthProject.issuesUrl;
        }

        if (curseForgeProject != null && curseForgeProject.hasIssuesUrl()) {
            return curseForgeProject.getIssuesUrl();
        }

        return null;
    }

    public String getCurseForgeUrl() {
        if (curseForgeProject != null && curseForgeProject.hasWebsiteUrl()) {
            return curseForgeProject.getWebsiteUrl();
        }
        // Pack manifests can identify a project before its full metadata is available.
        Integer id = curseForgeProjectId;
        if (curseForgeProject != null && curseForgeProject.id > 0) {
            id = curseForgeProject.id;
        }
        return id != null && id > 0 ? "https://www.curseforge.com/projects/" + id : null;
    }

    public String getModrinthUrl() {
        if (modrinthProject != null && modrinthProject.projectType != null && modrinthProject.slug != null
            && !modrinthProject.slug.trim().isEmpty()) {
            return modrinthProject.getWebsiteUrl();
        }
        String id = modrinthProject == null ? null : modrinthProject.id;
        if ((id == null || id.trim().isEmpty()) && modrinthVersion != null) {
            id = modrinthVersion.projectId;
        }
        return id != null && !id.trim().isEmpty() ? "https://modrinth.com/project/" + id : null;
    }

    public String getWikiUrl() {
        if (modrinthProject != null && modrinthProject.wikiUrl != null) {
            return modrinthProject.wikiUrl;
        }

        if (curseForgeProject != null && curseForgeProject.hasWikiUrl()) {
            return curseForgeProject.getWikiUrl();
        }

        return null;
    }

    public String getSourceUrl() {
        if (modrinthProject != null && modrinthProject.sourceUrl != null) {
            return modrinthProject.sourceUrl;
        }

        return null;
    }

    public static DisableableMod generateMod(File file, com.atlauncher.data.Type type, boolean enabled) {
        DisableableMod mod = new DisableableMod();
        mod.disabled = !enabled;
        mod.userAdded = true;
        mod.wasSelected = true;
        mod.file = file.getName();
        if (mod.file.endsWith(".disabled")) {
            mod.file = mod.file.substring(0, mod.file.length() - ".disabled".length());
            mod.disabled = true;
        }
        mod.type = type;
        mod.optional = true;
        mod.name = file.getName();
        mod.version = "Unknown";
        mod.description = null;

        return mod;
    }

    public ModFileMetadata readMetadata(Path path, BasicFileAttributes attributes) {
        if (fileMetadata != null && fileMetadata.matches(path, attributes)) {
            return fileMetadata;
        }
        try {
            return ModFileMetadata.read(path, attributes, !nonModTypes.contains(type));
        } catch (IOException | RuntimeException e) {
            LogManager.warn("Unable to read mod metadata for " + path + ": " + e.getMessage());
            return null;
        }
    }

    public void scanInternalModMetadata(Path path) {
        fileMetadata = null;
        refreshFileMetadata(path);
    }

    public ModFileMetadata refreshFileMetadata(Path path) {
        try {
            fileMetadata = readMetadata(path, Files.readAttributes(path, BasicFileAttributes.class));
        } catch (IOException e) {
            LogManager.warn("Unable to read file attributes for " + path + ": " + e.getMessage());
            return null;
        }
        return fileMetadata;
    }

    public String getNameFromFile(Path path) {
        return getNameFromFile(null, path);
    }

    public String getNameFromFile(ModManagement target) {
        return getNameFromFile(target, getActualFile(target).toPath());
    }

    public String getNameFromFile(ModManagement target, Path path) {
        return displayName(target, refreshFileMetadata(path));
    }

    public String displayName(ModManagement target, ModFileMetadata metadata) {
        if (nonModTypes.contains(type)) {
            return modrinthProject != null ? modrinthProject.title
                : curseForgeProject != null ? curseForgeProject.name : name;
        }
        ModFileMetadata.Details details = metadata == null ? null
            : metadata.select(target == null ? null : target.getLoaderVersion());
        return details == null || details.name == null ? name : details.name;
    }

    public String getVersionFromFile(Path path) {
        return getVersionFromFile(null, path);
    }

    public String getVersionFromFile(ModManagement target) {
        return getVersionFromFile(target, getActualFile(target).toPath());
    }

    public String getVersionFromFile(ModManagement target, Path path) {
        return displayVersion(target, refreshFileMetadata(path));
    }

    public String displayVersion(ModManagement target, ModFileMetadata metadata) {
        if (nonModTypes.contains(type)) {
            return modrinthVersion != null ? modrinthVersion.name
                : curseForgeFile != null ? curseForgeFile.displayName : version;
        }
        ModFileMetadata.Details details = metadata == null ? null
            : metadata.select(target == null ? null : target.getLoaderVersion());
        return details == null || details.version == null ? version : details.version;
    }

    public String getDescriptionFromFile(Path path) {
        return getDescriptionFromFile(null, path);
    }

    public String getDescriptionFromFile(ModManagement target, Path path) {
        if (nonModTypes.contains(type)) {
            return modrinthProject != null ? modrinthProject.description
                : curseForgeProject != null ? curseForgeProject.summary : description;
        }
        ModFileMetadata metadata = refreshFileMetadata(path);
        ModFileMetadata.Details details = metadata == null ? null
            : metadata.select(target == null ? null : target.getLoaderVersion());
        return details == null || details.description == null ? description : details.description;
    }

    public String displayDescription(ModManagement target) {
        if (modrinthProject != null && modrinthProject.description != null
            && !modrinthProject.description.trim().isEmpty()) {
            return modrinthProject.description;
        }
        if (curseForgeProject != null && curseForgeProject.summary != null
            && !curseForgeProject.summary.trim().isEmpty()) {
            return curseForgeProject.summary;
        }
        ModFileMetadata.Details details = fileMetadata == null ? null : fileMetadata.select(target.getLoaderVersion());
        return details != null && details.description != null ? details.description : description;
    }

    public String getIconUrl() {
        if (modrinthProject != null && modrinthProject.iconUrl != null && !modrinthProject.iconUrl.trim().isEmpty()) {
            return modrinthProject.iconUrl;
        }

        if (curseForgeProject != null) {
            Optional<CurseForgeAttachment> logo = curseForgeProject.getLogo();

            if (logo.isPresent()) {
                return logo.get().getThumbnailUrl();
            }
        }

        return null;
    }

    public Pair<Boolean, Pair<Object, Object>> checkForUpdateOnModrinth(ModManagement instanceOrServer,
        ModrinthProject modrinthProject, boolean reinstalling) {
        if (modrinthProject == null || (!reinstalling && this.modrinthVersion == null)) {
            return new Pair<>(false, null);
        }
        this.modrinthProject = modrinthProject;

        // Keep updates on the installed Minecraft version unless the user explicitly allows nearby versions.
        AddModRestriction restriction = App.settings.addModRestriction == AddModRestriction.LAX
            ? AddModRestriction.LAX : AddModRestriction.STRICT;
        List<ModrinthVersion> versions = ModrinthApi.getVersions(modrinthProject.id,
            restriction == AddModRestriction.STRICT ? instanceOrServer.getMinecraftVersion() : null, null);
        if (versions == null) {
            return new Pair<>(false, null);
        }
        List<ModrinthVersion> filteredVersions = ContentCompatibility.modrinth(instanceOrServer, modrinthProject,
            versions, type, restriction);

        if ((!reinstalling && filteredVersions.stream()
            .noneMatch(v -> ISODateTimeFormat.dateTimeParser().parseDateTime(v.datePublished)
                .minusSeconds(1)
                .isAfter(
                    ISODateTimeFormat.dateTimeParser().parseDateTime(modrinthVersion.datePublished))))
            || filteredVersions.size() == 0) {
            return new Pair<>(false, null);
        }

        return new Pair<>(true, new Pair<>(modrinthProject, filteredVersions));
    }

    public Pair<Boolean, Pair<Object, Object>> checkforUpdateOnCurseForge(ModManagement instanceOrServer,
        CurseForgeProject curseForgeProject, boolean reinstalling) {
        if (curseForgeProject == null) {
            return new Pair<>(false, null);
        }
        this.curseForgeProject = curseForgeProject;
        List<CurseForgeFile> curseForgeFiles = CurseForgeApi.getFilesForProject(curseForgeProject.id);

        if (curseForgeFiles == null) {
            return new Pair<>(false, null);
        }

        Stream<CurseForgeFile> curseForgeFilesStream = curseForgeFiles.stream()
            .sorted(Comparator.comparingInt((CurseForgeFile file) -> file.id).reversed());

        if (App.settings.addModRestriction == AddModRestriction.STRICT) {
            curseForgeFilesStream = curseForgeFilesStream
                .filter(file -> file.gameVersions.contains(instanceOrServer.getMinecraftVersion()));
        }

        if (App.settings.addModRestriction == AddModRestriction.LAX) {
            try {
                List<String> minecraftVersionsToSearch =
                    MinecraftManager.getMajorMinecraftVersions(instanceOrServer.getMinecraftVersion())
                        .stream().map(mv -> mv.id).collect(Collectors.toList());

                curseForgeFilesStream = curseForgeFilesStream.filter(
                    file -> file.gameVersions.stream()
                        .anyMatch(gv -> minecraftVersionsToSearch.contains(gv)));
            } catch (InvalidMinecraftVersion e) {
                LogManager.logStackTrace(e);
            }
        }

        if (!nonModTypes.contains(type) && type != Type.plugins) {
            List<CurseForgeFile> candidates = curseForgeFilesStream.collect(Collectors.toList());
            java.util.function.Predicate<List<String>> matches = ContentCompatibility.compatibleLoader(
                instanceOrServer, candidates.stream().map(file -> file.gameVersions), true);
            curseForgeFilesStream = candidates.stream().filter(file -> matches.test(file.gameVersions));
        }

        List<CurseForgeFile> filteredVersions = curseForgeFilesStream.collect(Collectors.toList());

        if ((!reinstalling
            && filteredVersions.stream().noneMatch(file -> curseForgeFileId != null && file.id > curseForgeFileId))
            || filteredVersions.size() == 0) {
            return new Pair<>(false, null);
        }

        return new Pair<>(true, new Pair<>(curseForgeProject, filteredVersions));
    }
}
