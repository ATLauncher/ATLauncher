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
package com.atlauncher.data.modrinth.pack;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.Collections;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.atlauncher.data.json.Mod;
import com.atlauncher.data.json.ModType;
import com.atlauncher.utils.FileUtils;

class ModrinthModpackFileTest {
    private ModrinthModpackFile entry(String path) {
        ModrinthModpackFile file = new ModrinthModpackFile();
        file.path = path;
        file.downloads = Collections.singletonList("https://example.invalid/test.jar");
        file.hashes = Collections.emptyMap();
        return file;
    }

    @Test
    void rejectsMixedSeparatorTraversal() {
        assertThrows(IllegalArgumentException.class, () -> entry("mods\\../outside.jar").convertToMod(false));
    }

    @Test
    void rejectsInvalidComponents() {
        for (String path : new String[] { "/mods/a.jar", "\\mods\\a.jar", "C:/mods/a.jar", "C:mods/a.jar",
                "mods/C:a.jar", "mods//a.jar", "mods/./a.jar", "../mods/a.jar", "mods/..", "mods/.", "mods/" }) {
            assertThrows(IllegalArgumentException.class, () -> entry(path).convertToMod(true), path);
        }
    }

    @Test
    void normalizesBeforeSplittingAndClassifying(@TempDir Path downloads) {
        Mod mod = entry("resourcepacks\\nested/pack.zip").convertToMod(false);
        assertEquals("resourcepacks/nested", mod.path);
        assertEquals("pack.zip", mod.getFile());
        assertEquals(ModType.resourcepack, mod.type);
        assertEquals(downloads.resolve("pack.zip"), FileUtils.resolveInside(downloads, mod.getFile()));
    }

    @Test
    void rejectsUnsafeFinalDownloadTarget(@TempDir Path downloads) {
        for (String name : new String[] { "../outside.jar", "..\\outside.jar", "C:outside.jar", "/outside.jar" }) {
            assertThrows(IllegalArgumentException.class, () -> FileUtils.resolveInside(downloads, name), name);
        }
    }
}
