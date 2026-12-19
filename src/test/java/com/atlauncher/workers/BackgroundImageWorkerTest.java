package com.atlauncher.workers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.imageio.ImageIO;
import javax.swing.ImageIcon;

import org.junit.jupiter.api.Test;

import com.atlauncher.FileSystem;
import com.atlauncher.data.curseforge.CurseForgeAttachment;
import com.atlauncher.utils.ThumbnailCache;

class BackgroundImageWorkerTest {
    private ImageIcon load(String url) throws Exception {
        return new BackgroundImageWorker(null, url, 60, 60).doInBackground();
    }

    @Test
    void skipsMissingOrEmptyCacheKeys() throws Exception {
        Files.createDirectories(FileSystem.REMOTE_IMAGE_CACHE);
        assertNull(load(null));
        assertNull(load(""));
        assertNull(load("  "));
        assertNull(load("/?#"));
    }

    @Test
    void ignoresDirectoriesAndLoadsCachedImages() throws Exception {
        Path cache = Files.createDirectories(FileSystem.REMOTE_IMAGE_CACHE);
        Path directory = Files.createTempDirectory(cache, "httpsimageexample");
        Path image = Files.createTempFile(cache, "httpsimageexample", "png");
        try {
            assertNull(load(directory.getFileName().toString()));
            ImageIO.write(new BufferedImage(80, 40, BufferedImage.TYPE_INT_ARGB), "png", image.toFile());
            ImageIcon icon = load(image.getFileName().toString());
            assertEquals(60, icon.getIconWidth());
            assertEquals(30, icon.getIconHeight());
            String key = image.getFileName().toString();
            assertSame(icon.getImage(), load(key).getImage());
            assertEquals(40, new BackgroundImageWorker(null, key, 40, 40).doInBackground().getIconWidth());
            ImageIO.write(new BufferedImage(30, 90, BufferedImage.TYPE_INT_ARGB), "png", image.toFile());
            assertEquals(20, load(key).getIconWidth());
        } finally {
            Files.deleteIfExists(image);
            Files.deleteIfExists(directory);
        }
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
