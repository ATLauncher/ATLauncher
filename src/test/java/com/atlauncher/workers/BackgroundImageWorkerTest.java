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
package com.atlauncher.workers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.stream.Stream;

import javax.imageio.ImageIO;
import javax.swing.ImageIcon;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.atlauncher.data.curseforge.CurseForgeAttachment;
import com.atlauncher.utils.ThumbnailCache;

class BackgroundImageWorkerTest {
    @TempDir
    Path cache;

    private ImageIcon load(String url) throws Exception {
        return new BackgroundImageWorker(null, url, 60, 60).doInBackground();
    }

    @Test
    void skipsMissingOrEmptyCacheKeys() throws Exception {
        assertNull(load(null));
        assertNull(load(""));
        assertNull(load("  "));
        assertNull(load("/?#"));
    }

    @Test
    void loadsCachedImagesBySizeAndContent() throws Exception {
        Path image = cache.resolve("original");
        ImageIO.write(new BufferedImage(80, 40, BufferedImage.TYPE_INT_ARGB), "png", image.toFile());
        ImageIcon icon = ThumbnailCache.loadRemote(image, 60, 60);
        assertEquals(60, icon.getIconWidth());
        assertEquals(30, icon.getIconHeight());
        assertSame(icon.getImage(), ThumbnailCache.loadRemote(image, 60, 60).getImage());
        assertEquals(40, ThumbnailCache.loadRemote(image, 40, 40).getIconWidth());
        ImageIO.write(new BufferedImage(30, 90, BufferedImage.TYPE_INT_ARGB), "png", image.toFile());
        assertEquals(20, ThumbnailCache.loadRemote(image, 60, 60).getIconWidth());
    }

    @Test
    void savesScaledPngPerSizeAndSourceRevision() throws Exception {
        Path source = cache.resolve("original");
        BufferedImage image = new BufferedImage(80, 40, BufferedImage.TYPE_INT_ARGB);
        ImageIO.write(image, "png", source.toFile());
        ThumbnailCache.loadRemote(source, 60, 60);
        Path thumbnails = cache.resolve("thumbnails");
        try (Stream<Path> files = Files.list(thumbnails)) {
            BufferedImage saved = ImageIO.read(files.findFirst().get().toFile());
            assertEquals(60, saved.getWidth());
            assertEquals(30, saved.getHeight());
            assertEquals(0, saved.getRGB(0, 0));
        }

        ThumbnailCache.loadRemote(source, 40, 40);
        FileTime originalTime = Files.getLastModifiedTime(source);
        image.setRGB(0, 0, 0xffff0000);
        ImageIO.write(image, "png", source.toFile());
        Files.setLastModifiedTime(source, originalTime);
        ThumbnailCache.loadRemote(source, 60, 60);
        try (Stream<Path> files = Files.list(thumbnails)) {
            assertEquals(3, files.count());
        }
    }

    @Test
    void displaysImageEvenIfThumbnailDirectoryCannotBeCreated() throws Exception {
        Files.createFile(cache.resolve("thumbnails"));
        Path source = cache.resolve("original");
        ImageIO.write(new BufferedImage(40, 80, BufferedImage.TYPE_INT_RGB), "png", source.toFile());
        assertEquals(30, ThumbnailCache.loadRemote(source, 60, 60).getIconWidth());
    }

    @Test
    void centersSquareCardArtAndSeparatesBrowserThumbnails() throws Exception {
        Path image = Files.createTempFile("card", ".png");
        try {
            ImageIO.write(new BufferedImage(64, 64, BufferedImage.TYPE_INT_RGB), "png", image.toFile());
            BufferedImage card = (BufferedImage) ThumbnailCache.loadCard(image).getImage();
            assertEquals(300, card.getWidth());
            assertEquals(150, card.getHeight());
            assertEquals(0, card.getRGB(74, 10));
            assertEquals(0xff000000, card.getRGB(75, 10));
            assertSame(card, ThumbnailCache.loadCard(image).getImage());
            assertEquals(150, ThumbnailCache.load(image, 300, 150).getIconWidth());
        } finally {
            Files.deleteIfExists(image);
        }
    }

    @Test
    void fallsBackToFullLogoOnlyWhenThumbnailIsMissing() {
        CurseForgeAttachment logo = new CurseForgeAttachment();
        logo.url = "https://example.org/logo.webp";
        assertEquals(logo.url, logo.getThumbnailUrl());
        logo.thumbnailUrl = "";
        assertEquals(logo.url, logo.getThumbnailUrl());
        logo.thumbnailUrl = "  ";
        assertEquals(logo.url, logo.getThumbnailUrl());
        logo.thumbnailUrl = "https://example.org/thumbnail.webp";
        assertEquals(logo.thumbnailUrl, logo.getThumbnailUrl());
    }
}
