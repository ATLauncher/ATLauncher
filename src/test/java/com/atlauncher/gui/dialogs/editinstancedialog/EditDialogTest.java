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
import com.atlauncher.data.DisableableMod;
import com.atlauncher.data.Instance;
import com.atlauncher.data.InstanceLauncher;
import com.atlauncher.data.Server;
import com.atlauncher.data.Settings;
import com.atlauncher.data.Type;
import com.atlauncher.data.minecraft.JavaRuntimes;
import com.atlauncher.data.minecraft.MinecraftVersion;
import com.atlauncher.data.minecraft.loaders.LoaderVersion;
import com.atlauncher.evnt.manager.MinecraftLaunchManager;
import com.atlauncher.gui.panels.LoadingPanel;
import com.atlauncher.managers.InstanceManager;
import com.atlauncher.managers.ServerManager;
import com.atlauncher.themes.ATLauncherLaf;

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
                verifyFilteredReinstall(opened[0]);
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
                EditDialog.open(server, null);
                EditDialog serverEditor = EditDialog.find(server);
                assertTrue(button(serverEditor, "Manage Plugins").isVisible());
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
                editor.selectModsSection();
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
                editor.selectModsSection();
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
