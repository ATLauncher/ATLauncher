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
package com.atlauncher.data;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.List;
import java.util.jar.Manifest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import com.atlauncher.data.minecraft.loaders.LoaderVersion;
import com.electronwill.nightconfig.core.UnmodifiableConfig;
import com.electronwill.nightconfig.toml.TomlParser;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** Persist only display data. A valid stamp with no details also caches a negative lookup. */
public final class ModFileMetadata {
    private static final int FORMAT = 1;
    private static final int MAX_ENTRY_BYTES = 2 * 1024 * 1024;

    private final int metadataVersion;
    private final String fileName;
    private final long fileSize;
    private final long lastModified;
    private Details neoForge;
    private Details forge;
    private Details fabric;
    private Details quilt;
    private Details legacy;

    private ModFileMetadata(Path path, BasicFileAttributes attributes) {
        metadataVersion = FORMAT;
        fileName = path.getFileName().toString();
        fileSize = attributes.size();
        lastModified = attributes.lastModifiedTime().toMillis();
    }

    public boolean matches(Path path, BasicFileAttributes attributes) {
        return metadataVersion == FORMAT && path.getFileName().toString().equals(fileName)
            && fileSize == attributes.size() && lastModified == attributes.lastModifiedTime().toMillis();
    }

    static ModFileMetadata read(Path path, BasicFileAttributes attributes, boolean archive) throws IOException {
        ModFileMetadata result = new ModFileMetadata(path, attributes);
        if (archive) {
            try (ZipFile zip = new ZipFile(path.toFile())) {
                result.neoForge = toml(zip, "META-INF/neoforge.mods.toml");
                result.forge = toml(zip, "META-INF/mods.toml");
                result.fabric = json(zip, "fabric.mod.json");
                result.quilt = json(zip, "quilt.mod.json");
                result.legacy = json(zip, "mcmod.info");
            }
        }
        return result;
    }

    Details select(LoaderVersion loader) {
        if (loader != null) {
            if (loader.isNeoForge()) {
                return first(neoForge, forge, legacy, fabric, quilt);
            }
            if (loader.isForge()) {
                return first(legacy, forge, neoForge, fabric, quilt);
            }
            if (loader.isQuilt()) {
                return first(quilt, fabric, legacy, forge, neoForge);
            }
            if (loader.isFabric() || loader.isLegacyFabric()) {
                return first(fabric, legacy, quilt, forge, neoForge);
            }
        }
        return first(legacy, fabric, quilt, neoForge, forge);
    }

    private static Details first(Details... formats) {
        for (Details details : formats) {
            if (details != null) {
                return details;
            }
        }
        return null;
    }

    static final class Details {
        final String name;
        final String version;
        final String description;

        Details(String name, String version, String description) {
            this.name = name;
            this.version = version;
            this.description = description;
        }
    }

    private static byte[] bytes(ZipFile zip, String name) throws IOException {
        ZipEntry entry = zip.getEntry(name);
        if (entry == null || entry.getSize() < 0 || entry.getSize() > MAX_ENTRY_BYTES) {
            return null;
        }
        byte[] bytes = new byte[(int) entry.getSize()];
        try (DataInputStream input = new DataInputStream(zip.getInputStream(entry))) {
            input.readFully(bytes);
        }
        return bytes;
    }

    private static String entry(ZipFile zip, String name) throws IOException {
        byte[] data = bytes(zip, name);
        return data == null ? null : new String(data, StandardCharsets.UTF_8);
    }

    private static Details toml(ZipFile zip, String name) throws IOException {
        String text = entry(zip, name);
        if (text == null) {
            return null;
        }
        try {
            List<UnmodifiableConfig> mods = new TomlParser().parse(text).get("mods");
            if (mods == null || mods.isEmpty()) {
                return null;
            }
            UnmodifiableConfig mod = mods.get(0);
            String version = mod.get("version");
            if ("${file.jarVersion}".equals(version)) {
                byte[] manifest = bytes(zip, "META-INF/MANIFEST.MF");
                version = manifest == null ? null
                    : new Manifest(new ByteArrayInputStream(manifest))
                        .getMainAttributes().getValue("Implementation-Version");
            }
            return new Details(mod.get("displayName"), version, mod.get("description"));
        } catch (RuntimeException | IOException ignored) {
            // Other loader descriptors may still be usable.
            return null;
        }
    }

    private static String value(JsonObject object, String key) {
        JsonElement element = object == null ? null : object.get(key);
        return element != null && element.isJsonPrimitive() ? element.getAsString() : null;
    }

    private static Details json(ZipFile zip, String name) throws IOException {
        String text = entry(zip, name);
        if (text == null) {
            return null;
        }
        try {
            JsonElement root = JsonParser.parseString(text);
            if (root.isJsonArray()) {
                if (root.getAsJsonArray().size() == 0) {
                    return null;
                }
                root = root.getAsJsonArray().get(0);
            }
            JsonObject data = root.getAsJsonObject();
            if (data.has("quilt_loader")) {
                JsonObject loader = data.getAsJsonObject("quilt_loader");
                JsonObject metadata = loader.getAsJsonObject("metadata");
                return new Details(value(metadata, "name"), value(loader, "version"), value(metadata, "description"));
            }
            return new Details(value(data, "name"), value(data, "version"), value(data, "description"));
        } catch (RuntimeException ignored) {
            // A malformed descriptor should not prevent using another format in the same archive.
            return null;
        }
    }
}
