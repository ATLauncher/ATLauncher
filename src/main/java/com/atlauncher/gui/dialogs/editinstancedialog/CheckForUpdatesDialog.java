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

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.MatteBorder;

import org.mini2Dx.gettext.GetText;

import com.atlauncher.App;
import com.atlauncher.Network;
import com.atlauncher.builders.HTMLBuilder;
import com.atlauncher.data.DisableableMod;
import com.atlauncher.data.ModManagement;
import com.atlauncher.data.ModPlatform;
import com.atlauncher.data.curseforge.CurseForgeFile;
import com.atlauncher.data.curseforge.CurseForgeProject;
import com.atlauncher.data.modrinth.ModrinthProject;
import com.atlauncher.data.modrinth.ModrinthVersion;
import com.atlauncher.data.json.DownloadType;
import com.atlauncher.data.json.Mod;
import com.atlauncher.gui.card.ModUpdatesChooserCard;
import com.atlauncher.gui.components.JLabelWithHover;
import com.atlauncher.gui.dialogs.BrowserDownloadDialog;
import com.atlauncher.gui.layouts.WrapLayout;
import com.atlauncher.gui.panels.CenteredTextPanel;
import com.atlauncher.gui.panels.LoadingPanel;
import com.atlauncher.managers.LogManager;
import com.atlauncher.network.Analytics;
import com.atlauncher.utils.ComboItem;
import com.atlauncher.utils.Pair;
import com.atlauncher.utils.Utils;

import io.github.asyncronous.toast.Toaster;
import okhttp3.OkHttpClient;

public class CheckForUpdatesDialog extends JDialog {
    private final ModManagement instanceOrServer;
    private final List<DisableableMod> mods;
    private final List<ModUpdatesChooserCard> modUpdateCards = new ArrayList<>();
    private final Map<DisableableMod, DisableableMod> updatedMods = Collections.synchronizedMap(new HashMap<>());

    private boolean checking = false;
    private boolean installing = false;
    private int installedCount = 0;
    private volatile boolean installCancelled = false;
    private final boolean reinstalling;
    private final ModUpdatesComplete modUpdatesCompleteRunnable;

    private final JPanel mainPanel = new JPanel(new BorderLayout());
    private final JComboBox<ComboItem<ModPlatform>> platformComboBox = new JComboBox<>();
    private ExecutorService executorService;
    private final JButton updateButton = new JButton();
    private JButton closeButton = new JButton(GetText.tr("Close"));
    private int modsToUpdate = 0;

    public CheckForUpdatesDialog(Window parent, ModManagement instanceOrServer, List<DisableableMod> mods,
        boolean reinstalling,
        ModUpdatesComplete modUpdatesCompleteRunnable) {
        super(parent);

        this.instanceOrServer = instanceOrServer;
        this.mods = mods;
        this.reinstalling = reinstalling;
        this.modUpdatesCompleteRunnable = modUpdatesCompleteRunnable;

        Analytics.sendScreenView("Check For Updates Dialog");

        setModal(true);
        setLayout(new BorderLayout());
        setResizable(true);
        setTitle(GetText.tr("Checking For Updates"));
        setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent arg0) {
                close();
            }
        });

        setMinimumSize(new Dimension(330, 350));
        setSize(new Dimension(950, 650));

        setupComponents();

        checkForUpdates();

        setLocationRelativeTo(parent);
    }

    private void close() {
        if (installing) {
            installCancelled = true;
            closeButton.setEnabled(false);
            executorService.shutdownNow();
            return;
        }

        if (executorService != null && !executorService.isShutdown()) {
            executorService.shutdownNow();
        }

        dispose();
    }

    private void setupComponents() {
        JPanel topPanel = new JPanel();
        topPanel.setBorder(new CompoundBorder(
            new MatteBorder(0, 0, 1, 0, UIManager.getColor("Separator.foreground")),
            new EmptyBorder(5, 5, 5, 5)));
        topPanel.setLayout(new BoxLayout(topPanel, BoxLayout.X_AXIS));

        JLabelWithHover platformLabel = new JLabelWithHover(GetText.tr("Platform") + ":",
            Utils.getIconImage(App.THEME.getIconPath("question")),
            new HTMLBuilder().text(GetText.tr(
                    "The mod platform to use when querying versions for a mod.<br/>The preferred platform when searching all platforms can be set in the launchers Mods settings tab."))
                .center().build());

        platformComboBox.addItem(
            new ComboItem<ModPlatform>(null, GetText.tr("All ({0} Preferred)", App.settings.defaultModPlatform)));
        platformComboBox.addItem(new ComboItem<ModPlatform>(ModPlatform.CURSEFORGE, "CurseForge"));
        platformComboBox.addItem(new ComboItem<ModPlatform>(ModPlatform.MODRINTH, "Modrinth"));
        platformComboBox.setMaximumSize(new Dimension(platformComboBox.getPreferredSize().width, 23));

        platformComboBox.addActionListener(e -> {
            checkForUpdates();
        });

        topPanel.add(Box.createHorizontalGlue());
        topPanel.add(platformLabel);
        topPanel.add(Box.createHorizontalStrut(10));
        topPanel.add(platformComboBox);

        add(topPanel, BorderLayout.NORTH);

        JPanel bottomPanel = new JPanel();
        bottomPanel.setBorder(new CompoundBorder(
            new MatteBorder(1, 0, 0, 0, UIManager.getColor("Separator.foreground")),
            new EmptyBorder(5, 5, 5, 5)));
        bottomPanel.setLayout(new BoxLayout(bottomPanel, BoxLayout.X_AXIS));

        bottomPanel.add(Box.createHorizontalGlue());

        closeButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                close();
            }
        });
        bottomPanel.add(closeButton);

        bottomPanel.add(Box.createHorizontalStrut(20));

        updateButton.setText(reinstalling ? GetText.tr("Reinstall") : GetText.tr("Update"));
        updateButton.setEnabled(false);
        updateButton.addActionListener(e -> installSelectedMods());
        bottomPanel.add(updateButton);
        bottomPanel.add(Box.createHorizontalGlue());

        add(bottomPanel, BorderLayout.SOUTH);

        add(mainPanel, BorderLayout.CENTER);
    }

    private void installSelectedMods() {
        List<Pair<DisableableMod, Pair<Object, Object>>> selected = modUpdateCards.stream()
            .filter(ModUpdatesChooserCard::isUpdating)
            .filter(this::isVersionChanging)
            .map(card -> new Pair<>(card.mod, new Pair<>(card.getModProject(), card.getVersionUpdatingTo())))
            .collect(Collectors.toList());
        installMods(selected);
    }

    void installMods(List<Pair<DisableableMod, Pair<Object, Object>>> selected) {
        if (selected.isEmpty() || installing) {
            return;
        }

        List<Pair<DisableableMod, Pair<Object, Object>>> automatic = new ArrayList<>();
        List<Pair<DisableableMod, Pair<Object, Object>>> manual = new ArrayList<>();
        for (Pair<DisableableMod, Pair<Object, Object>> mod : selected) {
            if (mod.right().right() instanceof CurseForgeFile
                && ((CurseForgeFile) mod.right().right()).downloadUrl == null) {
                manual.add(mod);
            } else {
                automatic.add(mod);
            }
        }

        installing = true;
        platformComboBox.setEnabled(false);
        updateButton.setEnabled(false);
        closeButton.setText(GetText.tr("Cancel"));

        String text = automatic.size() == 1 ? GetText.tr("Downloading 1 Mod")
            : GetText.tr("Downloading {0} Mods", automatic.size());
        LoadingPanel loadingPanel = new LoadingPanel(text);
        long totalBytes = automatic.stream().mapToLong(mod -> {
            Object version = mod.right().right();
            if (version instanceof CurseForgeFile) {
                return ((CurseForgeFile) version).fileLength;
            }
            Long size = ((ModrinthVersion) version).getPrimaryFile().size;
            return size == null ? 0 : size;
        }).sum();
        loadingPanel.setTotalBytes(totalBytes);
        addLoadingPanel(loadingPanel, text);
        OkHttpClient progressClient = Network.createProgressClient(loadingPanel);

        ExecutorService downloads = Executors.newFixedThreadPool(10);
        executorService = downloads;
        automatic.forEach(mod -> downloads.execute(() -> installMod(mod, progressClient)));
        downloads.shutdown();
        new Thread(() -> {
            try {
                while (!downloads.awaitTermination(1, TimeUnit.MINUTES)) {
                    // The browser stage must wait for every automatic download.
                }
            } catch (InterruptedException e) {
                downloads.shutdownNow();
                Thread.currentThread().interrupt();
                installCancelled = true;
            }
            SwingUtilities.invokeLater(() -> {
                try {
                    installBrowserDownloads(manual, progressClient);
                } catch (RuntimeException e) {
                    LogManager.logStackTrace("Failed to prepare browser downloads", e);
                    if (installing) {
                        finishInstallation();
                    }
                }
            });
        }, "Mod downloads").start();
    }

    private boolean isVersionChanging(ModUpdatesChooserCard card) {
        if (reinstalling) {
            return true;
        }
        if (card.isCurseForgeMod()) {
            return ((CurseForgeFile) card.getCurrentVersion()).id
                != ((CurseForgeFile) card.getVersionUpdatingTo()).id;
        }
        return !((ModrinthVersion) card.getCurrentVersion()).id
            .equals(((ModrinthVersion) card.getVersionUpdatingTo()).id);
    }

    private void installBrowserDownloads(List<Pair<DisableableMod, Pair<Object, Object>>> manual,
        OkHttpClient progressClient) {
        if (installCancelled || manual.isEmpty()) {
            finishInstallation();
            return;
        }

        // Commit the automatic results before the user can stop the browser stage.
        saveInstalledMods();
        Map<Integer, Mod> browserDownloads = new LinkedHashMap<>();
        for (Pair<DisableableMod, Pair<Object, Object>> mod : manual) {
            CurseForgeProject project = (CurseForgeProject) mod.right().left();
            CurseForgeFile file = (CurseForgeFile) mod.right().right();
            browserDownloads.computeIfAbsent(file.id, id -> {
                Mod browserDownload = file.convertToMod(project);
                browserDownload.download = DownloadType.browser;
                browserDownload.url = project.getBrowserDownloadUrl(file);
                return browserDownload;
            });
        }

        addLoadingPanel(GetText.tr("Downloading Browser Mods"));
        BrowserDownloadDialog dialog = new BrowserDownloadDialog(this, new ArrayList<>(browserDownloads.values()), true);
        if (!dialog.success) {
            finishInstallation();
            return;
        }

        Set<Integer> downloadedFiles = dialog.modsDownloaded.stream().map(mod -> mod.curseForgeFileId)
            .collect(Collectors.toSet());

        // Install each verified file, even if the user skipped the remaining downloads.
        addLoadingPanel(GetText.tr("Installing Mods"));
        new Thread(() -> {
            try {
                for (Pair<DisableableMod, Pair<Object, Object>> mod : manual) {
                    if (installCancelled) {
                        break;
                    }
                    CurseForgeFile file = (CurseForgeFile) mod.right().right();
                    if (downloadedFiles.contains(file.id)) {
                        installMod(mod, progressClient);
                    }
                }
            } finally {
                SwingUtilities.invokeLater(this::finishInstallation);
            }
        }, "Browser mod installation").start();
    }

    private void installMod(Pair<DisableableMod, Pair<Object, Object>> mod, OkHttpClient progressClient) {
        if (installCancelled) {
            return;
        }
        try {
            Object project = mod.right().left();
            Object version = mod.right().right();
            DisableableMod replacement = project instanceof CurseForgeProject
                ? instanceOrServer.reinstallModFromCurseForge(mod.left(), (CurseForgeProject) project,
                    (CurseForgeFile) version, progressClient)
                : instanceOrServer.reinstallModFromModrinth(mod.left(), (ModrinthProject) project,
                    (ModrinthVersion) version, progressClient);
            if (replacement != null) {
                updatedMods.put(mod.left(), replacement);
            }
        } catch (RuntimeException e) {
            LogManager.logStackTrace("Failed to install " + mod.left().getName(), e);
        }
    }

    private void saveInstalledMods() {
        if (!updatedMods.isEmpty()) {
            modUpdatesCompleteRunnable.modsInstalled(updatedMods);
            installedCount += updatedMods.size();
            updatedMods.clear();
        }
    }

    private void finishInstallation() {
        try {
            saveInstalledMods();
            if (installedCount > 0) {
                String text = reinstalling
                    ? GetText.tr("{0} Mods Have Been Reinstalled", installedCount)
                    : GetText.tr("{0} Mods Have Been Updated", installedCount);
                Toaster.instance().pop(text);
            }
        } finally {
            installing = false;
            close();
        }
    }

    private void addLoadingPanel(String text) {
        addLoadingPanel(new LoadingPanel(text), text);
    }

    private void addLoadingPanel(LoadingPanel loadingPanel, String text) {
        mainPanel.removeAll();
        mainPanel.revalidate();
        mainPanel.repaint();
        mainPanel.add(loadingPanel, BorderLayout.CENTER);

        setTitle(text);

        revalidate();
        repaint();
    }

    private void checkForUpdates() {
        if (!checking) {
            new Thread(() -> {
                checking = true;
                modUpdateCards.clear();

                SwingUtilities.invokeLater(() -> {
                    platformComboBox.setEnabled(false);
                    updateButton.setEnabled(false);
                    closeButton.setText(GetText.tr("Cancel"));
                    addLoadingPanel(
                        reinstalling ? GetText.tr("Fetching Versions") : GetText.tr("Checking For Updates"));
                });

                ModPlatform platform = ((ComboItem<ModPlatform>) platformComboBox.getSelectedItem()).getValue();

                Map<DisableableMod, Pair<Object, Object>> modUpdates = Collections.synchronizedMap(new HashMap<>());

                List<DisableableMod> modsCheckedForUpdates = new ArrayList<>();

                executorService = Executors.newFixedThreadPool(10);

                if (platform == ModPlatform.MODRINTH
                    || (platform == null && App.settings.defaultModPlatform == ModPlatform.MODRINTH)) {
                    checkForUpdatesOnModrinth(mods, modUpdates, modsCheckedForUpdates);
                }

                if (platform == ModPlatform.CURSEFORGE
                    || (platform == null && App.settings.defaultModPlatform == ModPlatform.CURSEFORGE)) {
                    checkForUpdatesOnCurseForge(mods, modUpdates, modsCheckedForUpdates);
                }

                // download the mods from the specific platform
                executorService.shutdown();

                try {
                    if (!executorService.awaitTermination(60, TimeUnit.SECONDS)) {
                        executorService.shutdownNow();
                    }
                } catch (InterruptedException ex) {
                    executorService.shutdownNow();
                    Thread.currentThread().interrupt();
                }

                // if the platform is set to null then we need to fill in the blanks with the users non default mod
                // platform
                if (platform == null) {
                    executorService = Executors.newFixedThreadPool(10);

                    List<DisableableMod> modsToCheck = mods.stream().filter(m -> !modsCheckedForUpdates.contains(m))
                        .collect(Collectors.toList());

                    if (App.settings.defaultModPlatform == ModPlatform.CURSEFORGE) {
                        checkForUpdatesOnModrinth(modsToCheck, modUpdates, modsCheckedForUpdates);
                    }

                    if (App.settings.defaultModPlatform == ModPlatform.MODRINTH) {
                        checkForUpdatesOnCurseForge(modsToCheck, modUpdates, modsCheckedForUpdates);
                    }

                    executorService.shutdown();

                    try {
                        if (!executorService.awaitTermination(60, TimeUnit.SECONDS)) {
                            executorService.shutdownNow();
                        }
                    } catch (InterruptedException ex) {
                        executorService.shutdownNow();
                        Thread.currentThread().interrupt();
                    }
                }

                // load in mods panel
                SwingUtilities.invokeLater(() -> {
                    if (modUpdates.size() == 0) {
                        String text = reinstalling ? GetText.tr("No Versions Found") : GetText.tr("No Updates Found");
                        mainPanel.removeAll();
                        mainPanel.revalidate();
                        mainPanel.repaint();
                        mainPanel.add(new CenteredTextPanel(text), BorderLayout.CENTER);
                        setTitle(text);
                    } else {
                        JPanel modsPanel = new JPanel(new WrapLayout());
                        for (Map.Entry<DisableableMod, Pair<Object, Object>> entry : modUpdates.entrySet()) {
                            modUpdateCards
                                .add(new ModUpdatesChooserCard(this, instanceOrServer, entry.getKey(), entry.getValue(),
                                    reinstalling, (boolean checked) -> {
                                    if (checked) {
                                        modsToUpdate += 1;
                                    } else {
                                        modsToUpdate -= 1;
                                    }

                                    SwingUtilities.invokeLater(() -> {
                                        updateButton.setEnabled(modsToUpdate != 0);
                                        updateButton.setToolTipText(modsToUpdate != 0 ? null
                                            : GetText.tr("No Mods Selected"));
                                    });
                                }));
                        }

                        for (ModUpdatesChooserCard modUpdateCard : modUpdateCards) {
                            modsPanel.add(modUpdateCard);
                        }

                        JScrollPane modsScrollPane = new JScrollPane(modsPanel,
                            JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
                            JScrollPane.HORIZONTAL_SCROLLBAR_NEVER) {
                            {
                                this.getVerticalScrollBar().setUnitIncrement(8);
                            }
                        };

                        modsToUpdate = modUpdates.size();

                        mainPanel.removeAll();
                        mainPanel.revalidate();
                        mainPanel.repaint();
                        mainPanel.add(modsScrollPane, BorderLayout.CENTER);
                        setTitle(GetText.tr("Select Versions For {0} Mods", modUpdates.size()));
                    }

                    platformComboBox.setEnabled(true);
                    updateButton.setEnabled(modUpdates.size() != 0);
                    updateButton.setToolTipText(modUpdates.size() != 0 ? null
                        : GetText.tr("No Mods Selected"));
                    closeButton.setText(GetText.tr("Close"));
                });
                checking = false;
            }).start();
        }
    }

    private void checkForUpdatesOnModrinth(List<DisableableMod> mods,
        Map<DisableableMod, Pair<Object, Object>> modUpdates,
        List<DisableableMod> modsCheckedForUpdates) {
        new ModMetadataLookup(instanceOrServer, mods).findOnModrinth().forEach((mod, match) -> {
            modsCheckedForUpdates.add(mod);
            executorService.execute(() -> {
                mod.modrinthVersion = match.right();
                Pair<Boolean, Pair<Object, Object>> update =
                    mod.checkForUpdateOnModrinth(instanceOrServer, match.left(), reinstalling);
                if (update.left()) {
                    modUpdates.put(mod, update.right());
                }
            });
        });
    }

    private void checkForUpdatesOnCurseForge(List<DisableableMod> mods,
        Map<DisableableMod, Pair<Object, Object>> modUpdates,
        List<DisableableMod> modsCheckedForUpdates) {
        new ModMetadataLookup(instanceOrServer, mods).findOnCurseForge().forEach((mod, match) -> {
            modsCheckedForUpdates.add(mod);
            executorService.execute(() -> {
                mod.curseForgeProjectId = match.left().id;
                mod.curseForgeFileId = match.right().id;
                mod.curseForgeFile = match.right();
                Pair<Boolean, Pair<Object, Object>> update =
                    mod.checkforUpdateOnCurseForge(instanceOrServer, match.left(), reinstalling);
                if (update.left()) {
                    modUpdates.put(mod, update.right());
                }
            });
        });
    }
}
