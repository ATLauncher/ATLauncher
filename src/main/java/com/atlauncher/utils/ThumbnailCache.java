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
package com.atlauncher.utils;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.concurrent.Semaphore;

import javax.imageio.ImageIO;
import javax.swing.ImageIcon;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.common.hash.Hashing;

public final class ThumbnailCache {
    // WebP decoding can require many times the size of the final thumbnail.
    private static final Semaphore DECODERS = new Semaphore(2);
    private static final Cache<String, BufferedImage> IMAGES = CacheBuilder.newBuilder()
            .concurrencyLevel(1)
            .maximumWeight(4 * 1024 * 1024)
            .weigher((String key, BufferedImage image) -> 4 * image.getWidth() * image.getHeight() + 256)
            .build();

    private ThumbnailCache() {}

    public static ImageIcon loadCard(Path path) throws IOException {
        return load(path, 300, 150, true, null);
    }

    public static ImageIcon load(Path path, int width, int height) throws IOException {
        return load(path, width, height, false, null);
    }

    public static ImageIcon loadRemote(Path path, int width, int height) throws IOException {
        return load(path, width, height, false, path.resolveSibling("thumbnails"));
    }

    private static ImageIcon load(Path path, int width, int height, boolean card, Path directory) throws IOException {
        String identity;
        if (directory != null) {
            // Remote images can change at the same URL, size and timestamp.
            identity = directory.toAbsolutePath() + ":" + com.google.common.io.Files.asByteSource(path.toFile())
                    .hash(Hashing.sha256());
        } else {
            BasicFileAttributes file = Files.readAttributes(path, BasicFileAttributes.class);
            identity = path.toAbsolutePath() + ":" + file.size() + ":" + file.lastModifiedTime();
        }
        String key = identity + ":" + width + ":" + height + ":" + card;
        BufferedImage cached = IMAGES.getIfPresent(key);
        if (cached != null) {
            return new ImageIcon(cached);
        }

        try {
            DECODERS.acquire();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
        try {
            Path thumbnail = null;
            if (directory != null) {
                String hash = Hashing.sha256().hashString(key, StandardCharsets.UTF_8).toString();
                thumbnail = directory.resolve(hash + ".png");
                if (Files.isRegularFile(thumbnail)) {
                    try {
                        BufferedImage image = ImageIO.read(thumbnail.toFile());
                        if (image != null && image.getWidth() <= width && image.getHeight() <= height) {
                            IMAGES.put(key, image);
                            return new ImageIcon(image);
                        }
                    } catch (IOException ignored) {
                        // Rebuild a damaged thumbnail from the original download.
                    }
                }
            }
            BufferedImage source = ImageIO.read(path.toFile());
            if (source == null) {
                return null;
            }
            int x = 0;
            if (card) {
                // Square pack art is centered on a transparent 300x150 card.
                if (source.getWidth() == source.getHeight()) {
                    x = (width - height) / 2;
                }
            } else {
                double scale = Math.min((double) width / source.getWidth(), (double) height / source.getHeight());
                width = Math.max(1, (int) Math.round(scale * source.getWidth()));
                height = Math.max(1, (int) Math.round(scale * source.getHeight()));
            }

            BufferedImage scaled = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            Graphics2D graphics = scaled.createGraphics();
            try {
                graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                graphics.drawImage(source, x, 0, width - 2 * x, height, null);
            } finally {
                graphics.dispose();
                source.flush();
            }
            IMAGES.put(key, scaled);
            if (thumbnail != null) {
                saveThumbnail(thumbnail, scaled);
            }
            return new ImageIcon(scaled);
        } finally {
            DECODERS.release();
        }
    }

    private static void saveThumbnail(Path target, BufferedImage image) {
        try {
            Path directory = Files.createDirectories(target.getParent());
            Path temp = Files.createTempFile(directory, "thumbnail-", ".tmp");
            try {
                if (ImageIO.write(image, "png", temp.toFile())) {
                    Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (IOException ignored) {
            // A read-only or full cache must not prevent displaying the image.
        }
    }
}
