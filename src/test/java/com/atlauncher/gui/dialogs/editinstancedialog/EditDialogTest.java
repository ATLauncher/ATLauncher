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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import java.util.function.Predicate;

import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.RowFilter;
import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableRowSorter;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedConstruction;

import com.atlauncher.App;
import com.atlauncher.Data;
import com.atlauncher.Launcher;
import com.atlauncher.data.AddModRestriction;
import com.atlauncher.data.DisableableMod;
import com.atlauncher.data.Instance;
import com.atlauncher.data.InstanceLauncher;
import com.atlauncher.data.MicrosoftAccount;
import com.atlauncher.data.ftb.FTBPackManifest;
import com.atlauncher.data.ftb.FTBPackVersionManifest;
import com.atlauncher.data.modrinth.ModrinthProject;
import com.atlauncher.data.modrinth.ModrinthVersion;
import com.atlauncher.data.modrinth.pack.ModrinthModpackManifest;
import com.atlauncher.data.technic.TechnicModpack;
import com.atlauncher.managers.AccountManager;
import com.atlauncher.viewmodel.impl.InstancesTabViewModel;
import com.atlauncher.data.Server;
import com.atlauncher.data.Settings;
import com.atlauncher.data.Type;
import com.atlauncher.data.curseforge.CurseForgeFile;
import com.atlauncher.data.curseforge.CurseForgeProject;
import com.atlauncher.data.minecraft.JavaRuntimes;
import com.atlauncher.data.minecraft.MinecraftVersion;
import com.atlauncher.data.minecraft.loaders.LoaderVersion;
import com.atlauncher.evnt.manager.MinecraftLaunchManager;
import com.atlauncher.gui.card.ServerCard;
import com.atlauncher.gui.panels.LoadingPanel;
import com.atlauncher.interfaces.NetworkProgressable;
import com.atlauncher.managers.InstanceManager;
import com.atlauncher.managers.ServerManager;
import com.atlauncher.themes.ATLauncherLaf;
import com.atlauncher.utils.CurseForgeApi;
import com.atlauncher.utils.OS;

import io.github.asyncronous.toast.Toaster;

@Tag("ui")
class EditDialogTest {
    @TempDir
    Path directory;

    private final JavaRuntimes runtimes = Data.JAVA_RUNTIMES;
    private final Launcher launcher = App.launcher;
    private final Settings settings = App.settings;
    private final ATLauncherLaf theme = App.THEME;
    private final Toaster toaster = App.TOASTER;
    private JFrame owner;

    @BeforeEach
    void setup() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            Data.JAVA_RUNTIMES = mock(JavaRuntimes.class);
            App.settings = new Settings();
            App.THEME = new ATLauncherLaf();
            App.TOASTER = mock(Toaster.class);
            App.launcher = new Launcher();
            owner = new JFrame();
            App.launcher.setParentFrame(owner);
        });
    }

    @AfterEach
    void restore() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            if (owner != null) {
                owner.dispose();
            }
            Data.JAVA_RUNTIMES = runtimes;
            App.launcher = launcher;
            App.settings = settings;
            App.THEME = theme;
            App.TOASTER = toaster;
        });
    }

    private Instance instance(UUID id, String name) throws Exception {
        return initialise(new Instance(new MinecraftVersion()), id, name);
    }

    private Instance initialise(Instance item, UUID id, String name) throws Exception {
        item.uuid = id;
        item.id = "1.20.1";
        item.ROOT = Files.createDirectories(directory.resolve(name));
        item.launcher = new InstanceLauncher();
        item.launcher.name = name;
        item.launcher.pack = "Minecraft";
        item.launcher.version = item.id;
        item.launcher.vanillaInstance = true;
        return item;
    }

    @Test
    void serializesInstallsAndRecoversAfterFailedDownload() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch started = new CountDownLatch(1);
        CompletableFuture<Integer> completed = new CompletableFuture<>();
        List<Integer> calls = new ArrayList<>();
        Instance target = initialise(new Instance(new MinecraftVersion()) {
            @Override
            public void addFileFromCurseForge(CurseForgeProject project, CurseForgeFile file, NetworkProgressable progress) {
                calls.add(project.id);
                if (project.id == 1) {
                    started.countDown();
                    try {
                        release.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    return;
                }
                DisableableMod added = new DisableableMod();
                added.curseForgeProjectId = project.id;
                added.curseForgeFileId = file.id;
                launcher.mods.add(added);
                completed.complete(file.id);
            }
        }, UUID.randomUUID(), "Browser");
        target.launcher.loaderVersion = new LoaderVersion("0.17", false, "Fabric");
        target.launcher.mods = new ArrayList<>();
        try {
            SwingUtilities.invokeAndWait(() -> {
                InstanceManager.addInstance(target);
                EditDialog.open(target, ModsSection.class);
                EditDialog editor = EditDialog.find(target);
                ModsSection mods = find(editor, ModsSection.class);
                JTabbedPane tabs = find(mods, JTabbedPane.class);
                assertEquals("Installed", tabs.getTitleAt(0));
                assertEquals("Browse", tabs.getTitleAt(1));
                JButton addFile = button(mods, "Add File");
                JButton browse = button(mods, "Browse Mods");
                assertTrue(browse.isEnabled());
                Container sidebar = addFile.getParent();
                assertSame(browse, sidebar.getComponent(sidebar.getComponentZOrder(addFile) + 1));
                assertTrue(button(editor, "Browse Data Packs").isEnabled());
                assertTrue(button(editor, "Browse Resource Packs").isEnabled());
                assertTrue(button(editor, "Browse Shader Packs").isEnabled());
                ContentBrowser browser = find(mods, ContentBrowser.class);
                try (org.mockito.MockedStatic<CurseForgeApi> api = org.mockito.Mockito.mockStatic(CurseForgeApi.class)) {
                    for (int id : new int[] { 1, 1, 2 }) {
                        CurseForgeProject source = new CurseForgeProject();
                        source.id = id;
                        source.name = "Example " + id;
                        source.categories = new ArrayList<>();
                        BrowserProject project = new BrowserProject(source, Type.mods);
                        api.when(() -> CurseForgeApi.getFilesForProject(id)).thenReturn(Arrays.asList(
                            BrowserProjectTest.file(9, target.id, "Fabric"), BrowserProjectTest.file(8, target.id, "Fabric")));
                        editor.installs.enqueue(browser, project,
                            new ContentInstallQueue.Versions(target, project, AddModRestriction.STRICT), 1);
                    }
                }
                assertFalse(button(editor, "Play").isEnabled());
                assertTrue(EditDialog.isInstallingContent(target));
                InstanceActions.run(target, () -> { throw new AssertionError("Concurrent operation"); });
            });
            assertTrue(started.await(5, TimeUnit.SECONDS));
            assertEquals(Arrays.asList(1), calls);
            release.countDown();
            assertEquals(8, completed.get(5, TimeUnit.SECONDS));
            CompletableFuture<Void> idle = new CompletableFuture<>();
            SwingUtilities.invokeAndWait(() -> {
                JButton play = button(EditDialog.find(target), "Play");
                play.addPropertyChangeListener("enabled", e -> idle.complete(null));
                if (play.isEnabled()) {
                    idle.complete(null);
                }
            });
            idle.get(5, TimeUnit.SECONDS);
            assertEquals(Arrays.asList(1, 2), calls);
        } finally {
            release.countDown();
            SwingUtilities.invokeAndWait(() -> {
                EditDialog editor = EditDialog.find(target);
                if (editor != null) {
                    editor.dispose();
                }
                InstanceManager.removeInstance(target);
            });
        }
    }

    @Test
    void installedIconsKeepOnlyRecentlyPaintedThumbnails() {
        InstalledProjectPanel.IconCache cache = new InstalledProjectPanel.IconCache();
        javax.swing.ImageIcon selected = new javax.swing.ImageIcon();
        cache.put("selected", selected);
        for (int i = 0; i < 500; i++) {
            cache.put("project" + i, new javax.swing.ImageIcon());
            assertSame(selected, cache.get("selected"));
        }
        assertEquals(128, cache.size());
        assertFalse(cache.containsKey("project0"));
        assertTrue(cache.containsKey("project499"));
    }

    @Test
    void browseMountsOnlyViewportCardsAndReleasesOldResults() throws Exception {
        Instance target = instance(UUID.randomUUID(), "Virtual");
        target.launcher.mods = new ArrayList<>();
        SwingUtilities.invokeAndWait(() -> {
            InstanceManager.addInstance(target);
            EditDialog.open(target, ModsSection.class);
            EditDialog editor = EditDialog.find(target);
            try {
                ContentBrowser browser = find(find(editor, ModsSection.class), ContentBrowser.class);
                browser.buildControls();
                ((JTabbedPane) browser.getParent()).setSelectedComponent(browser);
                BrowserProject.Page page = new BrowserProject.Page();
                for (int i = 0; i < 500; i++) {
                    page.results.add(new BrowserProject("id" + i, "Project " + i, "Description", null, 100,
                        "slug" + i, "Author", Type.mods));
                }
                browser.appendPage(page, 0);
                editor.validate();
                javax.swing.JScrollPane scroll = find(browser, javax.swing.JScrollPane.class);
                JLabel first = find(browser, JLabel.class, l -> "Project 0".equals(l.getText()));
                assertNotNull(first);
                Container grid = first.getParent().getParent().getParent().getParent();
                assertTrue(grid.getComponentCount() > 1 && grid.getComponentCount() < 40);
                assertNull(find(browser, JLabel.class, l -> "Project 499".equals(l.getText())));
                scroll.getVerticalScrollBar().setValue(scroll.getVerticalScrollBar().getMaximum());
                editor.validate();
                assertFalse(first.isShowing());
                assertNotNull(find(browser, JLabel.class, l -> "Project 499".equals(l.getText())));
                assertTrue(grid.getComponentCount() < 40);
                scroll.getVerticalScrollBar().setValue(0);
                editor.validate();
                assertNotNull(find(browser, JLabel.class, l -> "Project 0".equals(l.getText())));
                browser.cancel();
                assertEquals(0, grid.getComponentCount());
            } finally {
                editor.dispose();
                InstanceManager.removeInstance(target);
            }
        });
    }

    @Test
    void projectLinksFollowSelectedRowAndRefreshedMetadata() throws Exception {
        Instance target = instance(UUID.randomUUID(), "Links");
        SwingUtilities.invokeAndWait(() -> {
            InstanceManager.addInstance(target);
            try {
                EditDialog.open(target, null);
                ModsSection section = find(EditDialog.find(target), ModsSection.class);
                JTable table = find(section, JTable.class);
                DefaultTableModel model = (DefaultTableModel) table.getModel();
                DisableableMod mod = new DisableableMod();
                mod.type = Type.mods;
                mod.file = "alpha.jar";
                model.addRow(new Object[] { new DisableableMod(), true, "Zulu" });
                model.addRow(new Object[] { mod, true, "Alpha" });
                table.setRowSelectionInterval(0, 0);
                assertEquals("Alpha", model.getValueAt(table.convertRowIndexToModel(0), 2));
                verifyProjectLinks(section, false, false);
                mod.curseForgeProjectId = 238222;
                verifyProjectLinks(section, true, false);
                mod.modrinthProject = new ModrinthProject();
                mod.modrinthProject.slug = "jei";
                JPopupMenu both = verifyProjectLinks(section, true, true);
                try (org.mockito.MockedStatic<OS> browser = org.mockito.Mockito.mockStatic(OS.class)) {
                    find(both, JMenuItem.class, item -> "Open on CurseForge".equals(item.getText())).doClick(0);
                    find(both, JMenuItem.class, item -> "Open on Modrinth".equals(item.getText())).doClick(0);
                    browser.verify(() -> OS.openWebBrowser("https://www.curseforge.com/projects/238222"));
                    browser.verify(() -> OS.openWebBrowser("https://modrinth.com/mod/jei"));
                }
                table.addRowSelectionInterval(1, 1);
                verifyProjectLinks(section, false, false);
                table.setRowSelectionInterval(0, 0);
                mod.curseForgeProjectId = null;
                verifyProjectLinks(section, false, true);
            } finally {
                EditDialog.find(target).dispose();
                InstanceManager.removeInstance(target);
            }
        });
    }

    private static JPopupMenu verifyProjectLinks(ModsSection section, boolean curseForge, boolean modrinth) {
        JPopupMenu menu = section.createTableContextMenu();
        assertNull(find(menu, JMenuItem.class, item -> "Open Website".equals(item.getText())));
        assertEquals(curseForge, find(menu, JMenuItem.class, item -> "Open on CurseForge".equals(item.getText())) != null);
        assertEquals(modrinth, find(menu, JMenuItem.class, item -> "Open on Modrinth".equals(item.getText())) != null);
        return menu;
    }

    @Test
    void installedDetailsFollowSortedSingleSelectionOnly() throws Exception {
        Server target = new Server();
        SwingUtilities.invokeAndWait(() -> {
            DisableableMod first = new DisableableMod();
            first.description = "Local description";
            DisableableMod second = new DisableableMod();
            second.curseForgeProject = new CurseForgeProject();
            second.curseForgeProject.id = 238222;
            second.modrinthProject = new ModrinthProject();
            second.modrinthProject.slug = "jei";
            second.curseForgeProject.summary = "Project description";
            com.atlauncher.data.curseforge.CurseForgeAuthor author = new com.atlauncher.data.curseforge.CurseForgeAuthor();
            author.name = "Example team";
            second.curseForgeProject.authors = java.util.Collections.singletonList(author);
            JTable table = new JTable(new Object[][] { { first, true, "Zulu", null }, { second, false, "Alpha", "1.2.3" } },
                new String[] { "Mod", "Enabled", "Name", "Version" });
            table.setAutoCreateRowSorter(true);
            table.removeColumn(table.getColumnModel().getColumn(0));
            table.getRowSorter().toggleSortOrder(2);
            InstalledProjectPanel details = new InstalledProjectPanel(table, target);
            owner.add(table);
            owner.add(details, java.awt.BorderLayout.SOUTH);
            owner.setSize(640, 400);
            owner.setVisible(true);
            assertFalse(details.isVisible());
            table.setRowSelectionInterval(0, 0);
        });
        SwingUtilities.invokeAndWait(() -> {
            InstalledProjectPanel details = find(owner, InstalledProjectPanel.class);
            assertTrue(details.isShowing());
            assertNotNull(find(details, JLabel.class, label -> "Alpha".equals(label.getText())));
            assertNotNull(find(details, JLabel.class, label -> "by Example team".equals(label.getText())));
            JTextArea description = find(details, JTextArea.class);
            assertEquals("Project description", description.getText());
            assertFalse(description.isFocusable());
            assertFalse(description.isEnabled());
            assertNotNull(find(details, JLabel.class, label -> "1.2.3".equals(label.getText())));
            try (org.mockito.MockedStatic<OS> browser = org.mockito.Mockito.mockStatic(OS.class)) {
                find(details, JButton.class, b -> "Open on CurseForge".equals(b.getToolTipText())).doClick(0);
                find(details, JButton.class, b -> "Open on Modrinth".equals(b.getToolTipText())).doClick(0);
                browser.verify(() -> OS.openWebBrowser("https://www.curseforge.com/projects/238222"));
                browser.verify(() -> OS.openWebBrowser("https://modrinth.com/mod/jei"));
            }
            owner.validate();
        });
        SwingUtilities.invokeAndWait(() -> {
            InstalledProjectPanel details = find(owner, InstalledProjectPanel.class);
            assertEquals(1, find(details, JTextArea.class).getRows());
            JTable table = find(owner, JTable.class);
            DisableableMod mod = (DisableableMod) table.getModel().getValueAt(1, 0);
            mod.curseForgeProject.summary = "First line\nSecond line";
            table.getModel().setValueAt(mod, 1, 0);
        });
        SwingUtilities.invokeAndWait(() -> {
            assertEquals(2, find(owner, JTextArea.class).getRows());
            find(owner, JTable.class).addRowSelectionInterval(1, 1);
        });
        SwingUtilities.invokeAndWait(() -> {
            assertFalse(find(owner, InstalledProjectPanel.class).isVisible());
            find(owner, JTable.class).setRowSelectionInterval(1, 1);
        });
        SwingUtilities.invokeAndWait(() -> {
            InstalledProjectPanel details = find(owner, InstalledProjectPanel.class);
            assertFalse(details.isVisible());
            find(owner, JTable.class).clearSelection();
        });
        SwingUtilities.invokeAndWait(() -> assertFalse(find(owner, InstalledProjectPanel.class).isVisible()));
    }

    @Test
    void opensServerEditorForEveryLoader() throws Exception {
        for (String loader : Arrays.asList("Vanilla", "Forge", "NeoForge", "Fabric", "LegacyFabric", "Quilt",
            "Paper", "Purpur")) {
            Server server = new Server();
            server.name = loader;
            server.ROOT = Files.createDirectory(directory.resolve(loader));
            server.minecraftVersion = "1.20.1";
            server.vanillaInstance = true;
            if (!loader.equals("Vanilla")) {
                server.loaderVersion = new LoaderVersion("1", false, loader);
            }
            SwingUtilities.invokeAndWait(() -> {
                ServerManager.addServer(server);
                try {
                    EditDialog.open(server, null);
                    EditDialog editor = EditDialog.find(server);
                    String content = loader.equals("Paper") || loader.equals("Purpur") ? "Plugins" : "Mods";
                    verifyShortcuts(editor, content, "Data Packs");
                    assertEquals(!loader.equals("Vanilla"), button(editor, "Browse " + content).isEnabled());
                    assertNull(button(editor, "Manage Resource Packs"));
                    assertNull(button(editor, "Play"));
                } finally {
                    if (EditDialog.find(server) != null) {
                        EditDialog.find(server).dispose();
                    }
                    ServerManager.removeServer(server);
                }
            });
        }
    }

    @Test
    void externalPacksDispatchUpdateAndReinstallToTheOpenInstance() throws Exception {
        String[][] packs = { { "CurseForge", "Forge" }, { "FTB", "NeoForge" }, { "Modrinth", "Fabric" },
            { "Technic", "LegacyFabric" }, { "TechnicSolder", "Quilt" } };
        for (String[] pack : packs) {
            String source = pack[0];
            List<java.awt.Window> calls = new ArrayList<>();
            Instance target = initialise(new Instance(new MinecraftVersion()) {
                @Override
                public void startReinstall(java.awt.Window parent) {
                    assertTrue(calls.isEmpty());
                    calls.add(parent);
                }

                @Override
                public void update(java.awt.Window parent) {
                    assertEquals(1, calls.size());
                    calls.add(parent);
                }
            }, UUID.randomUUID(), source);
            InstanceLauncher data = target.launcher;
            data.vanillaInstance = false;
            data.isPlayable = true;
            data.loaderVersion = new LoaderVersion("1", false, pack[1]);
            switch (source) {
                case "CurseForge":
                    data.curseForgeProject = new CurseForgeProject();
                    data.curseForgeFile = new CurseForgeFile();
                    break;
                case "FTB":
                    data.ftbPackManifest = new FTBPackManifest();
                    data.ftbPackVersionManifest = new FTBPackVersionManifest();
                    break;
                case "Modrinth":
                    data.modrinthManifest = new ModrinthModpackManifest();
                    data.modrinthVersion = new ModrinthVersion();
                    data.modrinthProject = new ModrinthProject();
                    break;
                default:
                    data.technicModpack = new TechnicModpack();
                    data.technicModpack.solder = source.equals("TechnicSolder") ? "solder" : null;
            }
            try {
                SwingUtilities.invokeAndWait(() -> {
                    InstanceManager.addInstance(target);
                    try (org.mockito.MockedStatic<InstancesTabViewModel> updates =
                        org.mockito.Mockito.mockStatic(InstancesTabViewModel.class)) {
                        updates.when(() -> InstancesTabViewModel.getHasUpdateObservable(target))
                            .thenReturn(io.reactivex.rxjava3.core.Observable.just(true));
                        EditDialog.open(target, null);
                    }
                });
                SwingUtilities.invokeAndWait(() -> {
                    EditDialog editor = EditDialog.find(target);
                    assertEquals(source, target.getPlatformName());
                    assertTrue(button(editor, "Update").isShowing(), source);
                    assertTrue(button(editor, "Reinstall").isShowing(), source);
                    assertTrue(button(editor, "Browse Mods").isEnabled(), source);
                    try (org.mockito.MockedStatic<AccountManager> accounts =
                        org.mockito.Mockito.mockStatic(AccountManager.class)) {
                        accounts.when(AccountManager::getSelectedAccount).thenReturn(mock(MicrosoftAccount.class));
                        button(editor, "Reinstall").doClick(0);
                        button(editor, "Update").doClick(0);
                    }
                    assertEquals(Arrays.asList(editor, editor), calls, source);
                });
            } finally {
                SwingUtilities.invokeAndWait(() -> {
                    if (EditDialog.find(target) != null) {
                        EditDialog.find(target).dispose();
                    }
                    InstanceManager.removeInstance(target);
                });
            }
        }
    }

    @Test
    void vanillaAndModdedServersUseTheSameEditButton() throws Exception {
        Server server = new Server();
        server.name = "Test";
        server.ROOT = directory;
        server.minecraftVersion = "1.20.1";
        server.vanillaInstance = true;
        SwingUtilities.invokeAndWait(() -> {
            assertTrue(button(new ServerCard(server), "Edit").isEnabled());
            server.loaderVersion = new LoaderVersion("0.17", false, "Fabric");
            ServerCard card = new ServerCard(server);
            assertTrue(button(card, "Edit").isEnabled());
            assertNull(button(card, "Add Mods"));
            assertNull(button(card, "Edit Mods"));
        });
    }

    @Test
    void followsReplacementRenameLaunchAndDeletion() throws Exception {
        Instance original = instance(UUID.randomUUID(), "First");
        Instance replacement = instance(original.uuid, "Second");
        replacement.launcher.notes = "New notes";
        replacement.launcher.loaderVersion = new LoaderVersion("21.1", false, "NeoForge");
        Server server = new Server();
        server.name = "Paper";
        server.ROOT = Files.createDirectories(directory.resolve("paper"));
        server.minecraftVersion = "1.20.1";
        server.vanillaInstance = true;
        server.loaderVersion = new LoaderVersion("123", false, "Paper");
        EditDialog[] opened = new EditDialog[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                InstanceManager.addInstance(original);
                EditDialog.open(original, null);
                opened[0] = EditDialog.find(original);
                InformationSection information = find(opened[0], InformationSection.class);
                assertEquals("Now", information.getTimeAgo(Instant.now().minusMillis(100)));
                assertEquals("Now", information.getTimeAgo(Instant.now().plusSeconds(5)));
                assertTrue(button(opened[0], "Install NeoForge").isEnabled());
                assertFalse(button(opened[0], "Browse Mods").isEnabled());
                verifyFilteredReinstall(opened[0]);
                verifyShortcuts(opened[0], "Mods", "Data Packs", "Resource Packs", "Shader Packs");
                InstanceActions.run(original, () -> {
                    InstanceActions.run(original, () -> {
                        throw new AssertionError("Nested operation");
                    });
                    InstanceManager.updateInstance(replacement);
                });
                EditDialog.open(replacement, NotesSection.class);
                assertSame(opened[0], EditDialog.find(replacement));
                assertEquals("New notes", find(opened[0], NotesSection.class).getNotes());
                assertTrue(opened[0].getTitle().contains("Second"));
                assertTrue(button(opened[0], "Remove NeoForge").isEnabled());
                assertFalse(button(opened[0], "Install Forge").isEnabled());
                NotesSection notes = find(opened[0], NotesSection.class);
                find(notes, JTextArea.class).setText("Unsaved draft");
                replacement.launcher.name = "Renamed";
                InstanceManager.updateInstance(replacement);
                replacement.launcher.lastPlayed = Instant.now();
                MinecraftLaunchManager.minecraftLaunched(original, null, mock(Process.class));
            });
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(opened[0].getTitle().contains("Renamed"));
                assertEquals("Unsaved draft", find(opened[0], NotesSection.class).getNotes());
                assertFalse(button(opened[0], "Remove NeoForge").isEnabled());
                InstanceActions.run(replacement, () -> { throw new AssertionError("Operation while running"); });
                assertTrue(button(opened[0], "End Process").isVisible());
                MinecraftLaunchManager.minecraftClosed(original);
            });
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(button(opened[0], "Remove NeoForge").isEnabled());
                InstanceManager.removeInstance(replacement);
                opened[0].saveNotes();
                assertEquals("New notes", replacement.launcher.notes);
            });
            SwingUtilities.invokeAndWait(() -> {
                assertNull(EditDialog.find(original));
                assertFalse(Files.exists(replacement.ROOT));
                ServerManager.addServer(server);
                ServerCard card = new ServerCard(server);
                card.onRelocalization();
                assertNull(button(card, "Add Plugins"));
                assertNull(button(card, "Edit Plugins"));
                button(card, "Edit").doClick();
                EditDialog serverEditor = EditDialog.find(server);
                InformationSection info = find(serverEditor, InformationSection.class);
                assertNotNull(find(info, JLabel.class, label -> "0".equals(label.getText())));
                assertNotNull(find(info, JLabel.class, label -> "Never".equals(label.getText())));
                assertNotNull(find(info, JLabel.class, label -> "Unknown".equals(label.getText())));
                assertNull(find(info, JLabel.class, label -> "Total Time Played: ".equals(label.getText())));
                server.numLaunches = 3;
                server.lastLaunched = Instant.now();
                server.createdAt = Instant.now().minusSeconds(3600);
                info.updateUIState();
                assertNotNull(find(info, JLabel.class, label -> "3".equals(label.getText())));
                assertNull(find(info, JLabel.class, label -> "Never".equals(label.getText())));
                assertNull(find(info, JLabel.class, label -> "Unknown".equals(label.getText())));
                assertNull(button(serverEditor, "Manage Mods"));
                assertNull(button(serverEditor, "Manage Resource Packs"));
                verifyShortcuts(serverEditor, "Plugins", "Data Packs");
                assertTrue(button(serverEditor, "Browse Plugins").isEnabled());
                assertNull(button(serverEditor, "Browse Data Packs"));
                assertNull(button(serverEditor, "Manage Shader Packs"));
                assertNull(button(serverEditor, "Play"));
                assertNull(button(serverEditor, "Install NeoForge"));
                ServerManager.removeServer(server);
            });
            SwingUtilities.invokeAndWait(() -> {
                assertNull(EditDialog.find(server));
            });
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                MinecraftLaunchManager.minecraftClosed(original);
                EditDialog editor = EditDialog.find(original);
                if (editor != null) {
                    editor.dispose();
                }
                EditDialog serverEditor = EditDialog.find(server);
                if (serverEditor != null) {
                    serverEditor.dispose();
                }
                ServerManager.removeServer(server);
                InstanceManager.removeInstance(original);
                InstanceManager.removeInstance(replacement);
            });
        }
    }

    @Test
    void preloadsContentAndSharesAnInFlightScanAcrossTabChanges() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        CompletableFuture<Boolean> scanningOnEdt = new CompletableFuture<>();
        CompletableFuture<Integer> loaded = new CompletableFuture<>();
        CompletableFuture<Void> resourcesReady = new CompletableFuture<>();
        CountDownLatch otherTabs = new CountDownLatch(3);
        AtomicInteger modScans = new AtomicInteger();
        Instance target = initialise(new Instance(new MinecraftVersion()) {
            @Override
            public List<Path> getModPathsFromFilesystem(List<Path> paths) {
                if (!paths.contains(ROOT.resolve("mods"))) {
                    otherTabs.countDown();
                    return super.getModPathsFromFilesystem(paths);
                }
                modScans.incrementAndGet();
                scanningOnEdt.complete(SwingUtilities.isEventDispatchThread());
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return super.getModPathsFromFilesystem(paths);
            }
        }, UUID.randomUUID(), "Large");
        Path jar = Files.createDirectory(target.ROOT.resolve("mods")).resolve("example.jar");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
            zip.putNextEntry(new ZipEntry("fabric.mod.json"));
            zip.write("{\"name\":\"Example\",\"version\":\"1.0\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        target.launcher.mods.add(DisableableMod.generateMod(jar.toFile(), Type.mods, true));
        try {
            SwingUtilities.invokeAndWait(() -> {
                InstanceManager.addInstance(target);
                EditDialog.open(target, null);
            });
            assertFalse(scanningOnEdt.get(10, TimeUnit.SECONDS));
            assertTrue(otherTabs.await(10, TimeUnit.SECONDS));
            SwingUtilities.invokeAndWait(() -> {
                EditDialog editor = EditDialog.find(target);
                button(editor, "Manage Mods").doClick(0);
                ModsSection section = find(editor, ModsSection.class);
                assertTrue(find(section, LoadingPanel.class).isShowing());
                assertFalse(find(section, JTable.class).isShowing());
                section.whenLoaded(() -> loaded.complete(find(section, JTable.class).getRowCount()));
                JTable resources = find(find(editor, ResourcePacksSection.class), JTable.class);
                if (resources.isEnabled()) {
                    resourcesReady.complete(null);
                } else {
                    resources.addPropertyChangeListener("enabled", e -> resourcesReady.complete(null));
                }
            });
            resourcesReady.get(10, TimeUnit.SECONDS);
            SwingUtilities.invokeAndWait(() -> {
                assertFalse(loaded.isDone());
                EditDialog editor = EditDialog.find(target);
                editor.selectSection(ResourcePacksSection.class);
                ResourcePacksSection resources = find(editor, ResourcePacksSection.class);
                assertTrue(find(resources, JTable.class).isShowing());
                assertNull(find(resources, LoadingPanel.class));
                button(editor, "Manage Mods").doClick(0);
                assertTrue(find(find(editor, ModsSection.class), LoadingPanel.class).isShowing());
            });
            release.countDown();
            assertEquals(1, loaded.get(10, TimeUnit.SECONDS));
            SwingUtilities.invokeAndWait(() -> {
                JTable table = find(find(EditDialog.find(target), ModsSection.class), JTable.class);
                assertTrue(table.isShowing());
                assertEquals(1, modScans.get());
                assertEquals("Example", table.getModel().getValueAt(0, 2));
                assertEquals("1.0", table.getModel().getValueAt(0, 3));
            });
        } finally {
            release.countDown();
            SwingUtilities.invokeAndWait(() -> {
                EditDialog dialog = EditDialog.find(target);
                if (dialog != null) {
                    dialog.dispose();
                }
                InstanceManager.removeInstance(target);
            });
        }
    }

    private static void verifyFilteredReinstall(EditDialog editor) {
        ModsSection mods = find(editor, ModsSection.class);
        JTable table = find(mods, JTable.class);
        DefaultTableModel model = (DefaultTableModel) table.getModel();
        DisableableMod first = new DisableableMod();
        DisableableMod second = new DisableableMod();
        model.addRow(new Object[] { first, true, "First" });
        model.addRow(new Object[] { second, false, "Second" });
        TableRowSorter<DefaultTableModel> sorter = new TableRowSorter<>(model);
        table.setRowSorter(sorter);
        sorter.setRowFilter(RowFilter.regexFilter("First", 2));
        assertEquals(1, table.getRowCount());
        List<Object> requests = new ArrayList<>();
        try (MockedConstruction<CheckForUpdatesDialog> dialogs = mockConstruction(CheckForUpdatesDialog.class,
            (dialog, context) -> requests.add(context.arguments().get(2)))) {
            mods.reinstallAllMods();
            assertEquals(1, dialogs.constructed().size());
            assertEquals(Arrays.asList(first, second), requests.get(0));
        }
    }

    private static void verifyShortcuts(EditDialog editor, String... titles) {
        JTabbedPane tabs = find(editor, JTabbedPane.class);
        for (int i = 0; i < titles.length; i++) {
            tabs.setSelectedIndex(0);
            assertEquals(titles[i], tabs.getTitleAt(i + 1));
            button(editor, "Manage " + titles[i]).doClick(0);
            assertEquals(i + 1, tabs.getSelectedIndex());
        }
        tabs.setSelectedIndex(0);
    }

    private static JButton button(Container root, String text) {
        return find(root, JButton.class, button -> text.equals(button.getText()));
    }

    private static <T> T find(Container root, Class<T> type) {
        return find(root, type, component -> true);
    }

    private static <T> T find(Container root, Class<T> type, Predicate<T> predicate) {
        for (Component child : root.getComponents()) {
            if (type.isInstance(child) && predicate.test(type.cast(child))) {
                return type.cast(child);
            }
            if (child instanceof Container) {
                T found = find((Container) child, type, predicate);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}
