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
package com.atlauncher.managers;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.mini2Dx.gettext.GetText;

import com.atlauncher.App;
import com.atlauncher.FileSystem;
import com.atlauncher.Gsons;
import com.atlauncher.data.Instance;
import com.atlauncher.data.MicrosoftAccount;
import com.atlauncher.data.Pack;
import com.atlauncher.exceptions.InvalidPack;
import com.atlauncher.repository.impl.InstanceMetadataRepository;
import com.atlauncher.utils.CurseForgeApi;
import com.atlauncher.utils.FileUtils;
import com.atlauncher.utils.Utils;

import io.reactivex.rxjava3.core.Observable;
import io.reactivex.rxjava3.subjects.BehaviorSubject;

public class InstanceManager {
    /**
     * Data holder for Instances.
     * <p>
     * Automatically updates subscribed entities downstream.
     */
    private static final BehaviorSubject<List<Instance>> INSTANCES = BehaviorSubject.createDefault(new ArrayList<>());

    /**
     * @return Observable list of instances.
     */
    public static Observable<List<Instance>> getInstancesObservable() {
        return INSTANCES;
    }

    /**
     * Non-reactive function for legacy operations.
     *
     * @return List of instances.
     */
    public static List<Instance> getInstances() {
        return INSTANCES.getValue();
    }

    private static volatile List<Path> unavailable = java.util.Collections.emptyList();

    public static List<Path> getUnavailableInstances() {
        return unavailable;
    }

    /**
     * Loads the user installed Instances
     */
    public static void loadInstances() {
        PerformanceManager.start();
        LogManager.debug("Loading instances");
        List<Instance> newInstances = new ArrayList<>();
        List<Path> failed = new ArrayList<>();
        int restored = 0;

        for (String folder : Optional.ofNullable(FileSystem.INSTANCES.toFile().list(Utils.getInstanceFileFilter()))
            .orElse(new String[0])) {
            Path instanceDir = FileSystem.INSTANCES.resolve(folder);

            Instance instance;
            try {
                InstanceMetadataRepository.LoadResult result = InstanceMetadataRepository.load(instanceDir);
                instance = result.instance;
                if (result.restoredFrom != null) {
                    restored++;
                }
            } catch (IOException | RuntimeException e) {
                failed.add(instanceDir);
                LogManager.logStackTrace("Failed to load instance in the folder " + instanceDir, e, false);
                continue;
            }

            if (Instant.EPOCH.equals(instance.launcher.createdAt)) {
                try {
                    instance.launcher.createdAt = Files.readAttributes(instanceDir.resolve("instance.json"),
                        BasicFileAttributes.class).creationTime().toInstant();
                    instance.save();
                } catch (IOException e) {
                    LogManager.logStackTrace(e);
                }
            }

            if (instance.launcher.curseForgeManifest != null
                && instance.launcher.curseForgeManifest.projectID != null
                && instance.launcher.curseForgeManifest.fileID != null) {
                LogManager.info(String.format("Converting instance \"%s\" CurseForge information",
                    instance.launcher.name));
                instance.launcher.curseForgeProject = CurseForgeApi
                    .getProjectById(instance.launcher.curseForgeManifest.projectID);
                instance.launcher.curseForgeFile = CurseForgeApi.getFileForProject(
                    instance.launcher.curseForgeManifest.projectID,
                    instance.launcher.curseForgeManifest.fileID);
                instance.launcher.curseForgeManifest = null;

                instance.save();
            }

            if (instance.launcher.numPlays == null) {
                LogManager.info(String.format("Converting instance \"%s\" numPlays/lastPlayed",
                    instance.launcher.name));
                instance.launcher.numPlays = instance.numPlays;
                instance.launcher.lastPlayed = instance.lastPlayed;

                instance.save();
            }

            if (instance.launcher.account != null
                && !AccountManager.isAccountByName(instance.launcher.account)) {
                LogManager.warn(
                    String.format("No account with name of %s, so setting instance account back to default",
                        instance.launcher.account));
                instance.launcher.account = null;
                instance.save();
            }

            newInstances.add(instance);
        }

        List<Map<String, String>> movedPacks = ConfigManager.getConfigItem("movedPacks", new ArrayList<>());

        newInstances.forEach(instance -> {
            // convert all old system instances into just a Vanilla instance
            if (instance.getPack() != null && instance.getPack().system) {
                instance.launcher.vanillaInstance = true;
                instance.launcher.packId = 0;
                instance.launcher.pack = "Minecraft";

                instance.save();
            }

            // convert packs marked as moved by ATLauncher to their new pack id & version
            try {
                if (instance.getPack() != null) {
                    Optional<Map<String, String>> packMove = movedPacks.stream()
                        .filter(mp -> Integer.parseInt(mp.get("fromPack")) == instance.launcher.packId).findFirst();

                    if (packMove.isPresent()) {
                        if (packMove.get().get("fromVersion").equals(instance.launcher.version)) {
                            Pack newPack = PackManager.getPackByID(Integer.parseInt(packMove.get().get("toPack")));

                            LogManager.info(String.format("Converting instance %s from pack %s to %s",
                                instance.launcher.name, instance.launcher.pack, newPack.name));

                            instance.launcher.packId = newPack.id;
                            instance.launcher.pack = newPack.name;
                            instance.launcher.description = newPack.description;
                            instance.launcher.version = packMove.get().get("toVersion");

                            instance.save();
                        }
                    }
                }
            } catch (NumberFormatException | InvalidPack e) {
                LogManager.logStackTrace("Error converting moved pack", e);
            }
        });

        unavailable = java.util.Collections.unmodifiableList(failed);
        INSTANCES.onNext(newInstances);
        if (restored > 0 && App.TOASTER != null) {
            App.TOASTER.pop(restored == 1
                ? GetText.tr("Instance metadata restored")
                : GetText.tr("Recovered {0} instances", restored));
        }
        LogManager.debug("Finished loading instances");
        PerformanceManager.end();
    }

    public static void setInstanceVisbility(Instance instance, boolean collapsed) {
        MicrosoftAccount selectedAccount = AccountManager.getSelectedAccount();

        if (selectedAccount != null) {
            if (collapsed) {
                // Closed It
                if (!selectedAccount.collapsedInstances.contains(instance.launcher.name)) {
                    selectedAccount.collapsedInstances.add(instance.launcher.name);
                }
            } else {
                // Opened It
                selectedAccount.collapsedInstances.remove(instance.launcher.name);
            }
            AccountManager.saveAccounts();
        }
    }

    /**
     * Removes an instance and deletes its directory.
     *
     * @param instance Instance to remove
     */
    public static void removeInstance(Instance instance) {
        List<Instance> instances = Optional.ofNullable(INSTANCES.getValue()).orElse(new ArrayList<>());

        if (instances.remove(instance)) {
            FileUtils.delete(instance.getRoot(), true);
            INSTANCES.onNext(instances);
        }
    }

    /**
     * Checks to see if there is already an instance with the name provided or not
     *
     * @param name The name of the instance to check for
     * @return True if there is an instance with the same name already
     */
    public static boolean isInstance(String name) {
        List<Instance> instances = Optional.ofNullable(INSTANCES.getValue()).orElse(new ArrayList<>());

        String safeName = name.replaceAll("[^A-Za-z0-9]", "");
        return unavailable.stream().anyMatch(path -> path.getFileName().toString().equalsIgnoreCase(safeName))
            || instances.stream().anyMatch(i -> i.getSafeName().equalsIgnoreCase(safeName));
    }

    /**
     * Checks if there is an instance by the given name
     *
     * @param name name of the Instance to find
     * @return True if the instance is found from the name
     */
    public static boolean isInstanceByName(String name) {
        List<Instance> instances = Optional.ofNullable(INSTANCES.getValue()).orElse(new ArrayList<>());

        return instances.stream().anyMatch(i -> i.launcher.name.equalsIgnoreCase(name));
    }

    /**
     * Checks if there is an instance by the given name
     *
     * @param name name of the Instance to find
     * @return True if the instance is found from the name
     */
    public static boolean isInstanceBySafeName(String name) {
        List<Instance> instances = Optional.ofNullable(INSTANCES.getValue()).orElse(new ArrayList<>());

        return instances.stream().anyMatch(i -> i.getSafeName().equalsIgnoreCase(name));
    }

    /**
     * Finds a Instance from the given name
     *
     * @param name name of the Instance to find
     * @return Instance if the instance is found from the name
     */
    public static Instance getInstanceByName(String name) {
        List<Instance> instances = Optional.ofNullable(INSTANCES.getValue()).orElse(new ArrayList<>());

        return instances.stream().filter(i -> i.launcher.name.equalsIgnoreCase(name)).findFirst()
            .orElse(null);
    }

    /**
     * Finds a Instance from the given name
     *
     * @param name name of the Instance to find
     * @return Instance if the instance is found from the name
     */
    public static Instance getInstanceBySafeName(String name) {
        List<Instance> instances = Optional.ofNullable(INSTANCES.getValue()).orElse(new ArrayList<>());

        return instances.stream().filter(i -> i.getSafeName().equalsIgnoreCase(name)).findFirst()
            .orElse(null);
    }

    public static boolean cloneInstance(Instance instance, String clonedName) {
        Instance clonedInstance = Gsons.DEFAULT.fromJson(Gsons.DEFAULT.toJson(instance), Instance.class);

        if (clonedInstance == null) {
            LogManager.error("Error Occurred While Cloning Instance! Instance Object Couldn't Be Cloned!");
        } else {
            clonedInstance.launcher.name = clonedName;
            clonedInstance.launcher.createdAt = Instant.now();
            clonedInstance.launcher.updatedAt = Instant.EPOCH;
            clonedInstance.launcher.lastPlayed = Instant.EPOCH;
            clonedInstance.ROOT = FileSystem.INSTANCES.resolve(clonedInstance.getSafeName());
            clonedInstance.uuid = UUID.randomUUID();
            FileUtils.createDirectory(clonedInstance.getRoot());
            try (DirectoryStream<Path> entries = Files.newDirectoryStream(instance.getRoot())) {
                for (Path entry : entries) {
                    String name = entry.getFileName().toString();
                    if (!InstanceMetadataRepository.isMetadataFile(name)
                        && !Utils.copyDirectory(entry.toFile(), clonedInstance.getRoot().resolve(name).toFile())) {
                        return false;
                    }
                }
                InstanceMetadataRepository.save(clonedInstance);
            } catch (IOException | RuntimeException e) {
                LogManager.logStackTrace("Failed to clone instance", e, false);
                return false;
            }

            List<Instance> instances = Optional.ofNullable(INSTANCES.getValue()).orElse(new ArrayList<>());
            instances.add(clonedInstance);
            INSTANCES.onNext(instances);
            return true;
        }
        return false;
    }

    public static void addInstance(Instance instance) {
        List<Instance> instances = Optional.ofNullable(INSTANCES.getValue()).orElse(new ArrayList<>());
        instances.add(instance);
        INSTANCES.onNext(instances);
    }

    /**
     * Update the Instance with new data
     *
     * @param instance Instance to update
     */
    public static void updateInstance(Instance instance) {
        List<Instance> instances = Optional.ofNullable(INSTANCES.getValue()).orElse(new ArrayList<>());
        instances.removeIf(it -> it.getUUID().equals(instance.getUUID()));
        instances.add(instance);
        INSTANCES.onNext(instances);
    }
}
