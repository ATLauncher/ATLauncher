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
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutionException;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.UIManager;

import org.mini2Dx.gettext.GetText;

import com.atlauncher.App;
import com.atlauncher.data.DisableableMod;
import com.atlauncher.data.ModManagement;
import com.atlauncher.managers.LogManager;
import com.atlauncher.utils.ModrinthApi;
import com.atlauncher.utils.OS;
import com.atlauncher.utils.Utils;
import com.atlauncher.workers.BackgroundImageWorker;

final class InstalledProjectPanel extends JPanel {
    private static final int LOGO = BackgroundImageWorker.PROJECT_ICON_SIZE;
    private static final int THUMB = 18;
    private final JTable table;
    private final ModManagement target;
    private final JLabel logo = new JLabel();
    private final JLabel title = new JLabel();
    private final JLabel author = new JLabel();
    private final JLabel version = new JLabel();
    private final JButton curseForge = providerButton("curseforge", GetText.tr("Open on CurseForge"));
    private final JButton modrinth = providerButton("modrinth", GetText.tr("Open on Modrinth"));
    private final JTextArea description = new JTextArea(1, 1);
    private final JScrollPane text = new JScrollPane(description);
    // Keep recently painted icons only. The shared disk cache handles revisits.
    static final class IconCache extends LinkedHashMap<String, ImageIcon> {
        IconCache() {
            super(64, 0.75f, true);
        }

        @Override
        protected boolean removeEldestEntry(Map.Entry<String, ImageIcon> eldest) {
            return size() > 128;
        }
    }

    private final IconCache images = new IconCache();
    private final Map<String, SwingWorker<ImageIcon, Void>> loading = new HashMap<>();
    private final Map<String, String> authors = new HashMap<>();
    private final Timer delay = new Timer(250, e -> fetchAuthor());
    private SwingWorker<String, Void> lookup;
    private DisableableMod selected;
    private boolean scheduled;

    InstalledProjectPanel(JTable table, ModManagement target) {
        super(new BorderLayout(8, 0));
        this.table = table;
        this.target = target;
        setVisible(false);
        setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1, 0, 0, 0, UIManager.getColor("Separator.foreground")),
            BorderFactory.createEmptyBorder(5, 8, 5, 8)));
        logo.setPreferredSize(new Dimension(LOGO, LOGO));
        add(logo, BorderLayout.WEST);

        title.putClientProperty("html.disable", true);
        title.setFont(title.getFont().deriveFont(Font.BOLD, title.getFont().getSize2D() + 2));
        author.putClientProperty("html.disable", true);
        author.setForeground(UIManager.getColor("Label.disabledForeground"));
        Box heading = Box.createHorizontalBox();
        heading.add(title);
        heading.add(Box.createHorizontalStrut(7));
        heading.add(author);
        Box links = Box.createHorizontalBox();
        links.add(curseForge);
        links.add(modrinth);
        curseForge.addActionListener(e -> OS.openWebBrowser(selected.getCurseForgeUrl()));
        modrinth.addActionListener(e -> OS.openWebBrowser(selected.getModrinthUrl()));
        JPanel header = new JPanel(new BorderLayout(6, 0));
        header.add(heading);
        header.add(links, BorderLayout.EAST);
        JPanel details = new JPanel(new BorderLayout(0, 1));
        details.add(header, BorderLayout.NORTH);
        version.putClientProperty("html.disable", true);
        version.setForeground(author.getForeground());
        details.add(version, BorderLayout.SOUTH);
        description.setEditable(false);
        description.setFocusable(false);
        description.setEnabled(false);
        description.setDisabledTextColor(getForeground());
        description.setLineWrap(true);
        description.setWrapStyleWord(true);
        description.setFont(getFont());
        description.setBackground(getBackground());
        description.setBorder(null);
        text.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                updateDescriptionRows();
            }
        });
        text.setBorder(null);
        details.add(text);
        add(details);

        delay.setRepeats(false);
        table.setRowHeight(Math.max(table.getRowHeight(), THUMB + 6));
        table.getColumnModel().getColumn(table.convertColumnIndexToView(2)).setCellRenderer(new NameRenderer());
        table.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                scheduleRefresh();
            }
        });
        table.getModel().addTableModelListener(e -> scheduleRefresh());
        table.getRowSorter().addRowSorterListener(e -> scheduleRefresh());
    }

    private static JButton providerButton(String icon, String label) {
        JButton button = new JButton(new ImageIcon(Utils.getImage(App.THEME.getResourcePath("image/modpack-platform", icon))
            .getScaledInstance(18, 18, java.awt.Image.SCALE_SMOOTH)));
        button.putClientProperty("JButton.buttonType", "toolBarButton");
        button.setToolTipText(label);
        button.getAccessibleContext().setAccessibleName(label);
        return button;
    }

    private DisableableMod project(int row) {
        return (DisableableMod) table.getModel().getValueAt(table.convertRowIndexToModel(row), 0);
    }

    // Sorting, filtering and replacement can all fire before JTable has remapped the selection.
    private void scheduleRefresh() {
        if (!scheduled) {
            scheduled = true;
            SwingUtilities.invokeLater(() -> {
                scheduled = false;
                if (isDisplayable()) {
                    refresh();
                }
            });
        }
    }

    private void refresh() {
        cancelLookup();
        int row = table.getSelectedRow();
        selected = table.getSelectedRowCount() == 1 && row >= 0 && row < table.getRowCount() ? project(row) : null;
        if (selected != null && selected.curseForgeProject == null && selected.modrinthProject == null) {
            selected = null;
        }
        setVisible(selected != null);
        if (selected == null) {
            return;
        }
        int modelRow = table.convertRowIndexToModel(row);
        title.setText((String) table.getModel().getValueAt(modelRow, 2));
        version.setText((String) table.getModel().getValueAt(modelRow, 3));
        curseForge.setVisible(selected.getCurseForgeUrl() != null);
        modrinth.setVisible(selected.getModrinthUrl() != null);
        String url = selected.getIconUrl();
        logo.setVisible(url != null && !url.trim().isEmpty());
        logo.setIcon(image(url));
        description.setText(selected.displayDescription(target));
        description.setCaretPosition(0);
        updateDescriptionRows();
        String byline = selected.curseForgeProject == null ? null : BrowserProject.authors(selected.curseForgeProject);
        if ((byline == null || byline.isEmpty()) && selected.modrinthProject != null) {
            String id = selected.modrinthProject.id;
            byline = authors.get(id);
            if (id != null && !authors.containsKey(id)) {
                delay.restart();
            }
        }
        showAuthor(byline);
    }

    private void updateDescriptionRows() {
        String value = description.getText();
        text.setVisible(!value.isEmpty());
        // Measure against the full width so a previous scrollbar cannot force a second line.
        boolean wraps = value.indexOf('\n') >= 0
            || description.getFontMetrics(description.getFont()).stringWidth(value) > text.getWidth();
        int rows = wraps ? 2 : 1;
        if (description.getRows() != rows) {
            description.setRows(rows);
            text.revalidate();
        }
    }

    private void showAuthor(String name) {
        author.setText(name == null || name.isEmpty() ? "" : GetText.tr("by {0}", name));
    }

    private void fetchAuthor() {
        if (selected == null || selected.modrinthProject == null) {
            return;
        }
        String id = selected.modrinthProject.id;
        lookup = new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() {
                return ModrinthApi.getProjectAuthor(id);
            }

            @Override
            protected void done() {
                if (lookup != this || isCancelled()) {
                    return;
                }
                try {
                    String name = get();
                    authors.put(id, name);
                    showAuthor(name);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException e) {
                    LogManager.logStackTrace("Failed to load Modrinth author", e);
                }
            }
        };
        lookup.execute();
    }

    private void cancelLookup() {
        delay.stop();
        if (lookup != null) {
            lookup.cancel(true);
            lookup = null;
        }
    }

    // Load only painted rows. Repaint after each batch so scrolling never queues the whole pack.
    private ImageIcon image(String url) {
        if (url == null || url.trim().isEmpty() || images.containsKey(url) || loading.containsKey(url)) {
            return images.get(url);
        }
        if (loading.size() < 4) {
            SwingWorker<ImageIcon, Void> worker = new SwingWorker<ImageIcon, Void>() {
                @Override
                protected ImageIcon doInBackground() throws Exception {
                    return BackgroundImageWorker.load(url, LOGO, LOGO, null);
                }

                @Override
                protected void done() {
                    if (isCancelled()) {
                        return;
                    }
                    loading.remove(url);
                    ImageIcon icon = null;
                    try {
                        icon = get();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    } catch (ExecutionException e) {
                        LogManager.debug("Could not load project icon: " + e.getCause());
                    }
                    images.put(url, icon);
                    if (selected != null) {
                        logo.setIcon(image(selected.getIconUrl()));
                    }
                    table.repaint();
                }
            };
            loading.put(url, worker);
            worker.execute();
        }
        return null;
    }

    @Override
    public void removeNotify() {
        cancelLookup();
        loading.values().forEach(worker -> worker.cancel(true));
        loading.clear();
        images.clear();
        logo.setIcon(null);
        super.removeNotify();
    }

    private final class NameRenderer extends TableCellRenderer implements Icon {
        private ImageIcon current;

        NameRenderer() {
            putClientProperty("html.disable", true);
            setIconTextGap(7);
        }

        @Override
        public Component getTableCellRendererComponent(JTable source, Object value, boolean selected,
            boolean focus, int row, int column) {
            super.getTableCellRendererComponent(source, value, selected, focus, row, column);
            current = image(project(row).getIconUrl());
            setIcon(this);
            return this;
        }

        @Override
        public int getIconWidth() {
            return THUMB;
        }

        @Override
        public int getIconHeight() {
            return THUMB;
        }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            if (current != null) {
                Graphics2D copy = (Graphics2D) g.create();
                copy.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                copy.drawImage(current.getImage(), x, y, THUMB, THUMB, c);
                copy.dispose();
            }
        }
    }
}
