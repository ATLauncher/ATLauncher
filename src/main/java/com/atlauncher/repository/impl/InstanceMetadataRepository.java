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
package com.atlauncher.repository.impl;

import java.io.BufferedWriter;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.concurrent.locks.Lock;
import java.util.function.Predicate;

import com.atlauncher.Gsons;
import com.atlauncher.data.Instance;
import com.atlauncher.managers.LogManager;
import com.atlauncher.utils.AtomicFileWriter;
import com.google.common.util.concurrent.Striped;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonSyntaxException;

import okio.Buffer;

public final class InstanceMetadataRepository {
    public static final String PRIMARY = "instance.json";
    public static final String BACKUP = PRIMARY + ".bak";

    // The installer and the instances tab can hold different objects for the same directory.
    private static final Striped<Lock> LOCKS = Striped.lock(64);

    private InstanceMetadataRepository() {}

    public static boolean isMetadataFile(String name) {
        return PRIMARY.equalsIgnoreCase(name) || BACKUP.equalsIgnoreCase(name);
    }

    public static final class LoadResult {
        public final Instance instance;
        public final Path restoredFrom;

        private LoadResult(Instance instance, Path restoredFrom) {
            this.instance = instance;
            this.restoredFrom = restoredFrom;
        }
    }

    private static boolean missing(String value) {
        return value == null || value.trim().isEmpty();
    }

    private static Instance parse(Path root, byte[] bytes) {
        Instance instance;
        try {
            InputStreamReader reader = new InputStreamReader(new ByteArrayInputStream(bytes),
                StandardCharsets.UTF_8.newDecoder());
            instance = Gsons.DEFAULT.fromJson(reader, Instance.class);
        } catch (IllegalArgumentException | IllegalStateException | NullPointerException e) {
            // Custom adapters (e.g. timestamps and libraries) may throw directly on malformed fields.
            throw new JsonSyntaxException("Invalid instance metadata", e);
        }
        // Both legacy and modern clients need these fields. Their argument formats differ.
        if (instance == null || instance.launcher == null || missing(instance.launcher.name) || missing(instance.id)
            || missing(instance.mainClass) || instance.libraries == null
            || instance.downloads == null || instance.downloads.client == null || missing(instance.downloads.client.url)
            || instance.assetIndex == null || missing(instance.assetIndex.id) || missing(instance.assetIndex.url)) {
            throw new JsonSyntaxException("Missing required instance metadata");
        }
        instance.ROOT = root;
        return instance;
    }

    // FileChannel can cache a direct buffer as large as the entire pack manifest
    // on each loading thread. Bound individual reads, just as we do for writes.
    private static byte[] readMetadata(Path path) throws IOException {
        try (DataInputStream input = new DataInputStream(Files.newInputStream(path))) {
            byte[] bytes = new byte[Math.toIntExact(Files.size(path))];
            for (int offset = 0; offset < bytes.length;) {
                int count = Math.min(bytes.length - offset, 64 * 1024);
                input.readFully(bytes, offset, count);
                offset += count;
            }
            if (input.read() != -1) {
                throw new IOException("Instance metadata changed while reading " + path);
            }
            return bytes;
        }
    }

    public static LoadResult load(Path root) throws IOException {
        Lock lock = LOCKS.get(root.toAbsolutePath().normalize());
        lock.lock();
        try {
            Path file = root.resolve(PRIMARY);
            try {
                byte[] original = readMetadata(file);
                Instance instance = parse(root, original);
                backup(root, original, false);
                return new LoadResult(instance, null);
            } catch (NoSuchFileException | JsonParseException invalid) {
                // Access errors are not evidence of damage. Only missing or invalid files reach here.
                if (invalid instanceof NoSuchFileException) {
                    LogManager.error("Missing instance metadata: " + file);
                } else {
                    LogManager.logStackTrace("Corrupt instance metadata: " + file, invalid, false);
                }
                Path backup = root.resolve(BACKUP);
                LogManager.info("Attempting to restore " + file + " from " + BACKUP);
                byte[] bytes;
                Instance instance;
                try {
                    bytes = readMetadata(backup);
                    instance = parse(root, bytes);
                } catch (IOException | JsonParseException ex) {
                    String reason = ex instanceof NoSuchFileException ? "missing"
                        : ex instanceof JsonParseException ? "corrupt" : "unreadable";
                    throw new IOException("Cannot restore " + file + " because " + BACKUP + " is " + reason, ex);
                }
                try {
                    AtomicFileWriter.write(file, bytes);
                } catch (IOException e) {
                    throw new IOException("Failed to write restored instance metadata to " + file, e);
                }
                LogManager.info("Restored " + file + " from " + BACKUP);
                return new LoadResult(instance, backup);
            }
        } finally {
            lock.unlock();
        }
    }

    public static void save(Instance instance) throws IOException {
        Path root = instance.getRoot();
        Lock lock = LOCKS.get(root.toAbsolutePath().normalize());
        lock.lock();
        try {
            write(root, Gsons.DEFAULT, instance);
        } finally {
            lock.unlock();
        }
    }

    // Always refresh the backup at launch, even when only the play statistics changed.
    public static boolean updateLaunchState(Path root, Predicate<JsonObject> merge) throws IOException {
        Lock lock = LOCKS.get(root.toAbsolutePath().normalize());
        lock.lock();
        try {
            byte[] bytes = readMetadata(root.resolve(PRIMARY));
            parse(root, bytes);
            JsonObject settings = Gsons.DEFAULT.fromJson(new String(bytes, StandardCharsets.UTF_8), JsonObject.class);
            boolean applied = merge.test(settings);
            write(root, Gsons.DEFAULT_WITH_NULLS, settings);
            return applied;
        } finally {
            lock.unlock();
        }
    }

    private static void write(Path root, Gson gson, Object metadata) throws IOException {
        // Encode directly into segments instead of materializing a multi-megabyte
        // JSON String and its growing character buffer alongside the UTF-8 bytes.
        Buffer buffer = new Buffer();
        try (Writer writer = new BufferedWriter(new OutputStreamWriter(buffer.outputStream(), StandardCharsets.UTF_8))) {
            gson.toJson(metadata, writer);
        }
        byte[] bytes = buffer.readByteArray();
        parse(root, bytes);
        AtomicFileWriter.write(root.resolve(PRIMARY), bytes);
        backup(root, bytes, true);
    }

    // Avoid reading the entire backup during startup. The next launch or save replaces it.
    private static void backup(Path root, byte[] bytes, boolean refresh) {
        Path backup = root.resolve(BACKUP);
        try {
            String action;
            if (Files.notExists(backup)) {
                action = "Created initial";
            } else if (Files.size(backup) == 0) {
                LogManager.warn("Empty instance backup: " + backup);
                action = "Recreated";
            } else if (refresh) {
                action = "Updated";
            } else {
                return;
            }
            AtomicFileWriter.write(backup, bytes);
            LogManager.info(action + " instance backup: " + backup);
        } catch (IOException e) {
            LogManager.logStackTrace("Could not back up instance metadata in " + root, e, false);
        }
    }
}
