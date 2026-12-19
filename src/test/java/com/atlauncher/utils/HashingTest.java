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
package com.atlauncher.utils;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Random;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.sangupta.murmur.Murmur2;

class HashingTest {
    @Test
    void matchesReferenceAcrossBufferBoundaries(@TempDir Path temp) throws Exception {
        Path file = temp.resolve("mod.jar");
        Random random = new Random(42);
        for (int length : new int[] { 0, 65535, 65536, 65537, 131072, 524289 }) {
            byte[] bytes = new byte[length];
            random.nextBytes(bytes);
            Files.write(file, bytes);
            ByteArrayOutputStream filtered = new ByteArrayOutputStream();
            for (byte b : bytes) {
                if (b != 9 && b != 10 && b != 13 && b != 32) {
                    filtered.write(b);
                }
            }
            assertEquals(Murmur2.hash(filtered.toByteArray(), filtered.size(), 1L), Hashing.murmur(file));
        }
    }

    @Test
    void curseForgeFingerprintUsesOnlyTheFilteredPrefix(@TempDir Path temp) throws Exception {
        Path file = temp.resolve("mod.jar");
        assertEquals(-1L, Hashing.murmur(file));
        byte[] payload = { 0, -1, 1, 2, -128, 11, 12, 3 };
        for (int length = 0; length <= payload.length; length++) {
            byte[] filtered = Arrays.copyOf(payload, length);
            byte[] data = new byte[length + 4];
            data[0] = 9;
            data[1] = 10;
            System.arraycopy(filtered, 0, data, 2, length);
            data[length + 2] = 13;
            data[length + 3] = 32;
            Files.write(file, data);
            assertEquals(Murmur2.hash(filtered, length, 1L), Hashing.murmur(file));
        }
    }
}
