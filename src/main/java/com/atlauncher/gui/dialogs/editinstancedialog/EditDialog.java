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
import java.awt.Component;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.Window;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.border.EmptyBorder;

import org.mini2Dx.gettext.GetText;

import com.atlauncher.App;
import com.atlauncher.builders.HTMLBuilder;
import com.atlauncher.data.AbstractAccount;
import com.atlauncher.data.Instance;
import com.atlauncher.data.ModManagement;
import com.atlauncher.evnt.listener.MinecraftLaunchListener;
import com.atlauncher.evnt.manager.MinecraftLaunchManager;
import com.atlauncher.managers.DialogManager;
import com.atlauncher.managers.InstanceManager;
import com.atlauncher.managers.ServerManager;
import com.atlauncher.network.Analytics;
import com.atlauncher.network.analytics.AnalyticsEvent;
import com.atlauncher.utils.Utils;
import com.atlauncher.viewmodel.impl.EditInstanceViewModel;
import com.gitlab.doomsdayrs.lib.rxswing.schedulers.SwingSchedulers;

import io.reactivex.rxjava3.disposables.CompositeDisposable;

public class EditDialog extends JFrame implements MinecraftLaunchListener {
    final ContentInstallQueue installs = new ContentInstallQueue(this);
    private final JLabel installStatus = new JLabel();
    private ModManagement instanceOrServer;
    private final UUID id;
    private final CompositeDisposable subscriptions = new CompositeDisposable();
    private final EditInstanceViewModel model;
    private boolean hasUpdate;

    private final JTabbedPane tabbedPane = new JTabbedPane(JTabbedPane.LEFT);

    private DisableableModsSection modsSection;
    private DisableableModsSection dataPacksSection;
    private ResourcePacksSection resourcePacksSection;
    private ShaderPacksSection shaderPacksSection;
    private NotesSection notesSection;

    private final JButton endProcessButton = new JButton(GetText.tr("End Process"));
    private final JButton playOfflineButton = new JButton(GetText.tr("Play Offline"));
    private final JButton playButton = new JButton(GetText.tr("Play"));

    static EditDialog find(ModManagement target) {
        for (Window window : Window.getWindows()) {
            if (window instanceof EditDialog && window.isDisplayable()) {
                EditDialog editor = (EditDialog) window;
                if (target instanceof Instance ? ((Instance) target).getUUID().equals(editor.id)
                    : editor.id == null && target.getRoot().equals(editor.instanceOrServer.getRoot())) {
                    return editor;
                }
            }
        }
        return null;
    }

    boolean hasOpenDialog() {
        for (Window window : getOwnedWindows()) {
            if (window instanceof Dialog && ((Dialog) window).isModal() && window.isShowing()) {
                window.toFront();
                return true;
            }
        }
        return false;
    }

    public static void open(ModManagement target, Class<? extends SectionPanel> section) {
        if (target instanceof Instance && !InstanceManager.getInstances().contains(target)) {
            return;
        }
        EditDialog existing = find(target);
        if (existing != null) {
            if ((existing.getExtendedState() & ICONIFIED) != 0) {
                existing.setExtendedState(existing.getExtendedState() & ~ICONIFIED);
            }
            existing.toFront();
            if (section != null) {
                existing.selectSection(section);
            }
        } else if (!(target instanceof Instance) || !InstanceActions.isBusy((Instance) target)) {
            new EditDialog(target, section);
        }
    }

    private EditDialog(ModManagement instanceOrServer, Class<? extends SectionPanel> selectedSection) {
        super(GetText.tr("Editing {0} {1}", instanceOrServer instanceof Instance ? "Instance" : "Server",
            instanceOrServer.getName()));

        this.instanceOrServer = instanceOrServer;
        id = instanceOrServer instanceof Instance ? ((Instance) instanceOrServer).getUUID() : null;

        model = id == null ? null : new EditInstanceViewModel((Instance) instanceOrServer);
        setIconImage(Utils.getImage("/assets/image/icon.png"));
        setLayout(new BorderLayout());
        setResizable(true);
        setMinimumSize(new Dimension(950, 600));
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent arg0) {
                close();
            }
        });

        setupTabbedPane(selectedSection);
        tabbedPane.addChangeListener(e -> {
            loadSelectedSection();
            trackSectionView();
        });
        add(tabbedPane, BorderLayout.CENTER);
        if (id != null) {
            setupBottomPanel();
            subscriptions.add(model.getInstance().observeOn(SwingSchedulers.edt())
                .subscribe(value -> refreshInstance(value.orElse(null))));
            subscriptions.add(model.getHasUpdate().observeOn(SwingSchedulers.edt()).subscribe(available -> {
                hasUpdate = available;
                updateUIState();
            }));
        } else {
            add(installStatus, BorderLayout.SOUTH);
            subscriptions.add(ServerManager.getServersObservable()
                .map(servers -> servers.stream().filter(server -> server.getRoot().equals(instanceOrServer.getRoot()))
                    .findFirst())
                .observeOn(SwingSchedulers.edt()).subscribe(server -> {
                    if (!server.isPresent()) {
                        dispose();
                    } else if (server.get() != this.instanceOrServer) {
                        rebuild(server.get());
                    }
                }));
        }
        updateUIState();
        setLocationRelativeTo(App.launcher.getParent());
        MinecraftLaunchManager.addListener(this);
        setVisible(true);
        loadSelectedSection();
        preloadContent();
        trackSectionView();
    }

    private void setupTabbedPane(Class<? extends SectionPanel> selectedSection) {
        modsSection = instanceOrServer.supportsPlugins()
            ? new DisableableModsSection(this, instanceOrServer,
                Collections.singletonList(instanceOrServer.getRoot().resolve("plugins")),
                Collections.singletonList(com.atlauncher.data.Type.plugins), true)
            : new ModsSection(this, instanceOrServer);
        dataPacksSection = new DisableableModsSection(this, instanceOrServer,
            Collections.singletonList(instanceOrServer.getRoot().resolve("datapacks")),
            Collections.singletonList(com.atlauncher.data.Type.datapack), false);
        resourcePacksSection = instanceOrServer instanceof Instance
            ? new ResourcePacksSection(this, instanceOrServer) : null;
        shaderPacksSection = instanceOrServer instanceof Instance
            ? new ShaderPacksSection(this, instanceOrServer) : null;
        notesSection = new NotesSection(this, this.instanceOrServer);

        tabbedPane.setFont(App.THEME.getNormalFont().deriveFont(14.0F));
        Map<SectionPanel, String> contentTabs = new LinkedHashMap<>();
        contentTabs.put(modsSection, instanceOrServer.supportsPlugins() ? GetText.tr("Plugins") : GetText.tr("Mods"));
        contentTabs.put(dataPacksSection, GetText.tr("Data Packs"));
        if (instanceOrServer instanceof Instance) {
            contentTabs.put(resourcePacksSection, GetText.tr("Resource Packs"));
            contentTabs.put(shaderPacksSection, GetText.tr("Shader Packs"));
        }

        tabbedPane.addTab(GetText.tr("Information"), new InformationSection(this, instanceOrServer, contentTabs));
        contentTabs.forEach((section, title) -> tabbedPane.addTab(title, section));
        tabbedPane.addTab(GetText.tr("Logs"), new LogsSection(this, instanceOrServer));
        tabbedPane.addTab(GetText.tr("Notes"), notesSection);
        if (instanceOrServer instanceof Instance) {
            if (((Instance) instanceOrServer).canBeExported()) {
                tabbedPane.addTab(GetText.tr("Export"), new ExportSection(this, instanceOrServer));
            }
            tabbedPane.addTab(GetText.tr("Settings"), new SettingsSection(this, instanceOrServer));
        }
        for (int i = 0; i < tabbedPane.getTabCount(); i++) {
            JLabel titleLabel = new JLabel(tabbedPane.getTitleAt(i));
            titleLabel.setFont(App.THEME.getBoldFont().deriveFont(14f));
            titleLabel.setBorder(BorderFactory.createEmptyBorder(10, 0, 10, 0));
            tabbedPane.setTabComponentAt(i, titleLabel);
        }

        tabbedPane.setOpaque(true);
        if (selectedSection != null) {
            selectSection(selectedSection);
        }

        tabbedPane.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, UIManager.getColor("Component.borderColor")));
    }

    boolean isCurrent(ModManagement target) {
        return target == instanceOrServer && (id == null ? ServerManager.getServers().contains(target)
            : model.latest() == target);
    }

    void saveNotes() {
        notesSection.saveIfChanged();
    }

    public static boolean isInstallingContent(ModManagement target) {
        EditDialog editor = find(target);
        return editor != null && editor.installs.active();
    }

    boolean canInstall() {
        return isDisplayable() && isEnabled() && (id == null || (!MinecraftLaunchManager.isActive(id)
            && !InstanceActions.isBusy((Instance) instanceOrServer)));
    }

    void installStateChanged() {
        installStatus.putClientProperty("html.disable", true);
        installStatus.setText(installs.status());
        installStatus.setToolTipText(installs.status());
        updateUIState();
    }

    private void close() {
        if (installs.active()) {
            App.TOASTER.pop(GetText.tr("Please wait for the installation queue to finish."));
            return;
        }
        saveNotes();
        dispose();
    }

    void refreshInstance() {
        refreshInstance(model.latest());
    }

    private void refreshInstance(Instance replacement) {
        if (InstanceActions.isBusy((Instance) instanceOrServer) || replacement != model.latest()) {
            return;
        }
        if (replacement == null) {
            dispose();
            return;
        }
        if (!model.needsRebuild(replacement)) {
            updateUIState();
            return;
        }
        boolean changed = model.bind(replacement);
        rebuild(replacement);
        if (changed) {
            modsSection.whenLoaded(() -> promptReinstall(replacement));
        }
    }

    private void rebuild(ModManagement replacement) {
        Component selected = tabbedPane.getSelectedComponent();
        NotesSection draft = notesSection;
        instanceOrServer = replacement;
        setTitle(GetText.tr("Editing {0} {1}", id == null ? "Server" : "Instance", replacement.getName()));
        tabbedPane.removeAll();
        setupTabbedPane(null);
        notesSection.restoreDraft(draft);
        if (selected instanceof SectionPanel) {
            selectSection(selected.getClass().asSubclass(SectionPanel.class));
        }
        updateUIState();
        revalidate();
        repaint();
        preloadContent();
    }

    private void promptReinstall(Instance replacement) {
        if (isDisplayable() && modsSection.hasMods() && replacement == model.latest()
            && !MinecraftLaunchManager.isActive(id)
            && DialogManager.yesNoDialog().setParent(this).setType(DialogManager.WARNING)
                .setTitle(GetText.tr("Minecraft Version Changed"))
                .setContent(new HTMLBuilder().center().split(100).text(GetText.tr(
                    "You've changed the Minecraft version of this instance and your mods will likely no longer work.<br/><br/>Do you want to reinstall all mods now to make sure you have the correct versions?")))
                .show() == DialogManager.YES_OPTION) {
            reinstallAllMods();
        }
    }

    void selectContentSection(SectionPanel section) {
        tabbedPane.setSelectedComponent(section);
    }

    void reinstallAllMods() {
        selectContentSection(modsSection);
        modsSection.reinstallAllMods();
    }

    public void selectSection(Class<? extends SectionPanel> section) {
        for (int i = 0; i < tabbedPane.getTabCount(); i++) {
            if (tabbedPane.getComponentAt(i).getClass() == section) {
                tabbedPane.setSelectedIndex(i);
                return;
            }
        }
    }

    String getSectionTitle(SectionPanel section) {
        return tabbedPane.getTitleAt(tabbedPane.indexOfComponent(section));
    }

    void loadSelectedSection() {
        if (isDisplayable() && isEnabled() && tabbedPane.getSelectedComponent() instanceof SectionPanel) {
            ((SectionPanel) tabbedPane.getSelectedComponent()).onSelected();
        }
    }

    private void trackSectionView() {
        if (tabbedPane.getSelectedComponent() != null) {
            Analytics.sendScreenView(String.format("Edit Instance Dialog - %s",
                tabbedPane.getSelectedComponent().getClass().getSimpleName()));
        }
    }

    @Override
    public void dispose() {
        subscriptions.dispose();
        MinecraftLaunchManager.removeListener(this);
        super.dispose();
    }

    private void setupBottomPanel() {
        JPanel bottomActionsPanel = new JPanel();

        bottomActionsPanel.setBorder(new EmptyBorder(5, 5, 5, 5));
        bottomActionsPanel.setLayout(new BoxLayout(bottomActionsPanel, BoxLayout.X_AXIS));

        endProcessButton.addActionListener(e -> {
            int ret = DialogManager.yesNoDialog().setTitle(GetText.tr("End Process?"))
                .setContent(new HTMLBuilder().center().text(GetText.tr(
                        "Are you sure you want to end the Minecraft process?<br/><br/>Doing so can cause corruption of your instance including corruption of your worlds."))
                    .build())
                .setType(DialogManager.QUESTION).show();
            if (ret == DialogManager.YES_OPTION) {
                Analytics.trackEvent(AnalyticsEvent.simpleEvent("edit_kill_minecraft"));
                Process process = MinecraftLaunchManager.getProcess(id);
                if (process != null) {
                    App.launcher.killMinecraft(process);
                }
            }
        });

        playButton.addActionListener(e -> InstanceActions.play((Instance) instanceOrServer, false, hasUpdate, this));
        playOfflineButton.addActionListener(e -> InstanceActions.play((Instance) instanceOrServer, true, hasUpdate, this));

        JButton closeButton = new JButton(GetText.tr("Close"));
        closeButton.addActionListener(e -> {
            close();
        });

        bottomActionsPanel.add(installStatus);
        bottomActionsPanel.add(Box.createHorizontalGlue());
        bottomActionsPanel.add(endProcessButton);
        bottomActionsPanel.add(Box.createHorizontalStrut(5));
        bottomActionsPanel.add(playButton);
        bottomActionsPanel.add(Box.createHorizontalStrut(5));
        bottomActionsPanel.add(playOfflineButton);
        bottomActionsPanel.add(Box.createHorizontalStrut(5));
        bottomActionsPanel.add(closeButton);

        add(bottomActionsPanel, BorderLayout.SOUTH);
    }

    private void updateUIState() {
        boolean isLaunchingOrLaunched = id != null && MinecraftLaunchManager.isActive(id);
        for (int i = 0; i < tabbedPane.getTabCount(); i++) {
            ((SectionPanel) tabbedPane.getComponentAt(i)).setGameActive(isLaunchingOrLaunched || installs.active());
        }

        endProcessButton.setVisible(id != null && MinecraftLaunchManager.getProcess(id) != null);

        boolean canPlay = !MinecraftLaunchManager.isGameRunning() && !installs.active();
        playButton.setEnabled(canPlay);
        String reason = installs.active() ? installs.status() : GetText.tr("Minecraft is already running");
        playButton.setToolTipText(canPlay ? null : reason);

        playOfflineButton.setEnabled(canPlay);
        playOfflineButton.setToolTipText(canPlay ? null : reason);
    }

    boolean hasUpdate() {
        return hasUpdate;
    }

    void preloadContent() {
        // Let the window paint first. Each tab owns its worker, so entering it mid-scan
        // reuses the same work and another tab never has to wait for the mods directory.
        SwingUtilities.invokeLater(() -> {
            if (!isDisplayable() || !isEnabled() || installs.active()) {
                return;
            }
            for (int i = 0; i < tabbedPane.getTabCount(); i++) {
                Component section = tabbedPane.getComponentAt(i);
                if (section instanceof DisableableModsSection) {
                    ((DisableableModsSection) section).preload();
                }
            }
        });
    }

    public void refreshTableModels() {
        invalidateContent(false);
        loadSelectedSection();
        preloadContent();
    }

    void cancelPendingScans() {
        invalidateContent(true);
    }

    private void invalidateContent(boolean pendingOnly) {
        for (int i = 0; i < tabbedPane.getTabCount(); i++) {
            Component section = tabbedPane.getComponentAt(i);
            if (section instanceof DisableableModsSection) {
                ((DisableableModsSection) section).invalidateRows(pendingOnly);
            }
        }
    }

    @Override
    public void minecraftLaunching(Instance instance) {
        updateUIState();
    }

    @Override
    public void minecraftLaunchFailed(Instance instance, String reason) {
        updateUIState();
    }

    @Override
    public void minecraftLaunched(Instance instance, AbstractAccount account, Process process) {
        updateUIState();
    }

    @Override
    public void minecraftClosed(Instance instance) {
        updateUIState();
        if (id != null && id.equals(instance.uuid)) {
            refreshTableModels();
        }
    }
}
