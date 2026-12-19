package com.atlauncher.workers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.imageio.ImageIO;
import javax.swing.ImageIcon;

import org.junit.jupiter.api.Test;

import com.atlauncher.FileSystem;
import com.atlauncher.data.curseforge.CurseForgeAttachment;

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
        } finally {
            Files.deleteIfExists(image);
            Files.deleteIfExists(directory);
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
