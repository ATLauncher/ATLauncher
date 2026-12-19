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
package com.atlauncher.gui.components;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JTextPane;
import javax.swing.JViewport;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.border.Border;
import javax.swing.event.ChangeListener;
import javax.swing.text.AbstractDocument;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.BoxView;
import javax.swing.text.ComponentView;
import javax.swing.text.DefaultCaret;
import javax.swing.text.Document;
import javax.swing.text.Element;
import javax.swing.text.IconView;
import javax.swing.text.LabelView;
import javax.swing.text.ParagraphView;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyleContext;
import javax.swing.text.StyledEditorKit;
import javax.swing.text.View;
import javax.swing.text.ViewFactory;

import com.atlauncher.App;

public final class Console extends JTextPane {
    // Small pages keep large scrollbar jumps cheap. Keep two spare pages on either side.
    private static final int PAGE_LINES = 50;
    private static final int PAGE_CHARS = 6 * 1024;
    private static final int BUFFER_PAGES = 2;
    private final SimpleAttributeSet attrs = new SimpleAttributeSet();
    private final List<Page> pages = new ArrayList<>();
    private StringBuilder history = new StringBuilder();
    private boolean scheduled;

    // View state belongs to the EDT. The border represents pages outside the document.
    private final Border originalBorder;
    private final ChangeListener scrollListener = e -> scrolled();
    private JViewport viewport;
    private int first, last, start, end;
    private int top, bottom;
    private boolean updating, following = true;

    // Offsets refer to the one plain-text history. Swing shares immutable style sets.
    private static final class Page {
        final int start;
        int lines, count;
        int[] ends = new int[16];
        AttributeSet[] styles = new AttributeSet[16];

        Page(int start) {
            this.start = start;
        }

        void append(int end, AttributeSet style) {
            if (count > 0 && styles[count - 1].equals(style)) {
                ends[count - 1] = end;
                return;
            }
            if (count == ends.length) {
                ends = Arrays.copyOf(ends, count * 2);
                styles = Arrays.copyOf(styles, count * 2);
            }
            ends[count] = end;
            styles[count++] = style;
        }
    }

    public Console() {
        this(App.THEME.getConsoleFont().deriveFont((float) UIManager.get("Console.fontSize")));
    }

    Console(java.awt.Font font) {
        setEditable(false);
        setEditorKit(new WrapEditorKit());
        setFont(font);
        // Document edits must not enqueue a second scroll to the caret after we restore the viewport.
        if (getCaret() instanceof DefaultCaret) {
            ((DefaultCaret) getCaret()).setUpdatePolicy(DefaultCaret.NEVER_UPDATE);
        }
        originalBorder = getBorder();
        addHierarchyListener(e -> {
            JViewport parent = getParent() instanceof JViewport ? (JViewport) getParent() : null;
            if (viewport == parent) return;
            if (viewport != null) viewport.removeChangeListener(scrollListener);
            viewport = parent;
            if (viewport != null) viewport.addChangeListener(scrollListener);
        });
        bindJump("control HOME", false);
        bindJump("control END", true);
        bindPage("PAGE_UP", -1);
        bindPage("PAGE_DOWN", 1);
    }

    private void bindPage(String key, int direction) {
        getInputMap().put(KeyStroke.getKeyStroke(key), key);
        getActionMap().put(key, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (viewport == null) return;
                Rectangle visible = viewport.getViewRect();
                int step = Math.max(1, visible.height - getFontMetrics(getFont()).getHeight());
                int y = Math.min(getHeight() - visible.height, visible.y + direction * step);
                viewport.setViewPosition(new Point(0, Math.max(0, y)));
            }
        });
    }

    private void bindJump(String key, boolean tail) {
        getInputMap().put(KeyStroke.getKeyStroke(key), key);
        getActionMap().put(key, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                following = tail;
                render(tail ? Integer.MAX_VALUE : 0, -1, 0);
                setCaretPosition(tail ? getDocument().getLength() : 0);
                if (!tail && viewport != null) viewport.setViewPosition(new Point());
            }
        });
    }

    public Console setColor(Color c) {
        StyleConstants.setForeground(this.attrs, c);
        return this;
    }

    public Console setBold(boolean b) {
        StyleConstants.setBold(this.attrs, b);
        return this;
    }

    @Override
    public boolean getScrollableTracksViewportWidth() {
        return true;
    }

    public synchronized String getLog() {
        return history.toString();
    }

    public synchronized void clearLog() {
        history = new StringBuilder();
        pages.clear();
        following = true;
        start = end = first = last = 0;
        updating = true;
        try {
            setText(null);
            setPadding(0, 0);
        } finally {
            updating = false;
        }
    }

    public synchronized void write(String str) {
        if (str.isEmpty()) return;
        AttributeSet style = StyleContext.getDefaultStyleContext()
                .addAttributes(SimpleAttributeSet.EMPTY, attrs);
        int offset = history.length();
        history.append(str);
        while (offset < history.length()) {
            Page page = pages.isEmpty() ? null : pages.get(pages.size() - 1);
            if (page == null || page.lines == PAGE_LINES || offset - page.start >= PAGE_CHARS) {
                page = new Page(offset);
                pages.add(page);
            }
            int limit = Math.min(history.length(), page.start + PAGE_CHARS);
            while (offset < limit && page.lines < PAGE_LINES) {
                if (history.charAt(offset++) == '\n') page.lines++;
            }
            page.append(offset, style);
        }
        if (!scheduled) {
            scheduled = true;
            SwingUtilities.invokeLater(this::flushPending);
        }
    }

    private synchronized void flushPending() {
        scheduled = false;
        // While reading history, most writes only extend a page below the visible window.
        if (!following && last < pages.size() && end == pages.get(last).start
                && bottom == (pages.size() - last) * pageHeight()) return;
        render(following ? Integer.MAX_VALUE : first, -1, 0);
    }

    private int pageHeight() {
        return getFontMetrics(getFont()).getHeight() * PAGE_LINES;
    }

    private int visiblePages() {
        int height = viewport == null ? 0 : viewport.getHeight();
        // Even on tall displays retain the original ceiling of 1,000 lines / 120K characters.
        return Math.min(16, 1 + Math.max(0, height - 1) / pageHeight());
    }

    private synchronized void scrolled() {
        if (updating || viewport == null || pages.isEmpty() || end == 0) return;
        Rectangle visible = viewport.getViewRect();
        if (visible.height == 0) return;
        int y = visible.y;
        following = y + visible.height >= getHeight() - 1 && bottom == 0;
        int visiblePages = visiblePages();
        int window = visiblePages + 2 * BUFFER_PAGES;
        boolean resized = last - first != Math.min(window, pages.size());
        if (following) {
            if (resized) render(Integer.MAX_VALUE, -1, 0);
            return;
        }
        if (!resized && pages.size() <= window) return;
        // A thumb drag can jump entirely outside the current page window.
        if (y < top || y >= getHeight() - bottom || y + visible.height >= getHeight() - 1) {
            following = y + visible.height >= getHeight() - 1;
            if (following || y == 0) {
                render(following ? Integer.MAX_VALUE : 0, -1, 0);
            } else {
                int distance = y < top ? y : y - getHeight() + bottom;
                int target = (y < top ? 0 : last) + distance / pageHeight();
                int offset = pages.get(target).start;
                render(target - BUFFER_PAGES, offset, distance % pageHeight());
            }
            return;
        }

        // Keep the same character at the same pixel when wrapped lines change the window height.
        int pos = viewToModel(new Point(getInsets().left, y));
        if (pos < 0) return;
        int page = first;
        while (page + 1 < last && pages.get(page + 1).start <= start + pos) page++;
        if (resized || (page == first && first > 0) || (page >= last - visiblePages && last < pages.size())) {
            render(page - BUFFER_PAGES, start + pos, y - lineY(pos));
        }
    }

    private int lineY(int position) {
        try {
            Rectangle line = modelToView(position);
            return line == null ? 0 : line.y;
        } catch (BadLocationException e) {
            throw new IllegalStateException(e);
        }
    }

    private void setPadding(int above, int below) {
        if (top == above && bottom == below) return;
        top = above;
        bottom = below;
        setBorder(BorderFactory.createCompoundBorder(BorderFactory.createEmptyBorder(top, 0, bottom, 0), originalBorder));
    }

    private synchronized void render(int requested, int anchor, int delta) {
        if (pages.isEmpty()) return;
        updating = true;
        try {
            int window = visiblePages() + 2 * BUFFER_PAGES;
            first = Math.max(0, Math.min(requested, pages.size() - window));
            last = Math.min(first + window, pages.size());
            int from = pages.get(first).start;
            int to = last == pages.size() ? history.length() : pages.get(last).start;
            Document doc = getDocument();
            // Retain overlapping text so live updates only lay out new lines.
            int left = Math.max(start, from);
            int right = Math.min(end, to);
            if (left >= right) {
                doc.remove(0, doc.getLength());
                insert(doc, from, to, 0);
            } else {
                doc.remove(right - start, end - right);
                doc.remove(0, left - start);
                insert(doc, from, left, 0);
                insert(doc, right, to, right - from);
            }
            start = from;
            end = to;
            setPadding(first * pageHeight(), (pages.size() - last) * pageHeight());
            if (viewport != null && viewport.getWidth() > 0) {
                Dimension size = viewport.getExtentSize();
                setSize(size.width, Math.max(top + bottom + size.height, getHeight()));
                int height = Math.max(size.height, getPreferredSize().height);
                viewport.setViewSize(new Dimension(size.width, height));
                int y = viewport.getViewPosition().y;
                if (following) {
                    y = height - size.height;
                } else if (anchor >= from && anchor < to) {
                    y = lineY(anchor - from) + delta;
                }
                viewport.setViewPosition(new Point(0, Math.max(0, Math.min(y, height - size.height))));
            }
        } catch (BadLocationException e) {
            throw new IllegalStateException(e);
        } finally {
            updating = false;
        }
    }

    private void insert(Document doc, int from, int to, int at) throws BadLocationException {
        for (int i = first; i < last && from < to; i++) {
            if (i + 1 < last && pages.get(i + 1).start <= from) continue;
            Page page = pages.get(i);
            for (int j = 0; j < page.count && from < to; j++) {
                int next = Math.min(page.ends[j], to);
                if (next <= from) continue;
                doc.insertString(at, history.substring(from, next), page.styles[j]);
                at += next - from;
                from = next;
            }
        }
    }
}

// https://stackoverflow.com/a/13375811
class WrapEditorKit extends StyledEditorKit {
    ViewFactory defaultFactory = new WrapColumnFactory();

    @Override
    public ViewFactory getViewFactory() {
        return defaultFactory;
    }

}

class WrapColumnFactory implements ViewFactory {
    @Override
    public View create(Element elem) {
        String kind = elem.getName();
        if (kind != null) {
            switch (kind) {
                case AbstractDocument.ContentElementName:
                    return new WrapLabelView(elem);
                case AbstractDocument.ParagraphElementName:
                    return new ParagraphView(elem);
                case AbstractDocument.SectionElementName:
                    return new BoxView(elem, View.Y_AXIS);
                case StyleConstants.ComponentElementName:
                    return new ComponentView(elem);
                case StyleConstants.IconElementName:
                    return new IconView(elem);
            }
        }

        // default to text display
        return new LabelView(elem);
    }
}

class WrapLabelView extends LabelView {
    public WrapLabelView(Element elem) {
        super(elem);
    }

    @Override
    public float getMinimumSpan(int axis) {
        switch (axis) {
            case View.X_AXIS:
                return 0;
            case View.Y_AXIS:
                return super.getMinimumSpan(axis);
            default:
                throw new IllegalArgumentException("Invalid axis: " + axis);
        }
    }

}
