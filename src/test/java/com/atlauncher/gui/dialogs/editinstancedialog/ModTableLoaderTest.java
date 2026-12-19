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
package com.atlauncher.gui.dialogs.editinstancedialog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Collections;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.atlauncher.Gsons;
import com.atlauncher.data.DisableableMod;
import com.atlauncher.data.ModFileMetadata;
import com.atlauncher.data.Server;
import com.atlauncher.data.Type;
import com.atlauncher.data.minecraft.loaders.LoaderVersion;

class ModTableLoaderTest {
    @TempDir
    Path root;
    private final Server server = new Server();
    private Path jar;

    @BeforeEach
    void setup() throws IOException {
        server.ROOT = root;
        server.minecraftVersion = "1.21.1";
        server.loaderVersion = new LoaderVersion("21.1", false, "NeoForge");
        jar = Files.createDirectory(root.resolve("mods")).resolve("example.jar");
    }

    private void write(String version) throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
            entry(zip, "META-INF/neoforge.mods.toml", "[[mods]]\nmodId='example'\ndisplayName='Example'\n"
                + "description='A NeoForge mod'\nversion='" + version + "'\n");
            entry(zip, "META-INF/MANIFEST.MF", "Manifest-Version: 1.0\nImplementation-Version: 2.3.4\n\n");
            entry(zip, "fabric.mod.json", "{\"name\":\"Fabric variant\",\"version\":\"5.0\"}");
        }
    }

    private static void entry(ZipOutputStream zip, String name, String contents) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(contents.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private ModTableLoader scan() {
        ModTableLoader loader = new ModTableLoader(server, Collections.singletonList(jar.getParent()),
            Collections.singletonList(Type.mods));
        loader.scan();
        return loader;
    }

    @Test
    void persistsNeoForgeDetailsAndResolvesManifestWithoutReopeningUnchangedArchive() throws IOException {
        write("${file.jarVersion}");
        ModTableLoader first = scan();
        assertTrue(server.mods.isEmpty());
        assertTrue(first.applyChanges());
        assertEquals("Example", first.rows.get(0)[2]);
        assertEquals("2.3.4", first.rows.get(0)[3]);
        DisableableMod restored = Gsons.DEFAULT.fromJson(Gsons.DEFAULT.toJson(server.mods.get(0)), DisableableMod.class);
        server.mods.set(0, restored);
        assertEquals("A NeoForge mod", restored.getDescriptionFromFile(server, jar));
        ModTableLoader cached = scan();
        assertFalse(cached.applyChanges());
        assertEquals("Example", cached.rows.get(0)[2]);
        server.loaderVersion = new LoaderVersion("0.16", false, "Fabric");
        assertEquals("Fabric variant", scan().rows.get(0)[2]);
    }

    @Test
    void detectsSizeTimestampAndFilenameIndependently() throws IOException {
        write("1");
        assertTrue(scan().applyChanges());
        DisableableMod mod = server.mods.get(0);
        ModFileMetadata before = mod.fileMetadata;
        FileTime original = Files.getLastModifiedTime(jar);
        Files.setLastModifiedTime(jar, FileTime.fromMillis(original.toMillis() + 10000));
        assertTrue(scan().applyChanges());
        assertNotSame(before, mod.fileMetadata);
        FileTime time = Files.getLastModifiedTime(jar);
        write("longer-version-123456789");
        Files.setLastModifiedTime(jar, time);
        ModTableLoader changed = scan();
        assertEquals("longer-version-123456789", changed.rows.get(0)[3]);
        assertTrue(changed.applyChanges());
        mod.curseForgeProjectId = 123;
        Path disabled = Files.move(jar, jar.resolveSibling("example.jar.disabled"));
        assertTrue(scan().applyChanges());
        assertSame(mod, server.mods.get(0));
        assertTrue(mod.disabled);
        assertEquals(123, mod.curseForgeProjectId);
        Files.move(disabled, jar);
        assertTrue(scan().applyChanges());
        assertFalse(mod.disabled);
        Files.move(jar, jar.resolveSibling("renamed.jar"));
        assertTrue(scan().applyChanges());
        assertEquals(1, server.mods.size());
        assertEquals("renamed.jar", server.mods.get(0).file);
        Files.delete(jar.resolveSibling("renamed.jar"));
        assertTrue(scan().applyChanges());
        assertTrue(server.mods.isEmpty());
    }

    @Test
    void readsInlineNeoForgeMetadataAndInvalidatesOldFormats() throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
            entry(zip, "META-INF/neoforge.mods.toml",
                "mods = [{modId='example', displayName='Inline', version='4.1'}]");
        }
        assertTrue(scan().applyChanges());
        DisableableMod original = server.mods.get(0);
        String old = Gsons.DEFAULT_SLIM.toJson(original).replace("\"metadataVersion\":1", "\"metadataVersion\":0");
        server.mods.set(0, Gsons.DEFAULT.fromJson(old, DisableableMod.class));
        ModTableLoader next = scan();
        assertTrue(next.applyChanges());
        assertEquals("Inline", next.rows.get(0)[2]);
        assertEquals("4.1", next.rows.get(0)[3]);
    }

    @Test
    void handlesAnExistingPackWithoutParsingItAsAJar() throws IOException {
        Path packs = Files.createDirectory(root.resolve("resourcepacks"));
        Files.write(packs.resolve("example.zip"), new byte[] { 1, 2, 3 });
        ModTableLoader first = new ModTableLoader(server, Collections.singletonList(packs),
            Collections.singletonList(Type.resourcepack));
        first.scan();
        assertTrue(first.applyChanges());
        assertTrue(server.mods.get(0).fileMetadata != null);
        ModTableLoader second = new ModTableLoader(server, Collections.singletonList(packs),
            Collections.singletonList(Type.resourcepack));
        second.scan();
        assertFalse(second.applyChanges());
    }

    @Test
    void persistsMissingDescriptorsAndAllowsForcedRefresh() throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
            entry(zip, "other.txt", "no descriptor");
        }
        server.mods.add(DisableableMod.generateMod(jar.toFile(), Type.mods, true));
        assertTrue(scan().applyChanges());
        DisableableMod mod = Gsons.DEFAULT.fromJson(Gsons.DEFAULT.toJson(server.mods.get(0)), DisableableMod.class);
        server.mods.set(0, mod);
        ModFileMetadata cached = mod.fileMetadata;
        assertFalse(scan().applyChanges());
        assertSame(cached, mod.fileMetadata);
        mod.scanInternalModMetadata(jar);
        assertNotSame(cached, mod.fileMetadata);
    }
}
