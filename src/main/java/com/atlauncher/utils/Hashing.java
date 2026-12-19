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

import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import com.atlauncher.managers.LogManager;
import com.google.common.hash.HashCode;

public final class Hashing {
    public static final HashCode EMPTY_HASH_CODE = HashCode.fromBytes(new byte[1]);

    public static HashCode md5(String str) {
        if (str == null || str.isEmpty()) {
            return EMPTY_HASH_CODE;
        }

        return com.google.common.hash.Hashing.md5().hashString(str, StandardCharsets.UTF_8);
    }

    public static HashCode md5(Path file) {
        if (!Files.exists(file)) {
            return EMPTY_HASH_CODE;
        }

        try {
            return com.google.common.io.Files.asByteSource(file.toFile()).hash(com.google.common.hash.Hashing.md5());
        } catch (IOException e) {
            LogManager.logStackTrace("Error hashing (MD5) file " + file.toAbsolutePath().toString(), e);
            return EMPTY_HASH_CODE;
        }
    }

    public static HashCode sha1(Path file) {
        if (!Files.exists(file)) {
            return EMPTY_HASH_CODE;
        }

        try {
            return com.google.common.io.Files.asByteSource(file.toFile()).hash(com.google.common.hash.Hashing.sha1());
        } catch (IOException e) {
            LogManager.logStackTrace("Error hashing (SHA1) file " + file.toAbsolutePath().toString(), e);
            return EMPTY_HASH_CODE;
        }
    }

    public static HashCode sha256(Path file) {
        if (!Files.exists(file)) {
            return EMPTY_HASH_CODE;
        }

        try {
            return com.google.common.io.Files.asByteSource(file.toFile()).hash(com.google.common.hash.Hashing.sha256());
        } catch (IOException e) {
            LogManager.logStackTrace("Error hashing (SHA256) file " + file.toAbsolutePath().toString(), e);
            return EMPTY_HASH_CODE;
        }
    }

    public static HashCode sha512(Path file) {
        if (!Files.exists(file)) {
            return EMPTY_HASH_CODE;
        }

        try {
            return com.google.common.io.Files.asByteSource(file.toFile()).hash(com.google.common.hash.Hashing.sha512());
        } catch (IOException e) {
            LogManager.logStackTrace("Error hashing (SHA512) file " + file.toAbsolutePath().toString(), e);
            return EMPTY_HASH_CODE;
        }
    }

    public static long murmur(Path file) throws IOException {
        if (!Files.exists(file)) {
            return -1L;
        }

        // CurseForge seeds Murmur2 with the length after stripping whitespace.
        // Count first so large mod jars never need to be held in memory.
        try (FileInputStream input = new FileInputStream(file.toFile())) {
            byte[] buffer = new byte[64 * 1024];
            int length = 0;
            int count;
            while ((count = input.read(buffer)) != -1) {
                for (int i = 0; i < count; i++) {
                    if (!isFingerprintWhitespace(buffer[i])) {
                        length++;
                    }
                }
            }
            input.getChannel().position(0);
            return fingerprint(input, buffer, length);
        }
    }

    private static boolean isFingerprintWhitespace(byte value) {
        return value == 9 || value == 10 || value == 13 || value == 32;
    }

    private static long fingerprint(FileInputStream input, byte[] buffer, int length) throws IOException {
        final int multiplier = 0x5bd1e995;
        int hash = 1 ^ length;
        int pending = 0;
        int count;
        while ((count = input.read(buffer, pending, buffer.length - pending)) != -1) {
            int end = pending + count;
            for (int i = pending; i < end; i++) {
                byte value = buffer[i];
                if (!isFingerprintWhitespace(value)) {
                    buffer[pending++] = value;
                }
            }
            int offset = 0;
            while (offset + 4 <= pending) {
                int word = (buffer[offset] & 255) | ((buffer[offset + 1] & 255) << 8)
                        | ((buffer[offset + 2] & 255) << 16) | (buffer[offset + 3] << 24);
                word *= multiplier;
                word ^= word >>> 24;
                hash = (hash * multiplier) ^ (word * multiplier);
                offset += 4;
            }
            pending -= offset;
            System.arraycopy(buffer, offset, buffer, 0, pending);
        }
        // Match com.sangupta Murmur2's signed tail bytes, including high-bit values.
        if (pending > 0) {
            for (int i = 0; i < pending; i++) {
                hash ^= buffer[i] << (8 * i);
            }
            hash *= multiplier;
        }
        hash ^= hash >>> 13;
        hash *= multiplier;
        hash ^= hash >>> 15;
        return Integer.toUnsignedLong(hash);
    }

    public static HashCode toHashCode(String hash) {
        if (hash == null || hash.length() < 2 || hash.length() % 2 != 0) {
            return EMPTY_HASH_CODE;
        }

        return HashCode.fromString(hash);
    }
}
