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
import java.awt.CardLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.datatransfer.DataFlavor;
import java.awt.dnd.DnDConstants;
import java.awt.dnd.DropTarget;
import java.awt.dnd.DropTargetDropEvent;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.JToolBar;
import javax.swing.RowFilter;
import javax.swing.RowSorter;
import javax.swing.SortOrder;
import javax.swing.SwingConstants;
import javax.swing.SwingWorker;
import javax.swing.border.EmptyBorder;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.ListSelectionListener;
import javax.swing.event.TableModelEvent;
import javax.swing.event.TableModelListener;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableColumnModel;
import javax.swing.table.TableRowSorter;

import org.joda.time.Instant;
import org.mini2Dx.gettext.GetText;

import com.atlauncher.App;
import com.atlauncher.data.DisableableMod;
import com.atlauncher.data.Instance;
import com.atlauncher.data.ModFileMetadata;
import com.atlauncher.data.ModManagement;
import com.atlauncher.data.Type;
import com.atlauncher.data.curseforge.CurseForgeFile;
import com.atlauncher.data.curseforge.CurseForgeProject;
import com.atlauncher.data.modrinth.ModrinthProject;
import com.atlauncher.data.modrinth.ModrinthVersion;
import com.atlauncher.dbus.DBusUtils;
import com.atlauncher.gui.dialogs.ProgressDialog;
import com.atlauncher.gui.panels.LoadingPanel;
import com.atlauncher.managers.ConfigManager;
import com.atlauncher.managers.LogManager;
import com.atlauncher.network.Analytics;
import com.atlauncher.network.analytics.AnalyticsEvent;
import com.atlauncher.utils.FileUtils;
import com.atlauncher.utils.OS;
import com.atlauncher.utils.Pair;
import com.atlauncher.utils.Utils;
import com.formdev.flatlaf.icons.FlatSearchIcon;

public class DisableableModsSection extends SectionPanel {
    private final JTextField searchField = new JTextField(16);
    private final JPopupMenu tableContextMenu = new JPopupMenu();
    private final CardLayout contentLayout = new CardLayout();
    private final JPanel content = new JPanel(contentLayout);
    private LoadingPanel loadingPanel;
    private ModTableLoader prefetched;
    private boolean requested;
    private SwingWorker<Void, Void> scan;
    private boolean loaded;
    private Runnable afterLoad;
    private ModTableModel tableModel;
    private final JTable table = new JTable();
    private boolean ignoreTableEvents = false;
    private TableRowSorter<DefaultTableModel> sorter;

    private RowFilter<DefaultTableModel, Object> searchRowFilter = null;
    private RowFilter<DefaultTableModel, Object> userAddedRowFilter = null;
    private RowFilter<DefaultTableModel, Object> enabledRowFilter = null;
    private RowFilter<DefaultTableModel, Object> disabledRowFilter = null;

    private final EditDialog editDialog;
    private final List<Path> filePaths;
    private final List<Type> modTypes;
    private final boolean showVersionColumn;

    private ContentBrowser browser;
    private final SideBarButton addFileSideBarButton = new SideBarButton(GetText.tr("Add File"));
    private final SideBarButton checkForUpdatesSideBarButton = new SideBarButton(GetText.tr("Check For Updates"));
    private final SideBarButton reinstallSideBarButton = new SideBarButton(GetText.tr("Reinstall"));
    private final SideBarButton refreshMetadataSideBarButton = new SideBarButton(GetText.tr("Refresh Metadata"));
    private final SideBarButton enableSideBarButton = new SideBarButton(GetText.tr("Enable"));
    private final SideBarButton disableSideBarButton = new SideBarButton(GetText.tr("Disable"));
    private final SideBarButton deleteSideBarButton = new SideBarButton(GetText.tr("Delete"));
    private final SideBarButton refreshSideBarButton = new SideBarButton(GetText.tr("Refresh List"));

    private final JMenuItem checkForUpdateMenuItem = new JMenuItem(GetText.tr("Check For Updates"));
    private final JMenuItem reinstallMenuItem = new JMenuItem(GetText.tr("Reinstall"));
    private final JMenuItem enableMenuItem = new JMenuItem(GetText.tr("Enable"));
    private final JMenuItem disableMenuItem = new JMenuItem(GetText.tr("Disable"));
    private final JMenuItem deleteMenuItem = new JMenuItem(GetText.tr("Delete"));

    public DisableableModsSection(EditDialog parent, ModManagement serverOrInstance, List<Path> filePaths,
        List<Type> modTypes, boolean showVersionColumn) {
        super(parent, serverOrInstance);

        this.editDialog = parent;
        this.filePaths = filePaths;
        this.modTypes = modTypes;
        this.showVersionColumn = showVersionColumn;

        setupComponents();

        setupTableContextMenu();

        updateUIState();
    }

    private void executeSearch() {
        if (searchField.getText().length() == 0) {
            searchRowFilter = null;
        } else {
            searchRowFilter = RowFilter.regexFilter("(?i)" + Pattern.quote(searchField.getText()), 2);
        }

        updateRowFilter();
    }

    private void setupComponents() {
        JPanel topPanel = new JPanel();
        topPanel.setBorder(new EmptyBorder(0, 0, 5, 5));
        topPanel.setLayout(new BoxLayout(topPanel, BoxLayout.X_AXIS));

        searchField.setMaximumSize(new Dimension(100, 23));
        searchField.addKeyListener(new KeyAdapter() {
            @Override
            public void keyReleased(KeyEvent e) {
                executeSearch();
            }
        });
        searchField.putClientProperty("JTextField.placeholderText", GetText.tr("Search"));
        searchField.putClientProperty("JTextField.leadingIcon", new FlatSearchIcon());
        searchField.putClientProperty("JTextField.showClearButton", true);
        searchField.putClientProperty("JTextField.clearCallback", (Runnable) () -> {
            searchField.setText("");
            executeSearch();
        });

        JCheckBox onlyShowUserAddedCheckbox = new JCheckBox(GetText.tr("Only Show User Added") + ":");
        onlyShowUserAddedCheckbox.setHorizontalTextPosition(SwingConstants.LEFT);
        onlyShowUserAddedCheckbox
            .setToolTipText(GetText
                .tr("Only show files that you have added, reinstalled or updated since installing the pack"));
        onlyShowUserAddedCheckbox.setVisible(!instanceOrServer.isVanillaInstance());
        onlyShowUserAddedCheckbox.addActionListener(e -> {
            if (onlyShowUserAddedCheckbox.isSelected()) {
                RowFilter<DefaultTableModel, Object> customAddedModsFilter = new RowFilter<DefaultTableModel, Object>() {
                    @Override
                    public boolean include(Entry<? extends DefaultTableModel, ? extends Object> entry) {
                        DisableableMod mod = (DisableableMod) entry.getValue(0);
                        return mod.userAdded || mod.userChanged;
                    }
                };

                userAddedRowFilter = customAddedModsFilter;
            } else {
                userAddedRowFilter = null;
            }

            updateRowFilter();
        });

        JCheckBox onlyShowEnabledCheckbox = new JCheckBox(GetText.tr("Only Show Enabled") + ":");
        JCheckBox onlyShowDisabledCheckbox = new JCheckBox(GetText.tr("Only Show Disabled") + ":");

        onlyShowEnabledCheckbox.setHorizontalTextPosition(SwingConstants.LEFT);
        onlyShowEnabledCheckbox.setToolTipText(GetText.tr("Only show files that are currently enabled"));
        onlyShowEnabledCheckbox.addActionListener(e -> {
            if (onlyShowEnabledCheckbox.isSelected()) {
                enabledRowFilter = RowFilter.regexFilter("true", 1);

                if (onlyShowDisabledCheckbox.isSelected()) {
                    onlyShowDisabledCheckbox.setSelected(false);
                    disabledRowFilter = null;
                }
            } else {
                enabledRowFilter = null;
            }

            updateRowFilter();
        });

        onlyShowDisabledCheckbox.setHorizontalTextPosition(SwingConstants.LEFT);
        onlyShowDisabledCheckbox.setToolTipText(GetText.tr("Only show files that are currently disabled"));
        onlyShowDisabledCheckbox.addActionListener(e -> {
            if (onlyShowDisabledCheckbox.isSelected()) {
                disabledRowFilter = RowFilter.regexFilter("false", 1);

                if (onlyShowEnabledCheckbox.isSelected()) {
                    onlyShowEnabledCheckbox.setSelected(false);
                    enabledRowFilter = null;
                }
            } else {
                disabledRowFilter = null;
            }

            updateRowFilter();
        });

        topPanel.add(Box.createHorizontalGlue());
        topPanel.add(onlyShowUserAddedCheckbox);
        topPanel.add(Box.createHorizontalStrut(10));
        topPanel.add(onlyShowEnabledCheckbox);
        topPanel.add(Box.createHorizontalStrut(10));
        topPanel.add(onlyShowDisabledCheckbox);
        topPanel.add(Box.createHorizontalStrut(10));
        topPanel.add(searchField);

        JPanel installed = new JPanel(new BorderLayout());
        installed.add(topPanel, BorderLayout.NORTH);

        JSplitPane splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT);
        splitPane.setDividerSize(0);
        splitPane.setBorder(null);
        splitPane.setEnabled(false);
        splitPane.setResizeWeight(1.0);

        tableModel = new ModTableModel();

        tableModel.addTableModelListener(new TableModelListener() {
            @Override
            public void tableChanged(TableModelEvent e) {
                if (!ignoreTableEvents) {
                    int column = e.getColumn();

                    if (column == 1) {
                        int row = e.getFirstRow();
                        disableEnableRows(new int[] { row }, false, true);
                    }
                }
            }
        });

        table.setModel(tableModel);
        table.setShowVerticalLines(false);
        table.setDefaultRenderer(String.class, new TableCellRenderer());
        table.getTableHeader().setReorderingAllowed(false);
        table.setDragEnabled(true);

        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseReleased(MouseEvent e) {
                if (e.isPopupTrigger()) {
                    Point point = e.getPoint();

                    int row = table.rowAtPoint(point);

                    if (row >= 0) {
                        if (!table.isRowSelected(row)) {
                            table.setRowSelectionInterval(row, row);
                        }

                        tableContextMenu.show(e.getComponent(), e.getX(), e.getY());
                    }
                }
            }
        });

        TableColumnModel cm = table.getColumnModel();
        cm.getColumn(1).setMaxWidth(70);
        cm.getColumn(1).setPreferredWidth(70);
        cm.getColumn(4).setMaxWidth(160);
        cm.getColumn(4).setPreferredWidth(160);

        cm.getColumn(4).setCellRenderer(new TableCellRenderer() {
            SimpleDateFormat formatter = new SimpleDateFormat(App.settings.dateFormat + " HH:mm:ss a");

            @Override
            public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                boolean hasFocus, int row, int column) {
                super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
                setValue(formatter.format((Date) value));
                return this;
            }
        });

        // remove the 0th column so it's not visible
        cm.removeColumn(cm.getColumn(0));

        if (!showVersionColumn) {
            cm.removeColumn(cm.getColumn(2));
        }

        sorter = new TableRowSorter<>(tableModel);
        table.setRowSorter(sorter);

        sorter.setSortable(4, true);
        sorter.setComparator(4, Comparator.comparing(o -> (Date) o));

        List<RowSorter.SortKey> sortKeys = new ArrayList<>();
        sortKeys.add(new RowSorter.SortKey(2, SortOrder.ASCENDING));
        sorter.setSortKeys(sortKeys);
        sorter.sort();

        JScrollPane tableScrollPane = new JScrollPane(table, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
            JScrollPane.HORIZONTAL_SCROLLBAR_NEVER) {
            {
                this.getVerticalScrollBar().setUnitIncrement(8);
            }
        };
        tableScrollPane.setDropTarget(new DropTarget() {
            @Override
            public synchronized void drop(DropTargetDropEvent event) {
                if (isBusy() || !event.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                    event.rejectDrop();
                    return;
                }

                event.acceptDrop(DnDConstants.ACTION_COPY);
                try {
                    List<File> droppedFiles = (List<File>) event.getTransferable()
                        .getTransferData(DataFlavor.javaFileListFlavor);
                    event.dropComplete(addFiles(droppedFiles));
                } catch (Exception e) {
                    LogManager.logStackTrace("Failed dropping file", e);
                    event.dropComplete(false);
                }
            }
        });

        content.add(tableScrollPane, "table");
        content.add(new JLabel(GetText.tr("Failed to load"), SwingConstants.CENTER), "error");
        splitPane.setLeftComponent(content);

        addFileSideBarButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                // TODO: Analytics

                File[] filesChosen;

                if (OS.isUsingFlatpak()) {
                    filesChosen = DBusUtils.selectFiles();
                } else if (App.settings.useNativeFilePicker) {
                    filesChosen = FileUtils.getFilesUsingFileDialog(editDialog);
                } else {
                    filesChosen = FileUtils.getFilesUsingJFileChooser(editDialog);
                }

                if (filesChosen != null) {
                    addFiles(Arrays.asList(filesChosen));
                }
            }
        });

        checkForUpdatesSideBarButton.setEnabled(false);
        checkForUpdatesSideBarButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                checkForUpdates(Arrays.stream(table.getSelectedRows())
                    .map(row -> table.convertRowIndexToModel(row)).toArray());
            }
        });

        reinstallSideBarButton.setEnabled(false);
        reinstallSideBarButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                reinstallMods(Arrays.stream(table.getSelectedRows())
                    .map(row -> table.convertRowIndexToModel(row)).toArray());
            }
        });

        refreshMetadataSideBarButton.addActionListener(e -> refreshMetadata(Arrays.stream(table.getSelectedRows())
            .map(table::convertRowIndexToModel).toArray()));

        enableSideBarButton.setEnabled(false);
        enableSideBarButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                disableEnableRows(Arrays.stream(table.getSelectedRows())
                    .map(row -> table.convertRowIndexToModel(row)).toArray(), false, false);
            }
        });

        disableSideBarButton.setEnabled(false);
        disableSideBarButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                disableEnableRows(Arrays.stream(table.getSelectedRows())
                    .map(row -> table.convertRowIndexToModel(row)).toArray(), true, false);
            }
        });

        deleteSideBarButton.setEnabled(false);
        deleteSideBarButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                deleteRows(Arrays.stream(table.getSelectedRows())
                    .map(row -> table.convertRowIndexToModel(row)).toArray());
            }
        });

        refreshSideBarButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                refreshTableModel();
            }
        });

        SideBarButton openFolderSideBarButton = new SideBarButton(GetText.tr("Open Folder"));
        openFolderSideBarButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                OS.openFileExplorer(filePaths.get(0));
            }
        });

        JToolBar sideBar = new JToolBar();
        sideBar.setMinimumSize(new Dimension(160, 0));
        sideBar.setPreferredSize(new Dimension(160, 0));
        sideBar.setOrientation(SwingConstants.VERTICAL);
        sideBar.setFloatable(false);

        sideBar.addSeparator();
        sideBar.add(addFileSideBarButton);
        sideBar.addSeparator();
        sideBar.add(checkForUpdatesSideBarButton);
        sideBar.add(reinstallSideBarButton);
        sideBar.add(refreshMetadataSideBarButton);
        sideBar.addSeparator();
        sideBar.add(enableSideBarButton);
        sideBar.add(disableSideBarButton);
        sideBar.addSeparator();
        sideBar.add(deleteSideBarButton);
        sideBar.addSeparator();
        sideBar.add(Box.createVerticalGlue());
        sideBar.addSeparator();
        sideBar.add(refreshSideBarButton);
        sideBar.addSeparator();
        sideBar.add(openFolderSideBarButton);

        splitPane.setRightComponent(sideBar);

        // change enabled/disabled for sideBar buttons
        table.getSelectionModel().addListSelectionListener(new ListSelectionListener() {
            @Override
            public void valueChanged(ListSelectionEvent e) {
                if (!e.getValueIsAdjusting()) {
                    updateUIState();
                }
            }
        });

        installed.add(splitPane, BorderLayout.CENTER);
        if ((modTypes.get(0) == Type.datapack && !(instanceOrServer instanceof Instance))
            || (!ConfigManager.getConfigItem("platforms.curseforge.modsEnabled", true)
                && !ConfigManager.getConfigItem("platforms.modrinth.modsEnabled", true))) {
            add(installed, BorderLayout.CENTER);
            return;
        }
        JTabbedPane views = new JTabbedPane();
        views.addTab(GetText.tr("Installed"), installed);
        browser = new ContentBrowser(editDialog, instanceOrServer, modTypes.get(0), getBrowseSection());
        views.addTab(GetText.tr("Browse"), browser);
        SideBarButton browseButton = new SideBarButton(getBrowseButtonText());
        sideBar.add(browseButton, sideBar.getComponentIndex(addFileSideBarButton) + 1);
        browseButton.addActionListener(e -> views.setSelectedComponent(browser));
        if (instanceOrServer.getLoaderVersion() == null && modTypes.contains(Type.mods)) {
            views.setEnabledAt(1, false);
            views.setToolTipTextAt(1, GetText.tr("In order to download mods, you must have a modloader installed"));
            browseButton.setEnabled(false);
            browseButton.setToolTipText(views.getToolTipTextAt(1));
        }
        views.addChangeListener(e -> {
            if (views.getSelectedComponent() == browser) {
                browser.activate();
            }
        });
        add(views, BorderLayout.CENTER);
    }

    private void updateRowFilter() {
        List<RowFilter<DefaultTableModel, Object>> activeFilters = Arrays.asList(searchRowFilter,
                userAddedRowFilter, enabledRowFilter, disabledRowFilter).stream().filter(f -> f != null)
            .collect(Collectors.toList());

        if (activeFilters.size() == 0) {
            sorter.setRowFilter(null);
        } else {
            RowFilter<DefaultTableModel, Object> combinedFilter = RowFilter.andFilter(activeFilters);
            sorter.setRowFilter(combinedFilter);
        }
    }

    private String getBrowseButtonText() {
        switch (modTypes.get(0)) {
            case datapack:
                return GetText.tr("Browse Data Packs");
            case plugins:
                return GetText.tr("Browse Plugins");
            case resourcepack:
                return GetText.tr("Browse Resource Packs");
            case shaderpack:
                return GetText.tr("Browse Shader Packs");
            default:
                return GetText.tr("Browse Mods");
        }
    }

    private String getBrowseSection() {
        switch (modTypes.get(0)) {
            case datapack:
                return "Data Packs";
            case plugins:
                return "Plugins";
            case resourcepack:
                return "Resource Packs";
            case shaderpack:
                return "Shaders";
            default:
                return "Mods";
        }
    }

    private boolean addFiles(List<File> files) {
        boolean added = false;
        for (File file : files) {
            if (!file.isFile() || !Utils.isAcceptedModFile(file)) {
                continue;
            }
            DisableableMod mod = DisableableMod.generateMod(file, modTypes.get(0),
                App.settings.enableAddedModsByDefault);
            File destination = mod.getActualFile(instanceOrServer);
            if (destination.exists() || mod.getFile(instanceOrServer).exists()
                || mod.getDisabledFile(instanceOrServer).exists()) {
                LogManager.warn("The file " + file.getName() + " already exists. Not adding!");
                continue;
            }
            if (!destination.getParentFile().isDirectory()) {
                destination.getParentFile().mkdirs();
            }
            if (Utils.copyFile(file, destination, true)) {
                mod.scanInternalModMetadata(destination.toPath());
                instanceOrServer.getMods().add(mod);
                tableModel.addRow(ModTableLoader.row(instanceOrServer, mod, mod.fileMetadata, mod.disabled,
                    destination.lastModified()));
                added = true;
            }
        }
        if (added) {
            instanceOrServer.save();
        }
        return added;
    }

    private final class ModTableModel extends DefaultTableModel {
        ModTableModel() {
            super(new String[] { "", GetText.tr("Enabled?"), GetText.tr("Name"), GetText.tr("Version"),
                GetText.tr("Last Change") }, 0);
        }

        void replaceRows(List<Object[]> rows) {
            dataVector.clear();
            for (Object[] row : rows) {
                dataVector.add(convertToVector(row));
            }
            fireTableDataChanged();
        }

        @Override
        public Class<?> getColumnClass(int columnIndex) {
            if (columnIndex == 0) {
                return DisableableMod.class;
            }

            if (columnIndex == 1) {
                return Boolean.class;
            }

            if (columnIndex == 4) {
                return Date.class;
            }

            return String.class;
        }

        @Override
        public boolean isCellEditable(int rowIndex, int columnIndex) {
            return !isBusy() && columnIndex == 1;
        }
    }

    void preload() {
        if (!loaded && scan == null && prefetched == null) {
            refreshTableModel();
        }
    }

    @Override
    void onSelected() {
        if (editDialog.installs.active()) {
            if (!loaded) {
                showLoading();
            }
            return;
        }
        requested = true;
        if (prefetched != null) {
            applyRows(prefetched);
        } else if (scan != null) {
            showLoading();
        } else if (!loaded) {
            refreshTableModel();
        }
    }

    private void showLoading() {
        if (loadingPanel == null) {
            loadingPanel = new LoadingPanel(GetText.tr("Loading {0}...", editDialog.getSectionTitle(this)));
            content.add(loadingPanel, "loading");
        }
        contentLayout.show(content, "loading");
    }

    private void applyRows(ModTableLoader loader) {
        prefetched = null;
        if (!isLaunchingOrLaunched && loader.applyChanges()) {
            instanceOrServer.save();
        }
        tableModel.replaceRows(loader.rows);
        loaded = true;
        contentLayout.show(content, "table");
    }

    void whenLoaded(Runnable action) {
        onSelected();
        if (loaded) {
            action.run();
        } else {
            afterLoad = action;
        }
    }

    void invalidateRows(boolean pendingOnly) {
        if (scan != null) {
            SwingWorker<Void, Void> previous = scan;
            scan = null;
            previous.cancel(true);
        } else if (pendingOnly && prefetched == null) {
            return;
        }
        loaded = false;
        requested = false;
        prefetched = null;
        afterLoad = null;
    }

    @Override
    public void removeNotify() {
        invalidateRows(true);
        if (browser != null) {
            browser.cancel();
        }
        super.removeNotify();
    }

    private void refreshTableModel() {
        if (scan != null) {
            return;
        }
        ModTableLoader loader = new ModTableLoader(instanceOrServer, filePaths, modTypes);
        scan = new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() {
                loader.scan();
                return null;
            }

            @Override
            protected void done() {
                if (scan != this) {
                    return;
                }
                scan = null;
                Runnable continuation = afterLoad;
                afterLoad = null;
                try {
                    get();
                    if (!editDialog.isCurrent(instanceOrServer) || !isDisplayable()) {
                        return;
                    }
                    if (requested) {
                        applyRows(loader);
                    } else {
                        // A speculative scan must not save edits or sort hidden tables.
                        prefetched = loader;
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException e) {
                    LogManager.logStackTrace("Failed to load content", e);
                    contentLayout.show(content, "error");
                } finally {
                    updateUIState();
                }
                if (loaded && continuation != null) {
                    continuation.run();
                }
            }
        };
        if (requested) {
            showLoading();
        }
        loaded = false;
        table.clearSelection();
        updateUIState();
        scan.execute();
    }

    private void reloadRows(int[] rows) {
        ignoreTableEvents = true;
        for (int row : rows) {
            DisableableMod mod = (DisableableMod) tableModel.getValueAt(row, 0);
            Path actualPath = mod.getActualFile(instanceOrServer).toPath();
            BasicFileAttributes attrs = null;
            try {
                attrs = Files.readAttributes(actualPath, BasicFileAttributes.class);
            } catch (IOException ignored) {
            }

            tableModel.setValueAt(!mod.disabled, row, 1);
            ModFileMetadata metadata = attrs == null ? null : mod.readMetadata(actualPath, attrs);
            mod.fileMetadata = metadata;
            tableModel.setValueAt(mod.displayName(instanceOrServer, metadata), row, 2);
            tableModel.setValueAt(mod.displayVersion(instanceOrServer, metadata), row, 3);
            tableModel.setValueAt(
                attrs == null ? Instant.now().toDate() : new Date(attrs.lastModifiedTime().toMillis()),
                row, 4);
        }
        ignoreTableEvents = false;
    }

    private void disableEnableRows(int[] rows, boolean disable, boolean toggle) {
        for (int row : rows) {
            DisableableMod mod = (DisableableMod) tableModel.getValueAt(row, 0);

            boolean shouldEnable = toggle ? mod.disabled : !disable;
            if (shouldEnable) {
                mod.enable(instanceOrServer);
            } else {
                mod.disable(instanceOrServer);
            }
        }
        reloadRows(rows);
        instanceOrServer.save();
        sorter.sort();
    }

    private void deleteRows(int[] rows) {
        ignoreTableEvents = true;
        Integer[] sortedArr = Arrays.stream(rows).boxed()
            .sorted(Comparator.reverseOrder()).toArray(Integer[]::new);

        for (int row : sortedArr) {
            DisableableMod mod = (DisableableMod) tableModel.getValueAt(row, 0);

            instanceOrServer.getMods().remove(mod);
            Utils.delete(mod.getActualFile(instanceOrServer));
            tableModel.removeRow(row);
        }
        instanceOrServer.save();
        ignoreTableEvents = false;
    }

    private void refreshMetadata(int[] rows) {
        List<DisableableMod> selected = Arrays.stream(rows)
            .mapToObj(row -> (DisableableMod) tableModel.getValueAt(row, 0)).collect(Collectors.toList());
        if (selected.isEmpty()) {
            return;
        }

        ProgressDialog<Runnable> dialog = new ProgressDialog<>(GetText.tr("Refreshing Metadata"), 0,
            GetText.tr("Refreshing Metadata"), parent);
        dialog.addThread(new Thread(() -> {
            try {
                ModMetadataLookup lookup = new ModMetadataLookup(instanceOrServer, selected);
                Map<DisableableMod, ModFileMetadata> archives = lookup.readArchives();
                Map<DisableableMod, Pair<CurseForgeProject, CurseForgeFile>> curseForge =
                    App.settings.dontCheckModsOnCurseForge ? Collections.emptyMap() : lookup.findOnCurseForge();
                Map<DisableableMod, Pair<ModrinthProject, ModrinthVersion>> modrinth =
                    App.settings.dontCheckModsOnModrinth ? Collections.emptyMap() : lookup.findOnModrinth();

                dialog.setReturnValue(() -> {
                    archives.forEach((mod, metadata) -> mod.fileMetadata = metadata);
                    curseForge.forEach((mod, match) -> {
                        CurseForgeProject project = match.left();
                        if (project.status == 4) {
                            mod.curseForgeProject = project;
                            mod.curseForgeProjectId = project.id;
                            mod.curseForgeFile = match.right();
                            mod.curseForgeFileId = match.right().id;
                            mod.name = project.name;
                            mod.version = match.right().displayName;
                            mod.description = project.summary;
                        } else if (Objects.equals(mod.curseForgeProjectId, project.id)) {
                            mod.curseForgeProject = null;
                            mod.curseForgeProjectId = null;
                            mod.curseForgeFile = null;
                            mod.curseForgeFileId = null;
                            if (mod.modrinthProject == null) {
                                mod.name = mod.file;
                                mod.version = GetText.tr("Unknown");
                                mod.description = null;
                            }
                        }
                    });
                    modrinth.forEach((mod, match) -> {
                        mod.modrinthProject = match.left();
                        mod.modrinthVersion = match.right();
                        mod.dontScanOnModrinth = false;
                        mod.name = match.left().title;
                        mod.version = match.right().name;
                        mod.description = match.left().description;
                    });
                });
            } catch (RuntimeException e) {
                LogManager.logStackTrace("Failed to refresh mod metadata", e);
            } finally {
                dialog.close();
            }
        }, "Mod metadata refresh"));
        dialog.start();

        if (!dialog.wasClosed && dialog.getReturnValue() != null) {
            dialog.getReturnValue().run();
            reloadRows(rows);
            instanceOrServer.save();
            sorter.sort();
        }
    }

    private void checkForUpdates(int[] rows) {
        List<DisableableMod> mods = Arrays.stream(rows).boxed().map(row -> {
            return (DisableableMod) tableModel.getValueAt(row, 0);
        }).collect(Collectors.toList());

        new CheckForUpdatesDialog(this.parent, this.instanceOrServer, mods, false,
            (Map<DisableableMod, DisableableMod> updatedMods) -> {
                saveAndReloadAfterUpdatingMods(rows, updatedMods);
            }).setVisible(true);
    }

    boolean hasMods() {
        return tableModel.getRowCount() > 0;
    }

    public void reinstallAllMods() {
        // Filters and sorting affect view indices only. Reinstall the entire model.
        reinstallMods(IntStream.range(0, tableModel.getRowCount()).toArray());
    }

    private void reinstallMods(int[] rows) {
        List<DisableableMod> mods = Arrays.stream(rows).boxed().map(row -> {
            return (DisableableMod) tableModel.getValueAt(row, 0);
        }).collect(Collectors.toList());

        new CheckForUpdatesDialog(this.parent, this.instanceOrServer, mods, true,
            (Map<DisableableMod, DisableableMod> updatedMods) -> {
                saveAndReloadAfterUpdatingMods(rows, updatedMods);
            }).setVisible(true);
    }

    private void saveAndReloadAfterUpdatingMods(int[] rows, Map<DisableableMod, DisableableMod> updatedMods) {
        for (Entry<DisableableMod, DisableableMod> entry : updatedMods.entrySet()) {
            DisableableMod oldMod = entry.getKey();
            DisableableMod newMod = entry.getValue();

            if (oldMod == null || newMod == null || !instanceOrServer.getMods().remove(oldMod)) {
                continue;
            }

            instanceOrServer.getMods().add(newMod);

            // then update the tables Mod to be correct
            Optional<Integer> foundRow = Arrays.stream(rows).boxed()
                .filter(row -> tableModel.getValueAt(row, 0) == oldMod).findFirst();

            if (foundRow.isPresent()) {
                tableModel.setValueAt(newMod, foundRow.get(), 0);
            }
        }

        reloadRows(rows);
        instanceOrServer.save();
    }

    private Optional<DisableableMod> getFirstSelectedMod() {
        if (table.getSelectedRow() == -1) {
            return Optional.empty();
        }

        int selectedRow = table.convertRowIndexToModel(table.getSelectedRow());
        DisableableMod mod = (DisableableMod) tableModel.getValueAt(selectedRow, 0);

        return Optional.of(mod);
    }

    private void setupTableContextMenu() {
        JMenuItem fileNameMenuItem = new JMenuItem();
        fileNameMenuItem.setEnabled(false);

        checkForUpdateMenuItem.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                int selectedRow = table.convertRowIndexToModel(table.getSelectedRow());
                checkForUpdates(new int[] { selectedRow });
            }
        });

        reinstallMenuItem.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                int selectedRow = table.convertRowIndexToModel(table.getSelectedRow());
                reinstallMods(new int[] { selectedRow });
            }
        });

        enableMenuItem.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                int selectedRow = table.convertRowIndexToModel(table.getSelectedRow());
                disableEnableRows(new int[] { selectedRow }, false, false);
            }
        });

        disableMenuItem.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                int selectedRow = table.convertRowIndexToModel(table.getSelectedRow());
                disableEnableRows(new int[] { selectedRow }, true, false);
            }
        });

        deleteMenuItem.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                int selectedRow = table.convertRowIndexToModel(table.getSelectedRow());
                deleteRows(new int[] { selectedRow });
            }
        });

        JPopupMenu.Separator lastSeparator = new JPopupMenu.Separator();

        JMenuItem showInExplorerMenuItem = new JMenuItem(GetText.tr("Show In File Explorer"));
        showInExplorerMenuItem.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                Optional<DisableableMod> mod = getFirstSelectedMod();

                if (mod.isPresent()) {
                    OS.openFileExplorer(mod.get().getActualFile(instanceOrServer).toPath(), true);
                } else {
                    OS.openFileExplorer(filePaths.get(0), false);
                }
            }
        });

        JMenuItem openDiscordMenuItem = new JMenuItem(GetText.tr("Open Discord"));
        openDiscordMenuItem.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                Optional<DisableableMod> selectedMod = getFirstSelectedMod();
                if (selectedMod.isPresent() && selectedMod.get().getDiscordInviteUrl() != null) {
                    OS.openWebBrowser(selectedMod.get().getDiscordInviteUrl());
                }
            }
        });

        JMenuItem openSourceMenuItem = new JMenuItem(GetText.tr("Open Source"));
        openSourceMenuItem.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                Optional<DisableableMod> selectedMod = getFirstSelectedMod();
                if (selectedMod.isPresent() && selectedMod.get().getSourceUrl() != null) {
                    OS.openWebBrowser(selectedMod.get().getSourceUrl());
                }
            }
        });

        JMenuItem openSupportMenuItem = new JMenuItem(GetText.tr("Open Support"));
        openSupportMenuItem.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                Optional<DisableableMod> selectedMod = getFirstSelectedMod();
                if (selectedMod.isPresent() && selectedMod.get().getSupportUrl() != null) {
                    OS.openWebBrowser(selectedMod.get().getSupportUrl());
                }
            }
        });

        JMenuItem openWebsiteMenuItem = new JMenuItem(GetText.tr("Open Website"));
        openWebsiteMenuItem.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                Optional<DisableableMod> selectedMod = getFirstSelectedMod();
                if (selectedMod.isPresent() && selectedMod.get().getWebsiteUrl() != null) {
                    OS.openWebBrowser(selectedMod.get().getWebsiteUrl());
                }
            }
        });

        JMenuItem openWikiMenuItem = new JMenuItem(GetText.tr("Open Wiki"));
        openWikiMenuItem.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                Optional<DisableableMod> selectedMod = getFirstSelectedMod();
                if (selectedMod.isPresent() && selectedMod.get().getWikiUrl() != null) {
                    OS.openWebBrowser(selectedMod.get().getWikiUrl());
                }
            }
        });

        // change visibility based on row selection
        table.getSelectionModel().addListSelectionListener(new ListSelectionListener() {
            @Override
            public void valueChanged(ListSelectionEvent e) {
                if (!e.getValueIsAdjusting() && !ignoreTableEvents) {
                    boolean hasExactlyOneModSelected = table.getSelectedRowCount() == 1;

                    lastSeparator.setVisible(hasExactlyOneModSelected);
                    showInExplorerMenuItem.setVisible(hasExactlyOneModSelected);

                    Optional<DisableableMod> selectedMod = getFirstSelectedMod();

                    if (table.getSelectedRow() != -1) {
                        int selectedRow = table.convertRowIndexToModel(table.getSelectedRow());
                        DisableableMod mod = (DisableableMod) tableModel.getValueAt(selectedRow, 0);
                        fileNameMenuItem.setText(mod.getActualFile(instanceOrServer).getName());

                        openDiscordMenuItem.setVisible(hasExactlyOneModSelected && selectedMod.isPresent()
                            && selectedMod.get().getDiscordInviteUrl() != null);
                        openSourceMenuItem.setVisible(hasExactlyOneModSelected && selectedMod.isPresent()
                            && selectedMod.get().getSourceUrl() != null);
                        openSupportMenuItem.setVisible(hasExactlyOneModSelected && selectedMod.isPresent()
                            && selectedMod.get().getSupportUrl() != null);
                        openWebsiteMenuItem.setVisible(hasExactlyOneModSelected && selectedMod.isPresent()
                            && selectedMod.get().getWebsiteUrl() != null);
                        openWikiMenuItem.setVisible(hasExactlyOneModSelected && selectedMod.isPresent()
                            && selectedMod.get().getWikiUrl() != null);
                    }
                }
            }
        });

        // add menu items to the context menu
        tableContextMenu.add(fileNameMenuItem);
        tableContextMenu.addSeparator();
        tableContextMenu.add(checkForUpdateMenuItem);
        tableContextMenu.add(reinstallMenuItem);
        tableContextMenu.addSeparator();
        tableContextMenu.add(enableMenuItem);
        tableContextMenu.add(disableMenuItem);
        tableContextMenu.addSeparator();
        tableContextMenu.add(deleteMenuItem);
        tableContextMenu.add(lastSeparator);
        tableContextMenu.add(showInExplorerMenuItem);
        tableContextMenu.add(openDiscordMenuItem);
        tableContextMenu.add(openSourceMenuItem);
        tableContextMenu.add(openSupportMenuItem);
        tableContextMenu.add(openWebsiteMenuItem);
        tableContextMenu.add(openWikiMenuItem);
    }

    private boolean isBusy() {
        return isLaunchingOrLaunched || scan != null;
    }

    private void updateContextMenuUIState() {
        checkForUpdateMenuItem.setEnabled(!isBusy());
        reinstallMenuItem.setEnabled(!isBusy());
        enableMenuItem.setEnabled(!isBusy());
        disableMenuItem.setEnabled(!isBusy());
        deleteMenuItem.setEnabled(!isBusy());
    }

    @Override
    public void updateUIState() {
        table.setEnabled(scan == null);
        if (isBusy()) {
            table.setTransferHandler(null);
        } else if (!(table.getTransferHandler() instanceof DisableableModsTableTransferHandler)) {
            table.setTransferHandler(new DisableableModsTableTransferHandler(instanceOrServer));
        }
        updateContextMenuUIState();

        boolean hasSomethingSelected = table.getSelectedRowCount() != 0;

        checkForUpdatesSideBarButton.setEnabled(!isBusy() && hasSomethingSelected);
        reinstallSideBarButton.setEnabled(!isBusy() && hasSomethingSelected);
        refreshMetadataSideBarButton.setEnabled(!isBusy() && hasSomethingSelected);
        enableSideBarButton.setEnabled(!isBusy() && hasSomethingSelected);
        disableSideBarButton.setEnabled(!isBusy() && hasSomethingSelected);
        deleteSideBarButton.setEnabled(!isBusy() && hasSomethingSelected);

        if (isLaunchingOrLaunched) {
            checkForUpdatesSideBarButton
                .setToolTipText(GetText.tr("This cannot be done while Minecraft is running"));
            reinstallSideBarButton
                .setToolTipText(GetText.tr("This cannot be done while Minecraft is running"));
            enableSideBarButton
                .setToolTipText(GetText.tr("This cannot be done while Minecraft is running"));
            disableSideBarButton
                .setToolTipText(GetText.tr("This cannot be done while Minecraft is running"));
            deleteSideBarButton
                .setToolTipText(GetText.tr("This cannot be done while Minecraft is running"));
        } else if (hasSomethingSelected) {
            checkForUpdatesSideBarButton
                .setToolTipText(GetText.tr("Check for updates to the selected item/s"));
            reinstallSideBarButton.setToolTipText(
                GetText.tr("Reinstall the selected item/s, choosing which version to install"));
            enableSideBarButton
                .setToolTipText(
                    GetText.tr("Enable the selected item/s for play in the current instance"));
            disableSideBarButton
                .setToolTipText(
                    GetText.tr("Disable the selected item/s for play in the current instance"));
            deleteSideBarButton
                .setToolTipText(
                    GetText.tr("Delete the selected item/s completely from the current instance"));
        } else {
            checkForUpdatesSideBarButton
                .setToolTipText(GetText.tr("Select one or more items in the table to the left"));
            reinstallSideBarButton
                .setToolTipText(GetText.tr("Select one or more items in the table to the left"));
            enableSideBarButton
                .setToolTipText(GetText.tr("Select one or more items in the table to the left"));
            disableSideBarButton
                .setToolTipText(GetText.tr("Select one or more items in the table to the left"));
            deleteSideBarButton
                .setToolTipText(GetText.tr("Select one or more items in the table to the left"));
        }

        if (browser != null) {
            browser.updateActions();
        }
        addFileSideBarButton.setEnabled(!isBusy());
        refreshSideBarButton.setEnabled(!isBusy());
    }
}
