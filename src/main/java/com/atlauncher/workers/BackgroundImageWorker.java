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
package com.atlauncher.workers;

import java.util.concurrent.ExecutionException;

import javax.swing.ImageIcon;
import javax.swing.JLabel;
import javax.swing.SwingWorker;

import com.atlauncher.FileSystem;
import com.atlauncher.Network;

import okhttp3.HttpUrl;

public class BackgroundImageWorker extends SwingWorker<ImageIcon, Object> {
    private final JLabel label;
    private final String url;
    private final int width;
    private final int height;
    private final String revision;

    public BackgroundImageWorker(JLabel label, String url, int width, int height) {
        this(label, url, width, height, null);
    }

    public BackgroundImageWorker(JLabel label, String url, int width, int height, String revision) {
        this.label = label;
        this.url = url;
        this.width = width;
        this.height = height;
        this.revision = revision;
    }

    @Override
    protected ImageIcon doInBackground() throws Exception {
        return load(url, width, height, revision);
    }

    public static ImageIcon load(String url, int width, int height, String revision) throws Exception {
        if (url == null || HttpUrl.parse(url) == null) {
            return null;
        }
        return new RemoteImageCache(FileSystem.REMOTE_IMAGE_CACHE, Network.CLIENT)
                .load(url, revision, width, height);
    }

    @Override
    protected void done() {
        if (isCancelled()) {
            return;
        }
        try {
            ImageIcon icon = get();
            if (icon != null) {
                label.setIcon(icon);
            }
        } catch (InterruptedException | ExecutionException e) {
            e.printStackTrace();
        } finally {
            label.setVisible(true);
        }
    }
}
