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

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ExecutionException;

import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;

import org.mini2Dx.gettext.GetText;

import com.atlauncher.Network;
import com.atlauncher.data.DisableableMod;
import com.atlauncher.data.AddModRestriction;
import com.atlauncher.data.json.DownloadType;
import com.atlauncher.data.json.Mod;
import com.atlauncher.gui.dialogs.BrowserDownloadDialog;
import com.atlauncher.data.ModManagement;
import com.atlauncher.data.curseforge.CurseForgeFile;
import com.atlauncher.data.modrinth.ModrinthProject;
import com.atlauncher.data.modrinth.ModrinthVersion;
import com.atlauncher.gui.dialogs.CurseForgeProjectFileSelectorDialog;
import com.atlauncher.gui.dialogs.ModrinthVersionSelectorDialog;
import com.atlauncher.interfaces.NetworkProgressable;
import com.atlauncher.managers.LogManager;
import com.atlauncher.network.Analytics;
import com.atlauncher.utils.CurseForgeApi;
import com.atlauncher.utils.ModrinthApi;

/** One writer per editor. Queue state and all UI callbacks belong to the EDT. */
final class ContentInstallQueue {
    private final EditDialog editor;
    private final Deque<Job> jobs = new ArrayDeque<>();

    ContentInstallQueue(EditDialog editor) {
        this.editor = editor;
    }

    boolean active() {
        return !jobs.isEmpty();
    }

    boolean contains(BrowserProject project) {
        return jobs.stream().anyMatch(job -> job.project.key.equals(project.key));
    }

    void enqueue(ContentBrowser owner, BrowserProject project, Versions versions, int index) {
        if (!editor.isCurrent(owner.target) || contains(project) || !editor.canInstall()
            || (versions == null && project.installed(owner.target) != null)) {
            return;
        }
        jobs.add(new Job(owner, project, versions, index));
        if (jobs.size() == 1) {
            editor.cancelPendingScans();
            jobs.element().execute();
        }
        editor.installStateChanged();
    }

    static final class Versions {
        final ModrinthProject modrinth;
        final List<ModrinthVersion> versions;
        final List<CurseForgeFile> files;

        Versions(ModManagement target, BrowserProject project, AddModRestriction restriction) {
            if (project.curse != null) {
                modrinth = null;
                versions = Collections.emptyList();
                List<CurseForgeFile> candidates = CurseForgeApi.getFilesForProject(project.curse.id);
                if (candidates == null) {
                    throw new IllegalStateException("Unable to retrieve CurseForge files for " + project.id);
                }
                files = CurseForgeProjectFileSelectorDialog.compatibleFiles(target, project.curse, candidates, restriction);
            } else {
                modrinth = ModrinthApi.getProject(project.id);
                List<ModrinthVersion> candidates = ModrinthApi.getVersions(project.id);
                if (modrinth == null || candidates == null) {
                    throw new IllegalStateException("Unable to retrieve Modrinth versions for " + project.id);
                }
                versions = ModrinthVersionSelectorDialog.compatibleFiles(target, modrinth, candidates, project.type,
                    restriction);
                files = Collections.emptyList();
            }
        }

        static boolean matches(Object value, DisableableMod current) {
            if (current == null) {
                return false;
            }
            if (value instanceof CurseForgeFile) {
                return Integer.valueOf(((CurseForgeFile) value).id).equals(current.curseForgeFileId);
            }
            return value instanceof ModrinthVersion && current.modrinthVersion != null
                && current.modrinthVersion.id != null && current.modrinthVersion.id.equals(((ModrinthVersion) value).id);
        }

        List<?> choices() {
            return modrinth == null ? files : versions;
        }
    }

    boolean installing(BrowserProject project) {
        return active() && jobs.element().project.key.equals(project.key);
    }

    String status() {
        if (!active()) {
            return "";
        }
        String name = jobs.element().project.name;
        return jobs.size() == 1 ? GetText.tr("Installing {0}", name)
            : GetText.tr("Installing {0} ({1} queued)", name, jobs.size() - 1);
    }

    private final class Job extends SwingWorker<String, String> implements NetworkProgressable {
        final ContentBrowser owner;
        final BrowserProject project;
        final int index;
        final DisableableMod original;
        Versions versions;
        long total;
        long received;
        int lastPercent = -1;

        Job(ContentBrowser owner, BrowserProject project, Versions versions, int index) {
            this.owner = owner;
            this.project = project;
            this.versions = versions;
            this.index = index;
            original = project.installed(owner.target);
        }

        @Override
        protected String doInBackground() throws Exception {
            ModManagement target = owner.target;
            if (project.installed(target) != original) {
                return GetText.tr("Installed version changed. Refresh and try again.");
            }
            publish(GetText.tr("Checking versions..."));
            if (versions == null) {
                // Relaxed settings are for explicit choices. Never auto-install a different Minecraft version.
                versions = new Versions(target, project, AddModRestriction.STRICT);
            }
            if (versions.choices().isEmpty()) {
                return owner.incompatible();
            }
            publish(GetText.tr("Installing..."));
            if (original != null) {
                return replace(target);
            }
            if (project.curse != null) {
                CurseForgeFile file = versions.files.get(index);
                if (!CurseForgeProjectFileSelectorDialog.missingDependencies(target, file).isEmpty()) {
                    SwingUtilities.invokeAndWait(() -> new CurseForgeProjectFileSelectorDialog(editor,
                        project.curse, target, file).setVisible(true));
                } else {
                    if (file.downloadUrl == null) {
                        publish(GetText.tr("Waiting for browser download..."));
                    }
                    Analytics.trackEvent(project.curse.getAnalyticsEventForAdded(file));
                    target.addFileFromCurseForge(project.curse, file, this);
                }
            } else {
                ModrinthVersion version = versions.versions.get(index);
                if (!ModrinthVersionSelectorDialog.missingDependencies(target, version).isEmpty()
                    || version.files.size() > 1) {
                    SwingUtilities.invokeAndWait(() -> new ModrinthVersionSelectorDialog(editor, versions.modrinth,
                        Collections.singletonList(version), target, null, project.type).setVisible(true));
                } else {
                    Analytics.trackEvent(versions.modrinth.getAnalyticsEventForAdded(version, project.type));
                    target.addFileFromModrinth(versions.modrinth, version, version.getPrimaryFile(), project.type, this);
                }
            }
            return project.installed(target) == null ? GetText.tr("Installation cancelled or failed. Try again.") : null;
        }

        private String replace(ModManagement target) throws Exception {
            DisableableMod replacement;
            String cancelled = GetText.tr("Installation cancelled or failed. Try again.");
            if (project.curse != null) {
                CurseForgeFile file = versions.files.get(index);
                if (!CurseForgeProjectFileSelectorDialog.missingDependencies(target, file).isEmpty()
                    && !confirm(() -> new CurseForgeProjectFileSelectorDialog(editor, project.curse, target, file)
                        .confirmReplacement())) {
                    return cancelled;
                }
                if (file.downloadUrl == null && !confirm(() -> {
                    Mod download = file.convertToMod(project.curse);
                    download.download = DownloadType.browser;
                    download.url = project.curse.getBrowserDownloadUrl(file);
                    BrowserDownloadDialog dialog = new BrowserDownloadDialog(editor,
                        Collections.singletonList(download), true);
                    return dialog.success && dialog.modsDownloaded.stream().anyMatch(m -> m.curseForgeFileId == file.id);
                })) {
                    return cancelled;
                }
                setTotalBytes(file.fileLength);
                replacement = target.reinstallModFromCurseForge(original, project.curse, file,
                    Network.createProgressClient(this));
            } else {
                ModrinthVersion version = versions.versions.get(index);
                if (!ModrinthVersionSelectorDialog.missingDependencies(target, version).isEmpty()
                    && !confirm(() -> new ModrinthVersionSelectorDialog(editor, versions.modrinth,
                        Collections.singletonList(version), target, null, project.type).confirmReplacement())) {
                    return cancelled;
                }
                if (version.getPrimaryFile().size != null) {
                    setTotalBytes(version.getPrimaryFile().size);
                }
                replacement = target.reinstallModFromModrinth(original, versions.modrinth, version,
                    Network.createProgressClient(this));
            }
            if (replacement == null) {
                return cancelled;
            }
            SwingUtilities.invokeAndWait(() -> {
                List<DisableableMod> mods = target.getMods();
                mods.set(mods.indexOf(original), replacement);
                target.save();
            });
            return null;
        }

        private boolean confirm(java.util.concurrent.Callable<Boolean> action) throws Exception {
            java.util.concurrent.FutureTask<Boolean> task = new java.util.concurrent.FutureTask<>(action);
            SwingUtilities.invokeAndWait(task);
            return task.get();
        }

        @Override
        public void setTotalBytes(long bytes) {
            total = bytes;
        }

        @Override
        public void addBytesToDownload(long bytes) {
            total += bytes;
        }

        @Override
        public void addDownloadedBytes(long bytes) {
            received += bytes;
            if (total > 0) {
                int percent = (int) Math.min(100, received * 100 / total);
                if (lastPercent != percent) {
                    lastPercent = percent;
                    publish(GetText.tr("Downloading {0}%", percent));
                }
            }
        }

        @Override
        protected void process(List<String> messages) {
            if (jobs.peek() == this) {
                owner.progress(project, messages.get(messages.size() - 1));
            }
        }

        @Override
        protected void done() {
            String error = null;
            try {
                error = get();
            } catch (InterruptedException | ExecutionException e) {
                LogManager.logStackTrace(e);
                error = GetText.tr("Installation failed. Try again.");
            }
            jobs.remove();
            owner.finished(project, error);
            if (active()) {
                if (editor.isCurrent(jobs.element().owner.target) && editor.canInstall()) {
                    jobs.element().execute();
                } else {
                    jobs.clear();
                }
            }
            editor.installStateChanged();
            if (!active()) {
                editor.refreshTableModels();
            }
        }
    }
}
