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
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import javax.imageio.ImageIO;
import javax.swing.ImageIcon;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

class RemoteImageCacheTest {
    private static final String URL = "https://example.org/pack.png?123";
    private static final String MODIFIED = "Sun, 06 Nov 1994 08:49:37 GMT";
    @TempDir
    Path directory;
    private final List<Request> requests = new ArrayList<>();
    private int status = 200;
    private byte[] bytes;

    private RemoteImageCache cache() {
        return new RemoteImageCache(directory, new OkHttpClient.Builder().addInterceptor(chain -> {
            requests.add(chain.request());
            if (status == 0) {
                throw new IOException("offline");
            }
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(status).message("test").header("ETag", "\"abc\"").header("Last-Modified", MODIFIED)
                    .body(ResponseBody.create(bytes, null)).build();
        }).build());
    }

    private static byte[] image(int color) throws IOException {
        BufferedImage image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
        image.setRGB(0, 0, color);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, "png", output);
        return output.toByteArray();
    }

    private ImageIcon load(String revision) throws Exception {
        return cache().load(URL, revision, 1, 1);
    }

    private void expire() throws IOException {
        try (Stream<Path> files = Files.list(directory)) {
            Path metadata = files.filter(p -> p.toString().endsWith(".properties")).findFirst().get();
            Files.setLastModifiedTime(metadata, FileTime.fromMillis(1000000));
        }
    }

    @Test
    void prefetchedProjectIconIsReusedAcrossSizesAndCacheInstances() throws Exception {
        bytes = image(0xff0000);
        int size = BackgroundImageWorker.PROJECT_ICON_SIZE;
        assertEquals(size, cache().load(URL, null, size, size).getIconWidth());
        assertEquals(46, cache().load(URL, null, 46, 46).getIconWidth());
        assertEquals(size, cache().load(URL, null, size, size).getIconWidth());
        assertEquals(1, requests.size());
    }

    @Test
    void changedProviderRevisionBypassesFreshCacheAndValidators() throws Exception {
        bytes = image(0xff0000);
        ImageIcon first = load("first");
        assertSame(first.getImage(), load(null).getImage());
        assertSame(first.getImage(), load("first").getImage());
        assertEquals(1, requests.size());

        bytes = image(0x0000ff);
        assertEquals(0xff0000ff, ((BufferedImage) load("second").getImage()).getRGB(0, 0));
        assertEquals(2, requests.size());
        assertNull(requests.get(1).header("If-None-Match"));
        assertNull(requests.get(1).header("If-Modified-Since"));
    }

    @Test
    void revalidatesSameUrlAndHandlesUnchangedAndReplacedImages() throws Exception {
        bytes = image(0xff0000);
        ImageIcon first = load(null);
        expire();
        status = 304;
        assertSame(first.getImage(), load(null).getImage());
        assertEquals("\"abc\"", requests.get(1).header("If-None-Match"));
        assertEquals(MODIFIED, requests.get(1).header("If-Modified-Since"));
        load(null);
        assertEquals(2, requests.size());

        expire();
        status = 200;
        bytes = image(0x00ff00);
        assertEquals(0xff00ff00, ((BufferedImage) load(null).getImage()).getRGB(0, 0));
    }

    @Test
    void failedRefreshDoesNotReplaceGoodImageOrMarkRevisionCurrent() throws Exception {
        bytes = image(0xff0000);
        ImageIcon first = load("first");
        status = 0;
        assertSame(first.getImage(), load("second").getImage());
        status = 200;
        bytes = new byte[] { 1, 2, 3 };
        assertSame(first.getImage(), load("second").getImage());
        bytes = image(0x0000ff);
        assertEquals(0xff0000ff, ((BufferedImage) load("second").getImage()).getRGB(0, 0));
        assertEquals(4, requests.size());
    }

    @Test
    void offlineFallbackOnlyReadsRegularLegacyFiles() throws Exception {
        status = 0;
        Path legacy = directory.resolve("httpsexampleorgpackpng123");
        Files.createDirectory(legacy);
        assertNull(load(null));
        Files.delete(legacy);
        Files.write(legacy, image(0xff0000));
        assertEquals(0xffff0000, ((BufferedImage) load(null).getImage()).getRGB(0, 0));
    }

    @Test
    void retainsQueryPunctuationInCacheKey() throws Exception {
        bytes = image(0xff0000);
        load(null);
        cache().load(URL.replace("?123", "?1-23"), null, 1, 1);
        assertEquals(2, requests.size());
    }
}
