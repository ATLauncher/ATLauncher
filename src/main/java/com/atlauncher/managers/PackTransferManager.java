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
package com.atlauncher.managers;

import java.awt.Dialog.ModalityType;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.mini2Dx.gettext.GetText;

import com.atlauncher.Gsons;
import com.atlauncher.Network;
import com.atlauncher.constants.Constants;
import com.atlauncher.data.Instance;
import com.atlauncher.data.InstanceLauncher;
import com.atlauncher.data.curseforge.CurseForgeFile;
import com.atlauncher.data.curseforge.CurseForgeProject;
import com.atlauncher.data.modrinth.ModrinthProject;
import com.atlauncher.data.modrinth.ModrinthProjectType;
import com.atlauncher.data.modrinth.ModrinthVersion;
import com.atlauncher.gui.dialogs.ProgressDialog;
import com.atlauncher.repository.impl.InstanceMetadataRepository;
import com.atlauncher.utils.CurseForgeApi;
import com.atlauncher.utils.ModrinthApi;
import com.atlauncher.utils.ThumbnailCache;

import okhttp3.Call;
import okhttp3.Request;
import okhttp3.Response;

public final class PackTransferManager {
    private PackTransferManager() {
    }

    public static void transferPacks(List<Instance> instances) {
        Object rules = ConfigManager.getConfigItem("packTransfer", Collections.emptyList());
        if (!(rules instanceof List)) {
            LogManager.warn("Expected a list of pack transfers");
            return;
        }

        for (Object rule : (List<?>) rules) {
            try {
                Map<?, ?> entry = (Map<?, ?>) rule;
                int from = Integer.parseInt((String) entry.get("fromPack"));
                String to = (String) entry.get("toPack");
                String platform = (String) entry.get("toPlatform");
                if (from <= 0 || to == null || !to.matches("[a-zA-Z0-9]+")
                    || !("CurseForge".equalsIgnoreCase(platform) || "Modrinth".equalsIgnoreCase(platform))) {
                    LogManager.warn("Invalid pack transfer for pack " + from);
                    continue;
                }

                List<Instance> matches = instances.stream()
                    .filter(i -> Integer.valueOf(from).equals(i.launcher.packId) && !i.isExternalPack()
                        && !i.isVanillaInstance())
                    .collect(Collectors.toList());
                if (matches.isEmpty()) {
                    continue;
                }

                showTransferDialog(matches, platform, to);
            } catch (RuntimeException e) {
                LogManager.logStackTrace("Could not process pack transfer", e, false);
            }
        }
    }

    private static void showTransferDialog(List<Instance> matches, String platform, String to) {
        ProgressDialog<Void> dialog = new ProgressDialog<>(GetText.tr("Transferring Pack"), 0,
            GetText.tr("Transferring {0} to {1}", matches.get(0).launcher.pack, platform));
        dialog.setModalityType(ModalityType.APPLICATION_MODAL);
        dialog.setCancellable(false);
        dialog.addThread(new Thread(() -> {
            try {
                transfer(matches, platform, to);
            } catch (RuntimeException e) {
                LogManager.logStackTrace("Failed to transfer to " + platform + " " + to, e, false);
            } finally {
                dialog.close();
            }
        }));
        dialog.start();
    }

    static void transfer(List<Instance> instances, String platform, String to) {
        if ("CurseForge".equalsIgnoreCase(platform)) {
            transferCurseForge(instances, to);
        } else if ("Modrinth".equalsIgnoreCase(platform)) {
            transferModrinth(instances, to);
        }
    }

    private static void transferCurseForge(List<Instance> instances, String to) {
        int id = Integer.parseInt(to);
        CurseForgeProject project = CurseForgeApi.getProjectById(id);
        if (project == null || project.id != id || project.name == null
            || project.classId != Constants.CURSEFORGE_MODPACKS_SECTION_ID) {
            LogManager.warn("Could not find CurseForge modpack " + to);
            return;
        }
        List<CurseForgeFile> files = CurseForgeApi.getFilesForProject(id);
        if (files == null) {
            LogManager.warn("Failed to get CurseForge files for " + to);
            return;
        }

        String description = CurseForgeApi.getProjectDescription(id);
        if (description == null) {
            LogManager.warn("Failed to get CurseForge description for " + to);
            return;
        }
        String logo = project.getLogo().map(attachment -> attachment.url).orElse(null);
        for (Instance instance : instances) {
            String version = instance.launcher.version;
            if (version == null || version.trim().isEmpty() || instance.launcher.pack == null) {
                LogManager.warn("Missing installed pack or version for " + instance.launcher.name);
                continue;
            }
            // Match the complete release, optionally prefixed by the pack name, e.g. Pokehaan Craft 2-2.16.0.zip.
            Pattern name = Pattern.compile("(?i)(?:(?:" + Pattern.quote(project.name) + "|"
                + Pattern.quote(instance.launcher.pack) + ")[ _-]+)?v?" + Pattern.quote(version) + "(?:\\.zip)?");
            List<CurseForgeFile> matches = files.stream()
                .filter(f -> f.id > 0 && f.modId == id && f.isAvailable && !f.isServerPack && f.releaseType != null
                    && f.gameVersions != null && f.gameVersions.contains(instance.id) && f.displayName != null
                    && (name.matcher(f.displayName).matches()
                        || (f.fileName != null && name.matcher(f.fileName).matches())))
                .collect(Collectors.toList());
            if (matches.size() != 1) {
                logMismatch(instance, "CurseForge", to, matches.size());
                continue;
            }
            CurseForgeFile file = matches.get(0);
            save(instance, logo, target -> {
                target.pack = project.name;
                target.description = project.summary;
                target.externalPackId = project.id;
                // The installer stores the release version, not the archive's display name.
                target.version = version;
                target.curseForgeProject = project;
                target.curseForgeProjectDescription = description;
                target.curseForgeFile = file;
            });
        }
    }

    private static void transferModrinth(List<Instance> instances, String to) {
        ModrinthProject project = ModrinthApi.getProject(to);
        if (project == null || !to.equals(project.id) || project.title == null
            || project.projectType != ModrinthProjectType.MODPACK) {
            LogManager.warn("Could not find Modrinth modpack " + to);
            return;
        }
        List<ModrinthVersion> versions = ModrinthApi.getVersions(to);
        if (versions == null) {
            LogManager.warn("Failed to get Modrinth versions for " + to);
            return;
        }
        for (Instance instance : instances) {
            List<ModrinthVersion> matches = versions.stream()
                .filter(v -> to.equals(v.projectId) && v.id != null && !v.id.isEmpty() && v.name != null
                    && v.gameVersions != null && v.gameVersions.contains(instance.id)
                    && v.versionNumber != null && !v.versionNumber.isEmpty()
                    && v.versionNumber.equalsIgnoreCase(instance.launcher.version))
                .collect(Collectors.toList());
            if (matches.size() != 1) {
                logMismatch(instance, "Modrinth", to, matches.size());
                continue;
            }
            ModrinthVersion version = matches.get(0);
            save(instance, project.iconUrl, target -> {
                target.pack = project.title;
                target.description = project.description;
                target.externalPackId = 0;
                target.version = version.versionNumber;
                target.modrinthProject = project;
                target.modrinthVersion = version;
            });
        }
    }

    private static void logMismatch(Instance instance, String platform, String to, int count) {
        LogManager.warn(String.format("Skipping transfer of %s (%s) to %s %s: found %d matching releases",
            instance.launcher.name, instance.launcher.version, platform, to, count));
    }

    private static void save(Instance instance, String logo, Consumer<InstanceLauncher> apply) {
        InstanceLauncher original = instance.launcher;
        Path image = instance.getRoot().resolve("instance.png");
        boolean addedImage = false;
        try {
            // Instance.save() swallows write failures. Stage the change so a failed write can restore the original.
            InstanceLauncher target = Gsons.DEFAULT.fromJson(Gsons.DEFAULT.toJsonTree(original), InstanceLauncher.class);
            target.packId = 0;
            target.hash = null;
            target.isDev = false;
            target.java = null;
            target.requiredMemory = InstanceLauncher.getRequiredMemory(instance.getRoot(), 0);
            target.requiredPermGen = 0;
            target.enableCurseForgeIntegration = true;
            target.enableEditingMods = true;
            if (target.ignoredUpdates != null) {
                target.ignoredUpdates.clear();
            }
            apply.accept(target);
            // Native ATLauncher art lives in the shared cache. An instance-local image is a user override.
            if (logo != null && !logo.isEmpty() && Files.notExists(image)) {
                installImage(Network.CACHED_CLIENT, logo, image);
                addedImage = true;
            }
            instance.launcher = target;
            InstanceMetadataRepository.save(instance);
        } catch (IOException | RuntimeException e) {
            instance.launcher = original;
            if (addedImage) {
                try {
                    Files.deleteIfExists(image);
                } catch (IOException cleanup) {
                    e.addSuppressed(cleanup);
                }
            }
            LogManager.logStackTrace("Failed to save pack transfer for " + original.name, e, false);
            return;
        }
        LogManager.info(String.format("Transferred %s from ATLauncher pack %d to %s %s",
            original.name, original.packId, instance.getPlatformName(), instance.launcher.version));
    }

    static void installImage(Call.Factory client, String url, Path image) throws IOException {
        Request request = new Request.Builder().url(url).build();
        try (Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                throw new IOException("Failed to download pack image: HTTP " + response.code());
            }
            Path temp = Files.createTempFile(image.getParent(), "pack-image-", ".tmp");
            try {
                Files.copy(response.body().byteStream(), temp, StandardCopyOption.REPLACE_EXISTING);
                if (ThumbnailCache.loadCard(temp) == null) {
                    throw new IOException("Invalid pack image from " + url);
                }
                Files.move(temp, image);
            } finally {
                Files.deleteIfExists(temp);
            }
        }
    }
}
