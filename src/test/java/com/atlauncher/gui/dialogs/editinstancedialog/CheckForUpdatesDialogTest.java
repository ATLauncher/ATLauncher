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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.awt.AWTEvent;
import java.awt.GraphicsEnvironment;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.WindowEvent;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.atlauncher.App;
import com.atlauncher.data.DisableableMod;
import com.atlauncher.data.ModManagement;
import com.atlauncher.data.Settings;
import com.atlauncher.data.curseforge.CurseForgeFile;
import com.atlauncher.data.curseforge.CurseForgeProject;
import com.atlauncher.gui.dialogs.BrowserDownloadDialog;
import com.atlauncher.themes.ATLauncherLaf;
import com.atlauncher.utils.Pair;

import io.github.asyncronous.toast.Toaster;

@Tag("ui")
class CheckForUpdatesDialogTest {
    @TempDir
    Path downloads;

    @Test
    void savesAutomaticInstallsBeforeOpeningTheBrowserStage() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());

        CurseForgeProject project = new CurseForgeProject();
        project.name = "Test project";
        project.categories = Collections.emptyList();
        CurseForgeFile manualFile = new CurseForgeFile();
        manualFile.id = 1;
        manualFile.fileName = downloads.getFileName() + "-browser-install.jar";
        CurseForgeFile automaticFile = new CurseForgeFile();
        automaticFile.id = 2;
        automaticFile.downloadUrl = "https://example.invalid/automatic.jar";

        DisableableMod automaticMod = new DisableableMod();
        DisableableMod automaticReplacement = new DisableableMod();
        DisableableMod manualMod = new DisableableMod();
        ModManagement instance = mock(ModManagement.class);
        CountDownLatch automaticStarted = new CountDownLatch(1);
        CountDownLatch releaseAutomatic = new CountDownLatch(1);
        when(instance.reinstallModFromCurseForge(eq(automaticMod), eq(project), eq(automaticFile), any()))
            .thenAnswer(invocation -> {
                automaticStarted.countDown();
                assertTrue(releaseAutomatic.await(10, TimeUnit.SECONDS));
                return automaticReplacement;
            });

        CompletableFuture<Map<DisableableMod, DisableableMod>> saved = new CompletableFuture<>();
        CompletableFuture<BrowserDownloadDialog> browser = new CompletableFuture<>();
        AWTEventListener listener = event -> {
            if (event.getID() == WindowEvent.WINDOW_OPENED && event.getSource() instanceof BrowserDownloadDialog) {
                if (saved.isDone()) {
                    browser.complete((BrowserDownloadDialog) event.getSource());
                } else {
                    browser.completeExceptionally(new AssertionError("Browser stage began before automatic results were saved"));
                    ((BrowserDownloadDialog) event.getSource()).dispose();
                }
            }
        };

        Toaster originalToaster = App.TOASTER;
        Settings originalSettings = App.settings;
        ATLauncherLaf originalTheme = App.THEME;
        boolean originalDisableAnalytics = App.disableAnalytics;
        JFrame owner = onEdt(JFrame::new);
        Toolkit.getDefaultToolkit().addAWTEventListener(listener, AWTEvent.WINDOW_EVENT_MASK);
        try {
            App.TOASTER = mock(Toaster.class);
            App.settings = new Settings();
            App.settings.customDownloadsPath = downloads.toString();
            App.THEME = new ATLauncherLaf();
            App.disableAnalytics = true;

            CheckForUpdatesDialog dialog = onEdt(() -> new CheckForUpdatesDialog(owner, instance,
                Collections.emptyList(), true, updated -> saved.complete(new HashMap<>(updated))));
            SwingUtilities.invokeLater(() -> dialog.setVisible(true));
            onEdt(() -> {
                dialog.installMods(Arrays.asList(
                    new Pair<>(manualMod, new Pair<Object, Object>(project, manualFile)),
                    new Pair<>(automaticMod, new Pair<Object, Object>(project, automaticFile))));
                return null;
            });

            assertTrue(automaticStarted.await(10, TimeUnit.SECONDS));
            assertFalse(browser.isDone());
            releaseAutomatic.countDown();

            BrowserDownloadDialog browserDialog = browser.get(10, TimeUnit.SECONDS);
            assertEquals(Collections.singletonMap(automaticMod, automaticReplacement),
                saved.get(10, TimeUnit.SECONDS));
            onEdt(() -> {
                browserDialog.dispatchEvent(new WindowEvent(browserDialog, WindowEvent.WINDOW_CLOSING));
                return null;
            });
            assertFalse(onEdt(dialog::isShowing));
            verify(App.TOASTER).pop(any(String.class));
            verify(instance, never()).reinstallModFromCurseForge(eq(manualMod), eq(project), eq(manualFile), any());
        } finally {
            releaseAutomatic.countDown();
            Toolkit.getDefaultToolkit().removeAWTEventListener(listener);
            onEdt(() -> {
                owner.dispose();
                return null;
            });
            App.TOASTER = originalToaster;
            App.settings = originalSettings;
            App.THEME = originalTheme;
            App.disableAnalytics = originalDisableAnalytics;
        }
    }

    private static <T> T onEdt(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        SwingUtilities.invokeLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
}
