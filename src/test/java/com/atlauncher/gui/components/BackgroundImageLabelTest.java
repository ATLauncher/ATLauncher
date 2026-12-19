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
