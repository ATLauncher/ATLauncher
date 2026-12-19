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

import static org.junit.jupiter.api.Assertions.*;

import java.awt.Color;
import java.awt.Font;
import java.awt.Point;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.text.StyleConstants;

import org.junit.jupiter.api.Test;

class ConsoleTest {
    @Test
    void boundsStyledTextButKeepsTheFullLogUntilCleared() throws Exception {
        AtomicReference<Console> ref = new AtomicReference<>();
        StringBuilder expected = new StringBuilder();
        SwingUtilities.invokeAndWait(() -> {
            Console console = new Console(new Font(Font.MONOSPACED, Font.PLAIN, 12));
            ref.set(console);
            for (int i = 0; i < 4000; i++) {
                String line = "Test message " + i + "\n";
                expected.append(line);
                console.write(line);
            }
        });
        SwingUtilities.invokeAndWait(() -> {
            Console console = ref.get();
            assertEquals(expected.toString(), console.getLog());
            assertTrue(console.getText().contains("Test message 3999"));
            assertFalse(console.getText().contains("Test message 0"));
            assertTrue(console.getDocument().getDefaultRootElement().getElementCount() <= 251);
            console.write("queued");
            console.clearLog();
            console.write("after");
        });
        SwingUtilities.invokeAndWait(() -> {
            assertEquals("after", ref.get().getLog());
            assertEquals("after", ref.get().getText());
        });
    }

    private Console console;
    private JScrollPane scroll;

    private void createConsole() {
        console = new Console(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        scroll = new JScrollPane(console);
        scroll.setSize(600, 320);
        scroll.doLayout();
        scroll.getViewport().doLayout();
    }

    private int visibleLine() {
        int y = scroll.getViewport().getViewPosition().y;
        int offset = console.viewToModel(new Point(console.getInsets().left, y));
        int line = console.getDocument().getDefaultRootElement().getElementIndex(offset);
        return Integer.parseInt(console.getText().split("\\R")[line].split(" ")[0]);
    }

    @Test
    void scrollsThroughHistoryAndFollowsOnlyAtTheBottom() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            createConsole();
            for (int i = 0; i < 5000; i++) {
                console.setBold(true).setColor(Color.GREEN).write(i + " ");
                console.setBold(false).setColor(Color.WHITE).write("message\n");
            }
        });
        SwingUtilities.invokeAndWait(() -> {
            JScrollBar bar = scroll.getVerticalScrollBar();
            assertEquals(bar.getMaximum(), bar.getValue() + bar.getVisibleAmount());
            bar.setValue(0);
            assertEquals(0, bar.getValue());
            assertEquals(0, visibleLine());
            assertTrue(StyleConstants.isBold(console.getStyledDocument().getCharacterElement(0).getAttributes()));
            assertEquals(Color.WHITE, StyleConstants.getForeground(
                    console.getStyledDocument().getCharacterElement(2).getAttributes()));
            console.getActionMap().get("PAGE_DOWN").actionPerformed(null);
            assertTrue(visibleLine() > 0);
            console.getActionMap().get("PAGE_UP").actionPerformed(null);
            assertEquals(0, visibleLine());
            bar.setValue(bar.getMaximum() / 2);
            assertTrue(Math.abs(visibleLine() - 2500) < 5);
            bar.setValue(0);
            for (int i = 5000; i < 6500; i++) console.write(i + " message\n");
        });
        SwingUtilities.invokeAndWait(() -> {
            assertEquals(0, visibleLine());
            JScrollBar bar = scroll.getVerticalScrollBar();
            bar.setValue(bar.getMaximum());
            assertTrue(console.getText().contains("6499 message"));
            console.write("6500 message\n");
        });
        SwingUtilities.invokeAndWait(() -> {
            assertTrue(console.getText().contains("6500 message"));
            JScrollBar bar = scroll.getVerticalScrollBar();
            assertEquals(bar.getMaximum(), bar.getValue() + bar.getVisibleAmount());
            assertTrue(console.getDocument().getDefaultRootElement().getElementCount() <= 251);
            console.clearLog();
            console.write("0 restarted\n");
        });
        SwingUtilities.invokeAndWait(() -> {
            assertEquals("0 restarted\n", console.getLog());
            assertEquals(0, scroll.getVerticalScrollBar().getValue());
            assertTrue(console.getHeight() <= scroll.getViewport().getHeight());
        });
    }

    @Test
    void repeatedJumpsKeepTheStyledWindowSmallAndCoverTallViewports() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            createConsole();
            for (int i = 0; i < 5000; i++) console.write(i + " message\n");
        });
        SwingUtilities.invokeAndWait(() -> {
            JScrollBar bar = scroll.getVerticalScrollBar();
            for (int i = 0; i < 10; i++) {
                bar.setValue(i % 2 == 0 ? 0 : bar.getMaximum());
                assertTrue(console.getDocument().getDefaultRootElement().getElementCount() <= 251);
                if (i % 2 == 0) assertEquals(0, visibleLine());
                else assertTrue(console.getText().contains("4999 message"));
            }
            bar.setValue(bar.getMaximum() / 2);
            int before = visibleLine();
            scroll.setSize(600, 1800);
            scroll.doLayout();
            scroll.getViewport().doLayout();
            assertEquals(before, visibleLine());
            for (int i = 0; i < 20; i++) {
                bar.setValue(bar.getValue() + 300);
                assertTrue(bar.getValue() + bar.getVisibleAmount() <= console.getHeight() - console.getInsets().bottom);
            }
        });
    }

    @Test
    void wrappedLinesStayInOrderAcrossWindowEdges() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            createConsole();
            String longText = new String(new char[150]).replace('\0', 'a');
            for (int i = 0; i < 2200; i++) console.write(i + " " + (i % 3 == 0 ? longText : "short") + "\n");
        });
        SwingUtilities.invokeAndWait(() -> {
            JScrollBar bar = scroll.getVerticalScrollBar();
            bar.setValue(0);
            int previous = 0;
            for (int step = 0; step < 400 && bar.getValue() + bar.getVisibleAmount() < bar.getMaximum(); step++) {
                bar.setValue(bar.getValue() + 200);
                int line = visibleLine();
                assertTrue(line > previous && line - previous <= 20);
                previous = line;
            }
            assertTrue(previous > 2150);
            assertTrue(console.getText().contains("2199 "));
        });
    }

    @Test
    void boundsVeryLongMessagesWithoutLosingTheirBeginning() throws Exception {
        String message = "BEGIN" + new String(new char[230000]).replace('\0', 'x') + "END";
        SwingUtilities.invokeAndWait(() -> {
            console = new Console(new Font(Font.MONOSPACED, Font.PLAIN, 12));
            console.write(message);
        });
        SwingUtilities.invokeAndWait(() -> {
            assertTrue(console.getText().endsWith("END"));
            assertTrue(console.getDocument().getLength() <= 30 * 1024);
            console.getActionMap().get("control HOME").actionPerformed(null);
            assertTrue(console.getText().startsWith("BEGIN"));
            console.getActionMap().get("control END").actionPerformed(null);
            assertTrue(console.getText().endsWith("END"));
            assertEquals(message, console.getLog());
        });
    }
}
