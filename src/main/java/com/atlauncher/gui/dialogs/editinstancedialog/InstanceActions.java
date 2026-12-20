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

import java.awt.Window;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import javax.swing.JFileChooser;

import org.mini2Dx.gettext.GetText;

import com.atlauncher.App;
import com.atlauncher.builders.HTMLBuilder;
import com.atlauncher.data.Instance;
import com.atlauncher.evnt.manager.MinecraftLaunchManager;
import com.atlauncher.managers.AccountManager;
import com.atlauncher.managers.DialogManager;
import com.atlauncher.managers.InstanceManager;
import com.atlauncher.network.Analytics;
import com.atlauncher.network.analytics.AnalyticsEvent;
import com.atlauncher.utils.OS;

/** Shared entry points for the instance card and editor. Called on the Swing EDT. */
public final class InstanceActions {
    // Document-modal dialogs run nested event loops, so another window can re-enter here.
    private static final Set<UUID> busy = new HashSet<>();

    private InstanceActions() {
    }

    static boolean isBusy(Instance instance) {
        return busy.contains(instance.getUUID());
    }

    public static void run(Instance instance, Runnable action) {
        if (!InstanceManager.getInstances().contains(instance)) {
            App.TOASTER.pop(GetText.tr("This instance has changed. Please try again."));
            return;
        }
        UUID id = instance.getUUID();
        EditDialog editor = EditDialog.find(instance);
        if (MinecraftLaunchManager.isActive(id) || isBusy(instance)
            || (editor != null && (editor.hasOpenDialog() || editor.installs.active()))) {
            App.TOASTER.pop(GetText.tr("This instance is in use or has changed. Please try again later."));
            return;
        }

        busy.add(id);
        try {
            if (editor != null) {
                editor.cancelPendingScans();
                editor.saveNotes();
                editor.setEnabled(false);
            }
            action.run();
        } finally {
            busy.remove(id);
            if (editor != null && editor.isDisplayable()) {
                editor.setEnabled(true);
                editor.refreshInstance();
                editor.loadSelectedSection();
                editor.preloadContent();
            }
        }
    }

    public static void play(Instance instance, boolean offline, boolean hasUpdate, Window parent) {
        if (!MinecraftLaunchManager.isGameRunning() && !App.launcher.minecraftLaunched) {
            run(instance, () -> launch(instance, offline, hasUpdate, parent));
        }
    }

    public static void update(Instance instance, Window parent) {
        run(instance, () -> updateChecked(instance, parent));
    }

    private static void updateChecked(Instance instance, Window parent) {
        if (AccountManager.getSelectedAccount() == null) {
            DialogManager.okDialog().setParent(parent).setTitle(GetText.tr("No Account Selected"))
                .setContent(GetText.tr("Cannot update pack as you have no account selected."))
                .setType(DialogManager.ERROR).show();
            return;
        }
        Analytics.trackEvent(AnalyticsEvent.forInstanceEvent("instance_update", instance));
        instance.update(parent);
    }

    public static void openResources(Instance instance) {
        DialogManager.okDialog().setTitle(GetText.tr("Reminder"))
            .setContent(GetText.tr("You may not distribute ANY resources."))
            .setType(DialogManager.WARNING).show();
        OS.openFileExplorer(instance.getMinecraftJarLibraryPath());
    }

    public static void createSupportPack(Instance instance, Window parent) {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle(GetText.tr("Choose location to save support pack"));
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setAcceptAllFileFilterUsed(false);

        if (chooser.showSaveDialog(parent) == JFileChooser.APPROVE_OPTION) {
            Path finalPath = instance.createSupportPack(chooser.getSelectedFile().toPath());
            if (finalPath != null) {
                App.TOASTER.pop(GetText.tr("Support pack created"));
                OS.openFileExplorer(finalPath);
            }
        }
    }

    private static void launch(Instance instance, boolean offline, boolean hasUpdate, Window parent) {
        if (!instance.launcher.isPlayable) {
            DialogManager.okDialog().setParent(parent).setTitle(GetText.tr("Instance Corrupt"))
                .setContent(GetText
                    .tr("Cannot play instance as it's corrupted. Please reinstall, update or delete it."))
                .setType(DialogManager.ERROR).show();
            return;
        }

        if (!App.settings.ignoreJavaOnInstanceLaunch && instance.shouldShowWrongJavaWarning()) {
            DialogManager.okDialog().setParent(parent).setTitle(GetText.tr("Cannot launch instance due to your Java version"))
                .setContent(new HTMLBuilder().center().text(GetText.tr(
                    "There was an issue launching this instance.<br/><br/>This version of the pack requires a Java version which you are not using.<br/><br/>Please install that version of Java and try again.<br/><br/>Java version needed: {0}",
                    instance.launcher.java.getVersionString())).build())
                .setType(DialogManager.ERROR).show();
            return;
        }

        if (hasUpdate && !instance.hasLatestUpdateBeenIgnored()) {
            int ret = DialogManager.yesNoDialog().setParent(parent).setTitle(GetText.tr("Update Available"))
                .setContent(new HTMLBuilder().center()
                    .text(GetText.tr(
                        "An update is available for this instance.<br/><br/>Do you want to update now?"))
                    .build())
                .addOption(GetText.tr("Ignore This Update"))
                .addOption(GetText.tr("Don't Remind Me Again")).setType(DialogManager.INFO)
                .show();

            if (ret == 0) {
                updateChecked(instance, parent);
                return;
            }
            if (ret == 2) {
                instance.ignoreUpdate();
            } else if (ret == 3) {
                instance.ignoreAllUpdates();
            }
        }
        if (!MinecraftLaunchManager.isGameRunning() && !App.launcher.minecraftLaunched && instance.launch(offline)) {
            App.launcher.setMinecraftLaunched(true);
        }
    }
}
