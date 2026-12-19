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
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.text.SimpleDateFormat;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import java.util.EnumMap;
import java.util.Map;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JPanel;
import javax.swing.JSplitPane;
import javax.swing.JToolBar;
import javax.swing.SwingConstants;

import org.joda.time.DateTime;
import org.joda.time.Period;
import org.mini2Dx.gettext.GetText;

import com.atlauncher.App;
import com.atlauncher.constants.UIConstants;
import com.atlauncher.data.BackupMode;
import com.atlauncher.data.Instance;
import com.atlauncher.data.ModManagement;
import com.atlauncher.data.minecraft.loaders.LoaderType;
import com.atlauncher.managers.ConfigManager;
import com.atlauncher.managers.InstanceManager;
import com.atlauncher.utils.OS;

public class InformationSection extends SectionPanel {
    private final SimpleDateFormat formatter = new SimpleDateFormat(App.settings.dateFormat + " HH:mm:ss a");

    private final EditDialog editDialog;

    private final SideBarButton update = new SideBarButton();
    private final SideBarButton reinstall = new SideBarButton();
    private final SideBarButton changeLoaderVersionButton = new SideBarButton();
    private final Map<LoaderType, SideBarButton> loaderButtons = new EnumMap<>(LoaderType.class);
    private final JButton manage = new JButton(GetText.tr("Manage"));
    private final JButton backup = new JButton(GetText.tr("Backup"));
    private final JLabel version = new JLabel();
    private final JLabel minecraftVersion = new JLabel();
    private final JLabel loader = new JLabel();
    private final JPanel mainPanel = new JPanel();
    private final JLabel loaderVersionLabel = new JLabel();
    private final JLabel loaderVersion = new JLabel();
    private final JLabel lastUpdated = new JLabel();

    private JLabel minecraftVersionLabel = new JLabel(GetText.tr("Minecraft Version") + ": ");

    private JLabel packLabel = new JLabel(GetText.tr("Pack") + ": ");

    private JLabel pack = new JLabel(instanceOrServer.getPackName());

    private JLabel platformLabel = new JLabel(GetText.tr("Platform") + ": ");

    private JLabel platform = new JLabel(instanceOrServer.getPlatformName());

    private JLabel versionLabel = new JLabel(GetText.tr("Version") + ": ");

    private JLabel created = new JLabel();

    private JLabel lastPlayed = new JLabel();

    private JLabel totalTimePlayed = new JLabel();

    private JLabel numberOfLaunches = new JLabel();

    public InformationSection(EditDialog editDialog, ModManagement serverOrInstance) {
        super(editDialog, serverOrInstance);

        this.editDialog = editDialog;

        setupComponents();
        updateUIState();
    }

    private void setupComponents() {
        JPanel topPanel = new JPanel();

        topPanel.setBorder(BorderFactory.createEmptyBorder(0, 5, 0, 5));
        topPanel.setLayout(new BoxLayout(topPanel, BoxLayout.X_AXIS));

        JLabel instanceNameLabel = new JLabel(instanceOrServer.getName());
        instanceNameLabel.setFont(App.THEME.getNormalFont().deriveFont(20f));
        topPanel.add(instanceNameLabel);
        topPanel.add(Box.createHorizontalGlue());
        if (instanceOrServer instanceof Instance) {
            addInstanceMenus(topPanel, (Instance) instanceOrServer);
        }

        add(topPanel, BorderLayout.NORTH);

        JSplitPane splitPane = new JSplitPane();
        splitPane.setResizeWeight(1.0);
        splitPane.setEnabled(false);

        mainPanel.setBorder(BorderFactory.createEmptyBorder(0, 5, 0, 5));
        mainPanel.setLayout(new GridBagLayout());

        GridBagConstraints gbc = new GridBagConstraints();

        // Minecraft Version
        gbc.gridx = 0;
        gbc.gridy = 0;
        gbc.insets = UIConstants.LABEL_INSETS;
        gbc.anchor = GridBagConstraints.BASELINE_TRAILING;
        minecraftVersionLabel.setFont(App.THEME.getBoldFont());
        mainPanel.add(minecraftVersionLabel, gbc);

        gbc.gridx++;
        gbc.insets = UIConstants.FIELD_INSETS;
        gbc.anchor = GridBagConstraints.BASELINE_LEADING;
        mainPanel.add(minecraftVersion, gbc);

        // Space
        gbc.gridy++;

        // Pack
        gbc.gridx = 0;
        gbc.gridy++;
        gbc.insets = UIConstants.LABEL_INSETS;
        gbc.anchor = GridBagConstraints.BASELINE_TRAILING;
        packLabel.setFont(App.THEME.getBoldFont());
        mainPanel.add(packLabel, gbc);

        gbc.gridx++;
        gbc.insets = UIConstants.FIELD_INSETS;
        gbc.anchor = GridBagConstraints.BASELINE_LEADING;
        mainPanel.add(pack, gbc);

        // Platform
        gbc.gridx = 0;
        gbc.gridy++;
        gbc.insets = UIConstants.LABEL_INSETS;
        gbc.anchor = GridBagConstraints.BASELINE_TRAILING;
        platformLabel.setFont(App.THEME.getBoldFont());
        mainPanel.add(platformLabel, gbc);

        gbc.gridx++;
        gbc.insets = UIConstants.FIELD_INSETS;
        gbc.anchor = GridBagConstraints.BASELINE_LEADING;
        mainPanel.add(platform, gbc);

        // Version
        gbc.gridx = 0;
        gbc.gridy++;
        gbc.insets = UIConstants.LABEL_INSETS;
        gbc.anchor = GridBagConstraints.BASELINE_TRAILING;
        versionLabel.setFont(App.THEME.getBoldFont());
        mainPanel.add(versionLabel, gbc);

        gbc.gridx++;
        gbc.insets = UIConstants.FIELD_INSETS;
        gbc.anchor = GridBagConstraints.BASELINE_LEADING;
        mainPanel.add(version, gbc);

        // Space
        gbc.gridy++;

        // Loader
        gbc.gridx = 0;
        gbc.gridy++;
        gbc.insets = UIConstants.LABEL_INSETS;
        gbc.anchor = GridBagConstraints.BASELINE_TRAILING;
        JLabel loaderLabel = new JLabel(GetText.tr("Loader") + ": ");
        loaderLabel.setFont(App.THEME.getBoldFont());
        mainPanel.add(loaderLabel, gbc);

        gbc.gridx++;
        gbc.insets = UIConstants.FIELD_INSETS;
        gbc.anchor = GridBagConstraints.BASELINE_LEADING;
        mainPanel.add(loader, gbc);

        // Loader Version
        gbc.gridx = 0;
        gbc.gridy++;
        gbc.insets = UIConstants.LABEL_INSETS;
        gbc.anchor = GridBagConstraints.BASELINE_TRAILING;
        loaderVersionLabel.setFont(App.THEME.getBoldFont());
        mainPanel.add(loaderVersionLabel, gbc);

        gbc.gridx++;
        gbc.insets = UIConstants.FIELD_INSETS;
        gbc.anchor = GridBagConstraints.BASELINE_LEADING;
        mainPanel.add(loaderVersion, gbc);

        // Space
        gbc.gridy++;

        // Number Of Launches
        gbc.gridx = 0;
        gbc.gridy++;
        gbc.insets = UIConstants.LABEL_INSETS;
        gbc.anchor = GridBagConstraints.BASELINE_TRAILING;
        JLabel numberOfLaunchesLabel = new JLabel(GetText.tr("Number Of Launches") + ": ");
        numberOfLaunchesLabel.setFont(App.THEME.getBoldFont());
        mainPanel.add(numberOfLaunchesLabel, gbc);

        gbc.gridx++;
        gbc.insets = UIConstants.FIELD_INSETS;
        gbc.anchor = GridBagConstraints.BASELINE_LEADING;
        mainPanel.add(numberOfLaunches, gbc);

        // Total Time Played
        gbc.gridx = 0;
        gbc.gridy++;
        gbc.insets = UIConstants.LABEL_INSETS;
        gbc.anchor = GridBagConstraints.BASELINE_TRAILING;
        JLabel totalTimePlayedLabel = new JLabel(GetText.tr("Total Time Played") + ": ");
        totalTimePlayedLabel.setFont(App.THEME.getBoldFont());
        mainPanel.add(totalTimePlayedLabel, gbc);

        gbc.gridx++;
        gbc.insets = UIConstants.FIELD_INSETS;
        gbc.anchor = GridBagConstraints.BASELINE_LEADING;
        mainPanel.add(totalTimePlayed, gbc);

        // Last Played
        gbc.gridx = 0;
        gbc.gridy++;
        gbc.insets = UIConstants.LABEL_INSETS;
        gbc.anchor = GridBagConstraints.BASELINE_TRAILING;
        JLabel lastPlayedLabel = new JLabel(GetText.tr("Last Played") + ": ");
        lastPlayedLabel.setFont(App.THEME.getBoldFont());
        mainPanel.add(lastPlayedLabel, gbc);

        gbc.gridx++;
        gbc.insets = UIConstants.FIELD_INSETS;
        gbc.anchor = GridBagConstraints.BASELINE_LEADING;
        mainPanel.add(lastPlayed, gbc);

        // Created
        gbc.gridx = 0;
        gbc.gridy++;
        gbc.insets = UIConstants.LABEL_INSETS;
        gbc.anchor = GridBagConstraints.BASELINE_TRAILING;
        JLabel createdLabel = new JLabel(GetText.tr("Created") + ": ");
        createdLabel.setFont(App.THEME.getBoldFont());
        mainPanel.add(createdLabel, gbc);

        gbc.gridx++;
        gbc.insets = UIConstants.FIELD_INSETS;
        gbc.anchor = GridBagConstraints.BASELINE_LEADING;
        mainPanel.add(created, gbc);

        // Last Updated
        gbc.gridx = 0;
        gbc.gridy++;
        gbc.insets = UIConstants.LABEL_INSETS;
        gbc.anchor = GridBagConstraints.BASELINE_TRAILING;
        JLabel lastUpdatedLabel = new JLabel(GetText.tr("Last Updated") + ": ");
        lastUpdatedLabel.setFont(App.THEME.getBoldFont());
        mainPanel.add(lastUpdatedLabel, gbc);

        gbc.gridx++;
        gbc.insets = UIConstants.FIELD_INSETS;
        gbc.anchor = GridBagConstraints.BASELINE_LEADING;
        gbc.weighty = 1;
        gbc.weightx = 1;
        mainPanel.add(lastUpdated, gbc);

        splitPane.setLeftComponent(mainPanel);

        JToolBar sideBar = new JToolBar();
        sideBar.setMinimumSize(new Dimension(160, 0));
        sideBar.setPreferredSize(new Dimension(160, 0));
        sideBar.setOrientation(SwingConstants.VERTICAL);
        sideBar.setFloatable(false);

        sideBar.addSeparator();

        update.setText(GetText.tr("Update"));
        if (instanceOrServer instanceof Instance) {
            Instance instance = (Instance) instanceOrServer;
            update.addActionListener(e -> InstanceActions.update(instance, parent));
            sideBar.add(update);
            reinstall.setText(instance.isVanillaInstance() ? GetText.tr("Change Minecraft Version")
                : GetText.tr("Reinstall"));
            reinstall.addActionListener(e -> InstanceActions.run(instance, () -> instance.startReinstall(parent)));
            sideBar.add(reinstall);
            changeLoaderVersionButton.addActionListener(e ->
                InstanceActions.run(instance, () -> instance.changeLoaderVersion(parent)));
            sideBar.add(changeLoaderVersionButton);
            sideBar.addSeparator();

            for (LoaderType type : new LoaderType[] { LoaderType.FABRIC, LoaderType.FORGE, LoaderType.NEOFORGE,
                LoaderType.LEGACY_FABRIC, LoaderType.QUILT }) {
                SideBarButton button = new SideBarButton();
                button.addActionListener(e -> InstanceActions.run(instance, () -> {
                    if (instance.getLoaderVersion() == null) {
                        instance.addLoader(parent, type);
                    } else if (instance.getLoaderVersion().getLoaderType() == type) {
                        instance.removeLoader(parent);
                    }
                }));
                loaderButtons.put(type, button);
                sideBar.add(button);
            }
            sideBar.addSeparator();
        }

        SideBarButton manageModsButton = new SideBarButton(instanceOrServer.supportsPlugins()
            ? GetText.tr("Manage Plugins") : GetText.tr("Manage Mods"));
        manageModsButton.addActionListener(e -> {
            editDialog.selectModsSection();
        });
        sideBar.add(manageModsButton);

        if (instanceOrServer instanceof Instance) {
            SideBarButton manageResourcePacksButton = new SideBarButton(GetText.tr("Manage Resource Packs"));
            manageResourcePacksButton.addActionListener(e -> {
                editDialog.selectSection(ResourcePacksSection.class);
            });
            sideBar.add(manageResourcePacksButton);

            SideBarButton manageShaderPacksButton = new SideBarButton(GetText.tr("Manage Shader Packs"));
            manageShaderPacksButton.addActionListener(e -> {
                editDialog.selectSection(ShaderPacksSection.class);
            });
            sideBar.add(manageShaderPacksButton);
        }
        sideBar.addSeparator();
        sideBar.add(Box.createVerticalGlue());
        sideBar.addSeparator();

        SideBarButton openFolderButton = new SideBarButton(GetText.tr("Open Folder"));
        openFolderButton.addActionListener(e -> {
            OS.openFileExplorer(instanceOrServer.getRoot());
        });
        sideBar.add(openFolderButton);

        splitPane.setRightComponent(sideBar);
        add(splitPane, BorderLayout.CENTER);
    }

    @Override
    public void updateUIState() {
        if (instanceOrServer instanceof Instance) {
            Instance instance = (Instance) instanceOrServer;

            numberOfLaunches.setText(instance.launcher.numPlays + "");
            totalTimePlayed.setText(convertDurationToHumanString(instance.launcher.totalPlayTime));
            lastPlayed.setText(Instant.EPOCH.equals(instance.launcher.lastPlayed) ? GetText.tr("Never")
                : getTimeAgo(instance.launcher.lastPlayed));
            if (!Instant.EPOCH.equals(instance.launcher.lastPlayed)) {
                lastPlayed.setToolTipText(formatter.format(new Date(instance.launcher.lastPlayed.toEpochMilli())));
            }
            created.setText(Instant.EPOCH.equals(instance.launcher.createdAt) ? GetText.tr("Unknown")
                : getTimeAgo(instance.launcher.createdAt));
            if (!Instant.EPOCH.equals(instance.launcher.createdAt)) {
                created.setToolTipText(formatter.format(new Date(instance.launcher.createdAt.toEpochMilli())));
            }

            lastUpdated.setText(Instant.EPOCH.equals(instance.launcher.updatedAt) ? GetText.tr("Never")
                : getTimeAgo(instance.launcher.updatedAt));
            if (!Instant.EPOCH.equals(instance.launcher.updatedAt)) {
                lastUpdated.setToolTipText(formatter.format(new Date(instance.launcher.updatedAt.toEpochMilli())));
            } else {
                lastUpdated.setToolTipText(null);
            }

            update.setVisible(instance.isUpdatable() && editDialog.hasUpdate());
            update.setEnabled(!isLaunchingOrLaunched && instance.launcher.isPlayable);
            reinstall.setVisible(instance.isUpdatable());
            reinstall.setEnabled(!isLaunchingOrLaunched);
            manage.setEnabled(!isLaunchingOrLaunched);
            backup.setEnabled(!isLaunchingOrLaunched);
        }

        packLabel.setVisible(!instanceOrServer.isVanillaInstance());
        pack.setVisible(!instanceOrServer.isVanillaInstance());
        platformLabel.setVisible(!instanceOrServer.isVanillaInstance());
        platform.setVisible(!instanceOrServer.isVanillaInstance());
        versionLabel.setVisible(!instanceOrServer.isVanillaInstance());
        version.setVisible(!instanceOrServer.isVanillaInstance());

        if (instanceOrServer.isVanillaInstance()) {
            ((GridBagLayout) mainPanel.getLayout()).rowHeights = new int[] { 0, 0, 0, 0, 0, 25, 0, 0, 25, 0, 0, 0, 0,
                0, 0 };
        } else if (instanceOrServer.getLoaderVersion() != null) {
            ((GridBagLayout) mainPanel.getLayout()).rowHeights = new int[] { 0, 25, 0, 0, 0, 25, 0, 0, 25, 0, 0, 0, 0,
                0, 0 };
        } else {
            ((GridBagLayout) mainPanel.getLayout()).rowHeights = new int[] { 0, 25, 0, 0, 0, 25, 0, 25, 0, 0, 0, 0, 0,
                0 };
        }

        minecraftVersion.setText(instanceOrServer.getMinecraftVersion());
        version.setText(instanceOrServer.getVersion());
        loader.setText(
            instanceOrServer.getLoaderVersion() == null
                ? GetText.tr("None")
                : instanceOrServer.getLoaderVersion().type);

        loaderVersionLabel.setVisible(instanceOrServer.getLoaderVersion() != null);
        loaderVersionLabel.setText(GetText.tr("{0} Version",
            instanceOrServer.getLoaderVersion() != null ? instanceOrServer.getLoaderVersion().getLoaderType()
                : GetText.tr("Loader"))
            + ": ");
        loaderVersion.setVisible(instanceOrServer.getLoaderVersion() != null);
        loaderVersion.setText(
            instanceOrServer.getLoaderVersion() != null
                ? instanceOrServer.getLoaderVersion().version
                : GetText.tr("None"));

        if (instanceOrServer.getLoaderVersion() != null) {
            changeLoaderVersionButton
                .setText(GetText.tr("Change {0} Version", instanceOrServer.getLoaderVersion().getLoaderType()));
        }

        changeLoaderVersionButton.setEnabled(!isLaunchingOrLaunched);
        LoaderType installed = instanceOrServer.getLoaderVersion() == null ? null
            : instanceOrServer.getLoaderVersion().getLoaderType();
        changeLoaderVersionButton.setVisible(installed != null && available(installed));
        loaderButtons.forEach((type, button) -> {
            button.setVisible(installed == type || available(type));
            button.setText(installed == type ? GetText.tr("Remove {0}", type) : GetText.tr("Install {0}", type));
            boolean conflict = installed != null && installed != type;
            button.setEnabled(!isLaunchingOrLaunched && !conflict);
            button.setToolTipText(isLaunchingOrLaunched ? GetText.tr("This cannot be done while Minecraft is running")
                : conflict ? GetText.tr("You can only install 1 mod loader at a time. To install {0}, please remove {1}",
                    type, installed) : null);
        });
    }

    private boolean available(LoaderType type) {
        String prefix = "loaders." + type.name().replace("_", "").toLowerCase(Locale.ROOT);
        return ConfigManager.getConfigItem(prefix + ".enabled", type != LoaderType.QUILT)
            && !ConfigManager.getConfigItem(prefix + ".disabledMinecraftVersions", new ArrayList<String>())
                .contains(instanceOrServer.getMinecraftVersion());
    }

    private void addInstanceMenus(JPanel panel, Instance instance) {
        JPopupMenu actions = new JPopupMenu();
        item(actions, GetText.tr("Rename"), () -> InstanceActions.run(instance, instance::startRename));
        if (instance.canChangeDescription()) {
            item(actions, GetText.tr("Change Description"), () -> InstanceActions.run(instance, () -> {
                instance.startChangeDescription();
                InstanceManager.updateInstance(instance);
            }));
        }
        item(actions, GetText.tr("Change Image"), () -> InstanceActions.run(instance, () -> {
            instance.startChangeImage();
            InstanceManager.updateInstance(instance);
        }));
        item(actions, GetText.tr("Clone"), () -> InstanceActions.run(instance, instance::startClone));
        menu(panel, manage, actions);

        JPopupMenu backups = new JPopupMenu();
        item(backups, GetText.tr("Normal Backup"),
            () -> InstanceActions.run(instance, () -> instance.backup(BackupMode.NORMAL)));
        item(backups, GetText.tr("Normal + Mods Backup"),
            () -> InstanceActions.run(instance, () -> instance.backup(BackupMode.NORMAL_PLUS_MODS)));
        item(backups, GetText.tr("Full Backup"),
            () -> InstanceActions.run(instance, () -> instance.backup(BackupMode.FULL)));
        menu(panel, backup, backups);

        JPopupMenu files = new JPopupMenu();
        item(files, GetText.tr("Open Resources"), () -> InstanceActions.openResources(instance));
        item(files, GetText.tr("Open instance.json"), () -> OS.openFile(instance.getRoot().resolve("instance.json")));
        menu(panel, new JButton(GetText.tr("Open")), files);

        JPopupMenu links = new JPopupMenu();
        link(links, GetText.tr("Website"), instance.getWebsiteUrl());
        link(links, GetText.tr("Discord"), instance.getDiscordInviteUrl());
        link(links, GetText.tr("Support"), instance.getSupportUrl());
        link(links, GetText.tr("Wiki"), instance.getWikiUrl());
        link(links, GetText.tr("Source"), instance.getSourceUrl());
        if (links.getComponentCount() > 0) {
            menu(panel, new JButton(GetText.tr("Get Help")), links);
        }
    }

    private static void menu(JPanel panel, JButton button, JPopupMenu popup) {
        button.addActionListener(e -> popup.show(button, 0, button.getHeight()));
        panel.add(Box.createHorizontalStrut(5));
        panel.add(button);
    }

    private static void link(JPopupMenu popup, String label, String url) {
        if (url != null && !url.trim().isEmpty()) {
            item(popup, label, () -> OS.openWebBrowser(url));
        }
    }

    private static void item(JPopupMenu popup, String label, Runnable action) {
        JMenuItem item = new JMenuItem(label);
        item.addActionListener(e -> action.run());
        popup.add(item);
    }

    public String convertDurationToHumanString(Duration duration) {
        long seconds = duration.getSeconds();

        if (seconds == 0) {
            return GetText.tr("None");
        }

        long years = seconds / 31536000;
        seconds -= years * 31536000;

        long months = seconds / 2592000;
        seconds -= months * 2592000;

        long weeks = seconds / 604800;
        seconds -= weeks * 604800;

        long days = seconds / 86400;
        seconds -= days * 86400;

        long hours = seconds / 3600;
        seconds -= hours * 3600;

        long minutes = seconds / 60;
        seconds -= minutes * 60;

        return toHumanString((int) years, (int) months, (int) weeks, (int) days, (int) hours, (int) minutes,
            (int) seconds, false);
    }

    public String getTimeAgo(Instant instant) {
        Period period = new Period(new DateTime(instant.toEpochMilli()), DateTime.now());

        int years = period.getYears();
        int months = period.getMonths();
        int weeks = period.getWeeks();
        int days = period.getDays();
        int hours = period.getHours();
        int minutes = period.getMinutes();
        int seconds = period.getSeconds();

        return toHumanString(years, months, weeks, days, hours, minutes, seconds, true);
    }

    private String toHumanString(int years, int months, int weeks, int days, int hours, int minutes,
        int seconds, boolean showAgo) {
        StringBuilder sb = new StringBuilder("");
        if (years > 1) {
            sb.append(GetText.tr("{0} years,", years) + " ");
        } else if (years == 1) {
            sb.append(GetText.tr("1 year,") + " ");
        }

        if (months > 1) {
            sb.append(GetText.tr("{0} months,", months) + " ");
        } else if (months == 1) {
            sb.append(GetText.tr("1 month,") + " ");
        }

        if (weeks > 1) {
            sb.append(GetText.tr("{0} weeks,", weeks) + " ");
        } else if (weeks == 1) {
            sb.append(GetText.tr("1 week,") + " ");
        }

        if (days > 1) {
            sb.append(GetText.tr("{0} days,", days) + " ");
        } else if (days == 1) {
            sb.append(GetText.tr("1 day,") + " ");
        }

        if (hours > 1) {
            sb.append(GetText.tr("{0} hours,", hours) + " ");
        } else if (hours == 1) {
            sb.append(GetText.tr("1 hour,") + " ");
        }

        if (sb.length() == 0) {
            if (minutes > 1) {
                sb.append(GetText.tr("{0} minutes,", minutes) + " ");
            } else if (minutes == 1) {
                sb.append(GetText.tr("1 minute,") + " ");
            }

            if (seconds > 1) {
                sb.append(GetText.tr("{0} seconds", seconds) + " ");
            } else if (seconds == 1) {
                sb.append(GetText.tr("{0} second", seconds) + " ");
            }
        }

        // A launch can refresh the editor before a full second has elapsed.
        if (sb.length() == 0) {
            return showAgo ? GetText.tr("Now") : GetText.tr("None");
        }

        if (sb.charAt(sb.length() - 2) == ',') {
            sb.deleteCharAt(sb.length() - 2);
        }

        if (showAgo) {
            sb.append(GetText.tr("ago"));
        }

        return sb.toString();
    }
}
