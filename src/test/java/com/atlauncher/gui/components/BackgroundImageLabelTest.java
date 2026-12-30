/*
 * ATLauncher - https://github.com/ATLauncher/ATLauncher
 * Copyright (C) 2026 ATLauncher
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

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.Point;

import javax.swing.JPanel;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

class BackgroundImageLabelTest {
    @Test
    void watchesOnlyWhileShowingAndStopsAfterPreloading() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JViewport viewport = new JViewport();
            viewport.setScrollMode(JViewport.SIMPLE_SCROLL_MODE);
            viewport.setSize(300, 400);
            JPanel view = new JPanel(null);
            view.setSize(300, 2000);
            viewport.setView(view);
            // An empty cache key exercises scheduling without network access.
            BackgroundImageLabel label = new BackgroundImageLabel("/?#", 150, 150);
            label.setBounds(0, 1000, 300, 150);
            view.add(label);
            int initial = viewport.getChangeListeners().length;
            viewport.addNotify();
            try {
                viewport.setViewPosition(new Point(0, 100));
                assertEquals(initial + 1, viewport.getChangeListeners().length);
                viewport.removeNotify();
                assertEquals(initial, viewport.getChangeListeners().length);
                viewport.addNotify();
                assertEquals(initial + 1, viewport.getChangeListeners().length);
                // Still off screen, but inside the two-row preload margin.
                viewport.setViewPosition(new Point(0, 450));
                assertEquals(initial, viewport.getChangeListeners().length);
                viewport.removeNotify();
                viewport.addNotify();
                assertEquals(initial, viewport.getChangeListeners().length);
            } finally {
                viewport.removeNotify();
            }
        });
    }
}
