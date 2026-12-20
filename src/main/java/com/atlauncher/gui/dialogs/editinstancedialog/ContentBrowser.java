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
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import java.util.function.Supplier;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

import org.mini2Dx.gettext.GetText;

import com.atlauncher.App;
import com.atlauncher.constants.Constants;
import com.atlauncher.data.DisableableMod;
import com.atlauncher.data.ModManagement;
import com.atlauncher.utils.Utils;
import com.atlauncher.data.ModPlatform;
import com.atlauncher.data.Type;
import com.atlauncher.gui.dialogs.ContentSearch;
import com.atlauncher.gui.panels.LoadingPanel;
import com.atlauncher.managers.ConfigManager;
import com.atlauncher.managers.LogManager;
import com.atlauncher.utils.ComboItem;
import com.atlauncher.utils.OS;
import com.atlauncher.workers.BackgroundImageWorker;
import com.formdev.flatlaf.icons.FlatSearchIcon;
import com.formdev.flatlaf.icons.FlatTreeExpandedIcon;

final class ContentBrowser extends JPanel {
    final ModManagement target;
    private final EditDialog editor;
    private final Type type;
    private final String section;
    private final JPanel providers = new JPanel(new GridLayout(1, 0));
    private final ButtonGroup group = new ButtonGroup();
    private final java.util.Map<ModPlatform, JToggleButton> buttons = new java.util.EnumMap<>(ModPlatform.class);
    private ModPlatform platform;
    private final JComboBox<ComboItem<String>> sort = new JComboBox<>();
    private final JComboBox<ComboItem<String>> category = new JComboBox<>();
    private final JTextField search = new JTextField();
    private final JCheckBox hide = new JCheckBox(GetText.tr("Hide installed"));
    private final JButton tail = new JButton();
    private boolean more;
    private int loadedHeight;
    private final java.util.Set<String> seen = new java.util.HashSet<>();
    private final JLabel notice = new JLabel();
    private final JButton recommended = new JButton();
    private final JLabel summary = new JLabel();
    private final JPanel grid = new JPanel(null) {
        @Override
        public void doLayout() {
            renderViewport();
        }
    };
    private final List<Entry> filtered = new ArrayList<>();
    private final Map<Entry, Row> mounted = new HashMap<>();
    private int[] offsets = { 0 };
    private int cardHeight;
    private int columns = 1;
    private final JPanel results = new JPanel(new BorderLayout());
    private final JScrollPane scroll = new JScrollPane(results);
    private final CardLayout cards = new CardLayout();
    private final JPanel body = new JPanel(cards);
    private final JLabel message = new JLabel("", SwingConstants.CENTER);
    private final JButton alternative = new JButton();
    private final Timer debounce = new Timer(350, e -> search(0));
    private final List<Entry> rows = new ArrayList<>();
    private final Map<String, String> feedback = new HashMap<>();
    private SwingWorker<?, ?> request;
    private SwingWorker<?, ?> categories;
    private boolean initialized;
    private boolean updating;
    private int page;

    ContentBrowser(EditDialog editor, ModManagement target, Type type, String section) {
        super(new BorderLayout(0, 6));
        this.editor = editor;
        this.target = target;
        this.type = type;
        this.section = section;
        setBorder(BorderFactory.createEmptyBorder(8, 6, 0, 6));
    }

    private void addProvider(ModPlatform host, String icon) {
        JToggleButton button = new JToggleButton(host.toString(),
            new javax.swing.ImageIcon(Utils.getImage(App.THEME.getResourcePath("image/modpack-platform", icon))
                .getScaledInstance(18, 18, java.awt.Image.SCALE_SMOOTH)));
        button.setMargin(new java.awt.Insets(3, 8, 3, 8));
        button.addActionListener(e -> switchProvider(host));
        buttons.put(host, button);
        group.add(button);
        providers.add(button);
        if (platform == null || host == App.settings.defaultModPlatform) {
            platform = host;
            button.setSelected(true);
        }
    }

    private ModPlatform otherProvider() {
        return platform == ModPlatform.CURSEFORGE ? ModPlatform.MODRINTH : ModPlatform.CURSEFORGE;
    }

    private void switchProvider(ModPlatform host) {
        if (platform == host) {
            return;
        }
        platform = host;
        buttons.get(host).setSelected(true);
        if (search.getText().contains("://")) {
            search.setText("");
        }
        configure();
        search(0);
    }

    void activate() {
        if (initialized) {
            displayRows();
            return;
        }
        buildControls();
        configure();
        search(0);
    }

    void buildControls() {
        initialized = true;
        if (ConfigManager.getConfigItem("platforms.curseforge.modsEnabled", true)) {
            addProvider(ModPlatform.CURSEFORGE, "curseforge");
        }
        if (ConfigManager.getConfigItem("platforms.modrinth.modsEnabled", true)) {
            addProvider(ModPlatform.MODRINTH, "modrinth");
        }
        JPanel toolbar = new JPanel(new BorderLayout(8, 6));
        search.putClientProperty("JTextField.leadingIcon", new FlatSearchIcon());
        search.putClientProperty("JTextField.placeholderText", GetText.tr("Search or paste a project URL"));
        search.putClientProperty("JTextField.showClearButton", true);
        toolbar.add(providers, BorderLayout.WEST);
        toolbar.add(search, BorderLayout.CENTER);
        JButton refresh = new JButton(GetText.tr("Refresh"));
        refresh.addActionListener(e -> search(0));
        toolbar.add(refresh, BorderLayout.EAST);
        JPanel filters = new JPanel(new FlowLayout(FlowLayout.LEADING, 4, 0));
        filters.add(new JLabel(GetText.tr("Sort by")));
        filters.add(sort);
        // Size the closed field only. FlatLaf needs the actual items to measure the popup.
        category.setPrototypeDisplayValue(new ComboItem<>(null, "Adventure & RPG"));
        category.setPreferredSize(category.getPreferredSize());
        category.setPrototypeDisplayValue(null);
        filters.add(category);
        filters.add(hide);
        JPanel filterBar = new JPanel(new BorderLayout(6, 0));
        filterBar.add(filters, BorderLayout.WEST);
        summary.setHorizontalAlignment(SwingConstants.RIGHT);
        summary.setFont(summary.getFont().deriveFont(Font.BOLD));
        filterBar.add(summary, BorderLayout.CENTER);
        toolbar.add(filterBar, BorderLayout.SOUTH);
        toolbar.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0,
            UIManager.getColor("Separator.foreground")), BorderFactory.createEmptyBorder(0, 0, 7, 0)));
        add(toolbar, BorderLayout.NORTH);

        JPanel feed = new JPanel(new BorderLayout());
        feed.add(recommended, BorderLayout.NORTH);
        feed.add(grid, BorderLayout.CENTER);
        feed.add(tail, BorderLayout.SOUTH);
        results.add(feed, BorderLayout.NORTH);
        tail.setVisible(false);
        tail.addActionListener(e -> search(page + 1));
        scroll.getViewport().addChangeListener(e -> {
            renderViewport();
            loadMoreIfNeeded();
        });
        scroll.setBorder(null);
        scroll.getVerticalScrollBar().setUnitIncrement(32);
        scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.getViewport().addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                int count = Math.max(1, scroll.getViewport().getWidth() / 570);
                if (columns != count) {
                    columns = count;
                    layoutRows();
                }
            }
        });
        body.add(scroll, "results");
        body.add(new LoadingPanel(GetText.tr("Searching...")), "loading");
        JPanel empty = new JPanel();
        empty.setLayout(new BoxLayout(empty, BoxLayout.Y_AXIS));
        empty.add(Box.createVerticalGlue());
        message.setAlignmentX(CENTER_ALIGNMENT);
        empty.add(message);
        empty.add(Box.createVerticalStrut(12));
        alternative.setAlignmentX(CENTER_ALIGNMENT);
        empty.add(alternative);
        empty.add(Box.createVerticalGlue());
        body.add(empty, "empty");
        add(body, BorderLayout.CENTER);

        notice.setForeground(UIManager.getColor("yellow"));
        add(notice, BorderLayout.SOUTH);
        alternative.addActionListener(e -> switchProvider(otherProvider()));
        hide.addActionListener(e -> displayRows());
        sort.addActionListener(e -> filterChanged());
        category.addActionListener(e -> filterChanged());
        debounce.setRepeats(false);
        search.addActionListener(e -> search(0));
        search.putClientProperty("JTextField.clearCallback", (Runnable) () -> search.setText(""));
        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void changedUpdate(DocumentEvent e) { changed(); }
            @Override
            public void insertUpdate(DocumentEvent e) { changed(); }
            @Override
            public void removeUpdate(DocumentEvent e) { changed(); }
            private void changed() {
                // Ignore stale responses immediately, but keep the current cards visible while typing.
                cancelSearch();
                debounce.restart();
            }
        });
    }

    private void filterChanged() {
        if (!updating) {
            search(0);
        }
    }

    private void configure() {
        updating = true;
        boolean curse = platform == ModPlatform.CURSEFORGE;
        String text = ConfigManager.getConfigItem(curse ? "platforms.curseforge.message" : "platforms.modrinth.message", null);
        if (curse && type == Type.plugins && (text == null || text.isEmpty())) {
            text = GetText.tr("Showing Bukkit plugins for all Minecraft versions. Check compatibility before installing.");
        }
        notice.setText(text);
        notice.setVisible(text != null && !text.isEmpty());
        updateRecommendation();
        sort.removeAllItems();
        sort.addItem(new ComboItem<>(curse ? "Relevancy" : "relevance", GetText.tr("Relevance")));
        if (curse) {
            sort.addItem(new ComboItem<>("Popularity", GetText.tr("Popularity")));
        }
        sort.addItem(new ComboItem<>(curse ? "Last Updated" : "updated", GetText.tr("Last Updated")));
        sort.addItem(new ComboItem<>(curse ? "Total Downloads" : "downloads", GetText.tr("Total Downloads")));
        sort.addItem(new ComboItem<>(curse ? "Creation Date" : "newest", GetText.tr("Newest")));
        category.removeAllItems();
        category.addItem(new ComboItem<>(null, GetText.tr("All Categories")));
        category.setEnabled(false);
        if (categories != null) {
            categories.cancel(true);
        }
        categories = run(() -> ContentSearch.categories(curse, section), items -> {
            updating = true;
            items.forEach(category::addItem);
            category.setEnabled(!items.isEmpty());
            updating = false;
        }, () -> category.setEnabled(false));
        updating = false;
    }

    private void updateRecommendation() {
        recommended.setVisible(false);
        if (type != Type.mods || target.getLoaderVersion() == null || !search.getText().trim().isEmpty()) {
            return;
        }
        boolean curse = platform == ModPlatform.CURSEFORGE;
        if (target.isForgeLikeAndHasInstalledSinytraConnector()) {
            recommend("Forgified Fabric API", Constants.CURSEFORGE_FORGIFIED_FABRIC_API_MOD_ID,
                Constants.MODRINTH_FORGIFIED_FABRIC_API_MOD_ID, "forgified-fabric-api", curse);
        } else if (target.getLoaderVersion().isFabric()) {
            recommend("Fabric API", Constants.CURSEFORGE_FABRIC_MOD_ID, Constants.MODRINTH_FABRIC_MOD_ID,
                "fabric-api", curse);
        } else if (target.getLoaderVersion().isLegacyFabric()) {
            recommend("Legacy Fabric API", Constants.CURSEFORGE_LEGACY_FABRIC_MOD_ID,
                Constants.MODRINTH_LEGACY_FABRIC_MOD_ID, "legacy-fabric-api", curse);
        } else if (target.getLoaderVersion().isQuilt() && !curse) {
            recommend("Quilt Standard Libraries", -1, Constants.MODRINTH_QSL_MOD_ID, "", false);
        }
    }

    private void recommend(String name, int curseId, String modrinthId, String slug, boolean curse) {
        if (target.getMods().stream().anyMatch(mod -> Integer.valueOf(curseId).equals(mod.curseForgeProjectId)
            || (mod.modrinthProject != null && modrinthId.equals(mod.modrinthProject.id)))) {
            return;
        }
        for (java.awt.event.ActionListener listener : recommended.getActionListeners()) {
            recommended.removeActionListener(listener);
        }
        recommended.setText(GetText.tr("Recommended for {0}", target.getLoaderVersion().type) + "  \u00b7  " + name);
        recommended.setToolTipText(GetText.tr("Recommended for {0}", target.getLoaderVersion().type));
        recommended.addActionListener(e -> search.setText(curse ? "https://www.curseforge.com/minecraft/mc-mods/" + slug
            : "https://modrinth.com/mod/" + modrinthId));
        recommended.setVisible(true);
    }

    private void cancelSearch() {
        debounce.stop();
        if (request != null) {
            request.cancel(true);
            request = null;
        }
        more = false;
    }

    private void resetResults() {
        cancelSearch();
        filtered.clear();
        rows.clear();
        layoutRows();
        seen.clear();
        tail.setVisible(false);
        summary.setText("");
        cards.show(body, "loading");
    }

    void cancel() {
        resetResults();
        if (categories != null) {
            categories.cancel(true);
        }
    }

    private void loadMoreIfNeeded() {
        if (!more || request != null || !isShowing() || debounce.isRunning()) {
            return;
        }
        // Layout can still report the previous page's height while new rows are being added.
        if (filtered.isEmpty() || scroll.getViewport().getViewRect().getMaxY() >= loadedHeight - 220) {
            search(page + 1);
        }
    }

    private void search(int number) {
        if (number == 0) {
            resetResults();
        } else {
            more = false;
            tail.setText(GetText.tr("Loading more..."));
            tail.setEnabled(false);
            tail.setVisible(true);
        }
        String query = search.getText().trim();
        updateRecommendation();
        BrowserProject.Link link;
        try {
            link = query.contains("://") ? new BrowserProject.Link(query) : null;
        } catch (IllegalArgumentException e) {
            empty(GetText.tr("Paste a CurseForge or Modrinth project URL."), false);
            return;
        }
        if (link != null && platform != link.platform) {
            if (buttons.size() < 2) {
                empty(GetText.tr("This platform is disabled."), false);
                return;
            }
            platform = link.platform;
            buttons.get(platform).setSelected(true);
            configure();
        }
        ModPlatform host = platform;
        String order = sort.getItemAt(sort.getSelectedIndex()).getValue();
        String filter = category.getItemAt(category.getSelectedIndex()).getValue();
        request = run(() -> BrowserProject.Page.search(target, type, section, host, query, number, order, filter, link),
            found -> {
                request = null;
                page = number;
                if (found.results.isEmpty() && number == 0) {
                    empty(found.message == null ? GetText.tr("No matching projects for {0}.", compatibility())
                        : found.message, link == null);
                    return;
                }
                appendPage(found, number);
            }, () -> {
                request = null;
                if (number == 0) {
                    empty(GetText.tr("Search failed. Refresh to try again."), link == null);
                } else {
                    cards.show(body, "results");
                    tail.setText(GetText.tr("Could not load more. Retry"));
                    tail.setEnabled(true);
                }
            });
    }

    void appendPage(BrowserProject.Page found, int number) {
        int before = rows.size();
        for (BrowserProject project : found.results) {
            if (seen.add(project.key)) {
                rows.add(new Entry(project));
            }
        }
        tail.setVisible(false);
        if (number == 0) {
            scroll.getViewport().setViewPosition(new java.awt.Point());
        }
        displayRows();
        more = found.more && rows.size() > before;
        if (more && filtered.isEmpty()) {
            cards.show(body, "loading");
        }
    }

    // Keep the data and selected version when a card scrolls out of the viewport.
    private static final class Entry {
        final BrowserProject project;
        ContentInstallQueue.Versions available;
        int selection;
        int extraHeight;

        Entry(BrowserProject project) {
            this.project = project;
        }
    }

    private void layoutRows() {
        if (cardHeight == 0 && !filtered.isEmpty()) {
            Entry first = filtered.get(0);
            Row sample = mounted.computeIfAbsent(first, Row::new);
            cardHeight = sample.getPreferredSize().height;
        }
        int lines = (filtered.size() + columns - 1) / columns;
        offsets = new int[lines + 1];
        for (int i = 0; i < filtered.size(); i++) {
            int line = i / columns;
            offsets[line + 1] = Math.max(offsets[line + 1],
                offsets[line] + cardHeight + filtered.get(i).extraHeight);
        }
        loadedHeight = offsets[lines];
        grid.setPreferredSize(new Dimension(0, loadedHeight));
        renderViewport();
        grid.revalidate();
        grid.repaint();
    }

    private void renderViewport() {
        if (filtered.isEmpty()) {
            mounted.values().forEach(Row::cancel);
            mounted.clear();
            if (grid.getComponentCount() > 0) {
                grid.removeAll();
            }
            return;
        }
        java.awt.Rectangle view = scroll.getViewport().getViewRect();
        int top = Math.max(0, view.y - grid.getY());
        int line = java.util.Arrays.binarySearch(offsets, top);
        int first = Math.max(0, (line < 0 ? -line - 2 : line) - 1);
        int end = first;
        while (end < offsets.length - 1 && offsets[end] <= top + view.height) {
            end++;
        }
        // Buffer one line on each side, including expanded version pickers.
        int limit = Math.min(filtered.size(), (end + 1) * columns);
        List<Entry> visible = filtered.subList(first * columns, limit);
        boolean changed = mounted.entrySet().removeIf(item -> {
            if (visible.contains(item.getKey())) {
                return false;
            }
            item.getValue().cancel();
            grid.remove(item.getValue());
            return true;
        });
        for (int i = first * columns; i < limit; i++) {
            Row row = mounted.computeIfAbsent(filtered.get(i), Row::new);
            if (row.getParent() != grid) {
                grid.add(row);
                changed = true;
            }
            int col = i % columns;
            int y = i / columns;
            int x = grid.getWidth() * col / columns;
            row.setDivider(col != 0);
            row.setBounds(x, offsets[y], grid.getWidth() * (col + 1) / columns - x, offsets[y + 1] - offsets[y]);
        }
        if (changed) {
            grid.revalidate();
            grid.repaint();
        }
    }

    private String compatibility() {
        return "Minecraft " + target.getMinecraftVersion() + (target.getLoaderVersion() == null ? ""
            : " \u00b7 " + target.getLoaderVersion().type);
    }

    String incompatible() {
        return GetText.tr("No compatible version for {0}.", compatibility());
    }

    private void empty(String text, boolean allowSwitch) {
        message.setText(text);
        alternative.setVisible(allowSwitch && buttons.size() > 1);
        if (alternative.isVisible()) {
            alternative.setText(GetText.tr("Search {0}", otherProvider()));
        }
        cards.show(body, "empty");
    }

    private void displayRows() {
        if (!initialized) {
            return;
        }
        updateRecommendation();
        if (rows.isEmpty()) {
            return;
        }
        filtered.clear();
        for (Entry entry : rows) {
            if (!hide.isSelected() || entry.project.installed(target) == null) {
                filtered.add(entry);
            }
        }
        layoutRows();
        mounted.values().forEach(Row::update);
        summary.setText(GetText.tr("{0} shown", filtered.size()) + "  \u00b7  " + compatibility());
        if (filtered.isEmpty() && !more && !tail.isVisible()) {
            empty(GetText.tr("All matching projects are installed."), false);
        } else {
            cards.show(body, "results");
        }

        SwingUtilities.invokeLater(this::loadMoreIfNeeded);
    }

    void updateActions() {
        if (initialized && isShowing()) {
            mounted.values().forEach(Row::update);
        }
    }

    void progress(BrowserProject project, String text) {
        feedback.put(project.key, text);
        updateActions();
    }

    void finished(BrowserProject project, String error) {
        if (error == null) {
            feedback.remove(project.key);
        } else {
            feedback.put(project.key, error);
            if (!isShowing() || rows.stream().noneMatch(row -> row.project.key.equals(project.key))) {
                App.TOASTER.pop(project.name + " - " + error);
            }
        }
        displayRows();
    }

    private static <T> SwingWorker<T, Void> run(Supplier<T> work, Consumer<T> success, Runnable failure) {
        SwingWorker<T, Void> task = new SwingWorker<T, Void>() {
            @Override
            protected T doInBackground() {
                return work.get();
            }

            @Override
            protected void done() {
                if (isCancelled()) {
                    return;
                }
                try {
                    success.accept(get());
                } catch (ExecutionException | InterruptedException e) {
                    LogManager.logStackTrace(e);
                    failure.run();
                }
            }
        };
        task.execute();
        return task;
    }

    private final class Row extends JPanel {
        final BrowserProject project;
        final JButton install = new JButton();
        final JButton choose = new JButton(new FlatTreeExpandedIcon());
        final JLabel status = new JLabel();
        final JTextArea description = new JTextArea(2, 1);
        final JPanel details = new JPanel(new BorderLayout(3, 2));
        final JPanel footer = new JPanel(new BorderLayout(0, 3));
        final JPanel actions = new JPanel(new BorderLayout(0, 6));
        final JComboBox<Object> versions = new JComboBox<>();
        BackgroundImageWorker image;
        SwingWorker<?, ?> lookup;

        @Override
        public Dimension getPreferredSize() {
            // Share the viewport equally across columns, but expand only the row with a picker.
            return new Dimension(0, super.getPreferredSize().height);
        }

        private final Entry entry;
        private boolean divider;

        void setDivider(boolean show) {
            if (getBorder() == null || divider != show) {
                divider = show;
                setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, show ? 1 : 0, 1, 0, UIManager.getColor("Separator.foreground")),
                    BorderFactory.createEmptyBorder(8, 10, 8, 10)));
            }
        }

        Row(Entry entry) {
            super(new BorderLayout(10, 0));
            this.entry = entry;
            this.project = entry.project;
            setDivider(false);
            JLabel logo = new JLabel();
            logo.setPreferredSize(new Dimension(46, 46));
            if (project.icon != null && !project.icon.isEmpty()) {
                image = new BackgroundImageWorker(logo, project.icon, 46, 46);
                image.execute();
            }
            add(logo, BorderLayout.WEST);
            JLabel title = new JLabel(project.name);
            title.putClientProperty("html.disable", true);
            title.setFont(title.getFont().deriveFont(Font.BOLD, title.getFont().getSize2D() + 2));
            Box heading = Box.createHorizontalBox();
            heading.add(title);
            if (project.author != null && !project.author.isEmpty()) {
                JLabel author = new JLabel(GetText.tr("by {0}", project.author));
                author.putClientProperty("html.disable", true);
                author.setForeground(UIManager.getColor("Label.disabledForeground"));
                author.setMinimumSize(new Dimension(0, author.getPreferredSize().height));
                heading.add(Box.createHorizontalStrut(7));
                heading.add(author);
            }
            details.add(heading, BorderLayout.NORTH);
            ((javax.swing.text.DefaultCaret) description.getCaret()).setUpdatePolicy(javax.swing.text.DefaultCaret.NEVER_UPDATE);
            description.setText(project.description);
            description.setFocusable(false);
            description.setLineWrap(true);
            description.setWrapStyleWord(true);
            description.setEditable(false);
            description.setOpaque(false);
            description.setBorder(null);
            description.setMargin(new java.awt.Insets(0, 0, 0, 0));
            description.setFont(getFont());
            description.setPreferredSize(new Dimension(1, getFontMetrics(getFont()).getHeight() * 2));
            details.add(description, BorderLayout.CENTER);
            versions.setRenderer(new javax.swing.DefaultListCellRenderer() {
                @Override
                public java.awt.Component getListCellRendererComponent(javax.swing.JList<?> list, Object value,
                    int index, boolean selected, boolean focus) {
                    super.getListCellRendererComponent(list, value, index, selected, focus);
                    putClientProperty("html.disable", true);
                    if (ContentInstallQueue.Versions.matches(value, project.installed(target))) {
                        setText(GetText.tr("Installed") + "  -  " + value);
                        setFont(getFont().deriveFont(Font.BOLD));
                    }
                    return this;
                }
            });
            if (entry.available != null) {
                entry.available.choices().forEach(versions::addItem);
                versions.setSelectedIndex(entry.selection);
                footer.add(versions, BorderLayout.CENTER);
            }
            versions.addActionListener(e -> {
                entry.selection = versions.getSelectedIndex();
                update();
            });
            footer.add(status, BorderLayout.SOUTH);
            details.add(footer, BorderLayout.SOUTH);
            add(details, BorderLayout.CENTER);
            JPanel split = new JPanel(new BorderLayout());
            install.setText(GetText.tr("Install"));
            install.setFont(install.getFont().deriveFont(Font.BOLD));
            install.setMargin(new java.awt.Insets(5, 12, 5, 12));
            choose.setToolTipText(GetText.tr("Choose version"));
            choose.getAccessibleContext().setAccessibleName(GetText.tr("Choose version"));
            choose.setMargin(new java.awt.Insets(2, 6, 2, 6));
            split.add(install, BorderLayout.CENTER);
            split.add(choose, BorderLayout.EAST);
            actions.add(split, BorderLayout.NORTH);
            JButton view = new JButton(GetText.tr("View project"));
            view.setEnabled(project.website != null && !project.website.isEmpty());
            view.addActionListener(e -> OS.openWebBrowser(project.website));
            view.setBorderPainted(false);
            view.setContentAreaFilled(false);
            view.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
            actions.add(view, BorderLayout.SOUTH);
            JPanel buttons = new JPanel(new java.awt.GridBagLayout());
            buttons.add(actions);
            add(buttons, BorderLayout.EAST);
            choose.addActionListener(e -> chooseVersion());
            install.addActionListener(e -> {
                feedback.remove(project.key);
                editor.installs.enqueue(ContentBrowser.this, project, entry.available,
                    entry.available == null ? 0 : versions.getSelectedIndex());
            });
            update();
        }

        void chooseVersion() {
            if (entry.available != null) {
                versions.showPopup();
                return;
            }
            lookup = run(() -> new ContentInstallQueue.Versions(target, project, App.settings.addModRestriction), options -> {
                lookup = null;
                if (options.choices().isEmpty()) {
                    progress(project, incompatible());
                    return;
                }
                feedback.remove(project.key);
                entry.available = options;
                options.choices().forEach(versions::addItem);
                DisableableMod current = project.installed(target);
                for (int i = 0; i < versions.getItemCount(); i++) {
                    if (ContentInstallQueue.Versions.matches(versions.getItemAt(i), current)) {
                        versions.setSelectedIndex(i);
                        break;
                    }
                }
                footer.add(versions, BorderLayout.CENTER);
                entry.extraHeight = Math.max(0, getPreferredSize().height - cardHeight);
                layoutRows();
                update();
                if (isShowing()) {
                    SwingUtilities.invokeLater(() -> {
                        if (versions.isShowing()) {
                            scrollRectToVisible(new java.awt.Rectangle(0, 0, getWidth(), getHeight()));
                            versions.showPopup();
                        }
                    });
                }
            }, () -> {
                lookup = null;
                progress(project, GetText.tr("Could not load versions. Try again."));
            });
            update();
        }

        void update() {
            DisableableMod current = project.installed(target);
            boolean installed = current != null;
            boolean queued = editor.installs.contains(project);
            boolean enabled = editor.canInstall() && !queued && lookup == null;
            install.setEnabled(enabled && (!installed || entry.available != null));
            install.setToolTipText(entry.available != null ? GetText.tr("Install selected version")
                : installed ? GetText.tr("Use the arrow to change version")
                    : GetText.tr("Install the latest compatible version"));
            choose.setEnabled(enabled);
            versions.setEnabled(enabled);
            String label = GetText.tr("Install");
            if (installed) {
                label = entry.available == null ? GetText.tr("Installed")
                    : ContentInstallQueue.Versions.matches(versions.getSelectedItem(), current)
                        ? GetText.tr("Reinstall") : GetText.tr("Change Version");
            }
            install.setText(editor.installs.installing(project) ? GetText.tr("Installing...")
                : queued ? GetText.tr("Queued") : label);
            String text = lookup != null ? GetText.tr("Checking versions...") : feedback.get(project.key);
            if (text == null) {
                text = GetText.tr("{0} downloads", NumberFormat.getIntegerInstance().format(project.downloads));
                if (installed) {
                    String version = current.displayVersion(target, current.fileMetadata);
                    String prefix = GetText.tr("Installed");
                    if (version != null && !version.isEmpty()) {
                        prefix += "  \u00b7  " + version;
                    }
                    text = prefix + "  \u00b7  " + text;
                }
            }
            status.putClientProperty("html.disable", true);
            status.setText(text);
            status.setForeground(feedback.containsKey(project.key) || lookup != null
                ? UIManager.getColor("Label.foreground") : UIManager.getColor("Label.disabledForeground"));
        }

        void cancel() {
            if (lookup != null) {
                lookup.cancel(true);
            }
            if (image != null) {
                image.cancel(true);
            }
        }
    }
}
