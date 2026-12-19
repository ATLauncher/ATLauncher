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
import java.util.ArrayDeque;
import java.util.Deque;

import javax.swing.JTextPane;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.text.AbstractDocument;
import javax.swing.text.BadLocationException;
import javax.swing.text.BoxView;
import javax.swing.text.ComponentView;
import javax.swing.text.Element;
import javax.swing.text.IconView;
import javax.swing.text.LabelView;
import javax.swing.text.ParagraphView;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledEditorKit;
import javax.swing.text.View;
import javax.swing.text.ViewFactory;

import com.atlauncher.App;

public final class Console extends JTextPane {
    // Keep full plain text for Copy All and paste uploads, but only lay out
    // recent output. Swing retains glyphs and shapes for every styled line.
    private static final int MAX_LINES = 1000;
    private static final int MAX_CHARS = 128 * 1024;
    private final SimpleAttributeSet attrs = new SimpleAttributeSet();
    private final Deque<Chunk> pending = new ArrayDeque<>();
    private StringBuilder history = new StringBuilder();
    private int pendingChars;

    private static final class Chunk {
        final String text;
        final SimpleAttributeSet style;

        Chunk(String text, SimpleAttributeSet style) {
            this.text = text;
            this.style = style;
        }
    }

    public Console() {
        this(App.THEME.getConsoleFont().deriveFont((float) UIManager.get("Console.fontSize")));
    }

    Console(java.awt.Font font) {
        this.setEditable(false);
        this.setEditorKit(new WrapEditorKit());
        this.setFont(font);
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
        pending.clear();
        pendingChars = 0;
        setText(null);
    }

    public synchronized void write(String str) {
        history.append(str);
        if (pending.isEmpty()) {
            SwingUtilities.invokeLater(this::flushPending);
        }
        if (str.length() > MAX_CHARS) {
            str = str.substring(str.length() - MAX_CHARS);
        }
        pending.addLast(new Chunk(str, new SimpleAttributeSet(attrs)));
        pendingChars += str.length();
        while (pendingChars > MAX_CHARS || pending.size() > MAX_LINES * 2) {
            pendingChars -= pending.removeFirst().text.length();
        }
    }

    private void flushPending() {
        Chunk[] chunks;
        synchronized (this) {
            chunks = pending.toArray(new Chunk[0]);
            pending.clear();
            pendingChars = 0;
        }

        try {
            javax.swing.text.Document doc = getDocument();
            for (Chunk chunk : chunks) {
                doc.insertString(doc.getLength(), chunk.text, chunk.style);
            }
            Element root = doc.getDefaultRootElement();
            int lines = root.getElementCount() - 1;
            int trim = Math.max(0, doc.getLength() - MAX_CHARS);
            if (lines > MAX_LINES || trim > 0) {
                // Trim in batches to avoid moving the document on every line.
                int first = Math.max(lines - MAX_LINES * 3 / 4, root.getElementIndex(trim));
                doc.remove(0, Math.max(trim, root.getElement(first).getStartOffset()));
            }
            setCaretPosition(doc.getLength());
        } catch (BadLocationException ex) {
            ex.printStackTrace(System.err);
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
