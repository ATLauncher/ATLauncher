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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Lock;

import javax.swing.ImageIcon;

import com.atlauncher.utils.AtomicFileWriter;
import com.atlauncher.utils.ThumbnailCache;
import com.google.common.hash.Hashing;
import com.google.common.util.concurrent.Striped;

import okhttp3.Call;
import okhttp3.Request;
import okhttp3.Response;

final class RemoteImageCache {
    private static final Striped<Lock> LOCKS = Striped.lock(128);
    private static final long RECHECK_MILLIS = TimeUnit.DAYS.toMillis(1);
    private final Path directory;
    private final Call.Factory client;

    RemoteImageCache(Path directory, Call.Factory client) {
        this.directory = directory;
        this.client = client;
    }

    ImageIcon load(String url, String revision, int width, int height) throws IOException, InterruptedException {
        // Preserve query strings and punctuation, including Technic's version parameter.
        String key = Hashing.sha256().hashString(url, StandardCharsets.UTF_8).toString();
        Path image = directory.resolve(key + ".image");
        Path metadata = directory.resolve(key + ".properties");
        Lock lock = LOCKS.get(image);
        lock.lockInterruptibly();
        try {
            boolean cached = Files.isRegularFile(image);
            Properties previous = cached ? readMetadata(metadata) : new Properties();
            // Unified results may omit a revision supplied by the platform-specific listing.
            boolean changed = revision != null && !revision.equals(previous.getProperty("revision"));
            long now = System.currentTimeMillis();
            if (!changed && !previous.isEmpty()) {
                long age = now - Files.getLastModifiedTime(metadata).toMillis();
                if (age >= 0 && age < RECHECK_MILLIS) {
                    return ThumbnailCache.loadRemote(image, width, height);
                }
            }

            Request.Builder request = new Request.Builder().url(url);
            if (!changed) {
                if (previous.containsKey("etag")) {
                    request.header("If-None-Match", previous.getProperty("etag"));
                }
                if (previous.containsKey("modified")) {
                    request.header("If-Modified-Since", previous.getProperty("modified"));
                }
            }
            try (Response response = client.newCall(request.build()).execute()) {
                if (response.code() == 304 && cached && !changed) {
                    Files.setLastModifiedTime(metadata, FileTime.fromMillis(now));
                } else if (response.code() == 200 && response.body() != null) {
                    ImageIcon icon = storeImage(response, image, width, height);
                    if (icon != null) {
                        saveMetadata(metadata, revision, response);
                        return icon;
                    }
                }
            } catch (IOException ignored) {
                // Offline or failed refresh. Keep the previous revision and retry on the next load.
            }
            if (!Files.isRegularFile(image)) {
                // Older launchers stored originals under a lossy URL key. Only use these offline.
                image = directory.resolve(url.replaceAll("[^A-Za-z0-9]", ""));
            }
            return Files.isRegularFile(image) ? ThumbnailCache.loadRemote(image, width, height) : null;
        } finally {
            lock.unlock();
        }
    }

    private ImageIcon storeImage(Response response, Path image, int width, int height) throws IOException {
        Files.createDirectories(directory);
        Path temp = Files.createTempFile(directory, "image-", ".tmp");
        try {
            Files.copy(response.body().byteStream(), temp, StandardCopyOption.REPLACE_EXISTING);
            // Decode before publishing. A broken response must not replace a working icon.
            ImageIcon icon = ThumbnailCache.loadRemote(temp, width, height);
            if (icon != null) {
                Files.move(temp, image, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            }
            return icon;
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static Properties readMetadata(Path path) {
        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(path)) {
            properties.load(input);
            return properties;
        } catch (IOException | IllegalArgumentException ignored) {
            return new Properties();
        }
    }

    private static void saveMetadata(Path path, String revision, Response response) throws IOException {
        Properties properties = new Properties();
        properties.setProperty("revision", revision == null ? "" : revision);
        if (response.header("ETag") != null) {
            properties.setProperty("etag", response.header("ETag"));
        }
        if (response.header("Last-Modified") != null) {
            properties.setProperty("modified", response.header("Last-Modified"));
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        properties.store(bytes, null);
        AtomicFileWriter.write(path, bytes.toByteArray());
    }
}
