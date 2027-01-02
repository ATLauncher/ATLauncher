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
package com.atlauncher.dbus;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.File;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DBusUtilsTest {
    @TempDir
    Path temp;

    @Test
    void testFileUriIsConvertedToFile() {
        File original = temp.resolve("Hardcore Modpack 26.3.mrpack").toFile();

        File converted = DBusUtils.uriToFile(original.toURI().toString());

        assertEquals(original.getAbsoluteFile(), converted.getAbsoluteFile());
    }

    @Test
    void testPlainPathIsKept() {
        assertEquals(new File("HardcoreModpack.zip"), DBusUtils.uriToFile("HardcoreModpack.zip"));
    }

    @Test
    void testNonFileUriIsNotTreatedAsFileUri() {
        assertEquals(new File("https://example.com/pack.zip"),
                DBusUtils.uriToFile("https://example.com/pack.zip"));
    }
}
