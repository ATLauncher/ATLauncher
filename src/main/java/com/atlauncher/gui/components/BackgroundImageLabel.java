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

import java.awt.Rectangle;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.HierarchyEvent;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.event.ChangeListener;

import com.atlauncher.utils.Utils;
import com.atlauncher.workers.BackgroundImageWorker;

public final class BackgroundImageLabel extends JLabel {
    private final ChangeListener onScroll = event -> loadIfNear();
    private JViewport viewport;
    private Runnable pending;

    public BackgroundImageLabel(String url, int width, int height) {
        this(url, width, height, null);
    }

    public BackgroundImageLabel(String url, int width, int height, String revision) {
        setIcon(Utils.getIconImage("/assets/image/no-icon.png"));
        setBorder(BorderFactory.createEmptyBorder(0, 5, 0, 5));
        if (url == null || url.trim().isEmpty()) {
            return;
        }

        pending = () -> new BackgroundImageWorker(this, url, width, height, revision).execute();
        addHierarchyListener(event -> {
            if ((event.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0) {
                stopWatching();
                if (pending != null && isShowing()) {
                    viewport = (JViewport) SwingUtilities.getAncestorOfClass(JViewport.class, this);
                    if (viewport != null) {
                        viewport.addChangeListener(onScroll);
                    }
                    SwingUtilities.invokeLater(this::loadIfNear);
                }
            }
        });
        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent event) {
                loadIfNear();
            }
        });
    }

    private void loadIfNear() {
        if (pending == null || !isShowing() || getWidth() == 0 || getHeight() == 0) {
            return;
        }
        if (viewport != null) {
            // Preload roughly two rows in either direction, including when scrolling back up.
            Rectangle nearby = viewport.getViewRect();
            nearby.grow(0, 2 * getHeight());
            if (!nearby.intersects(SwingUtilities.convertRectangle(getParent(), getBounds(), viewport.getView()))) {
                return;
            }
        }
        stopWatching();
        pending.run();
        pending = null;
    }

    private void stopWatching() {
        if (viewport != null) {
            viewport.removeChangeListener(onScroll);
            viewport = null;
        }
    }
}
