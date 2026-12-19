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

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockStatic;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;
import org.zeroturnaround.zip.NameMapper;
import org.zeroturnaround.zip.ZipUtil;

class ArchiveUtilsTest {
    @TempDir
    Path temp;

    private Path archive(String... names) throws IOException {
        Path zip = temp.resolve("pack.zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
            for (String name : names) {
                out.putNextEntry(new ZipEntry(name));
                if (!name.endsWith("/")) {
                    out.write(42);
                }
                out.closeEntry();
            }
        }
        return zip;
    }

    @Test
    void bothExtractorsAcceptCurrentDirectoryPrefix() throws IOException {
        Path zip = archive("./mods/a.txt");
        Path primary = temp.resolve("primary");
        Path fallback = temp.resolve("fallback");
        assertTrue(ArchiveUtils.extract(zip, primary));
        assertTrue(ArchiveUtils.extractWithCommons(zip, fallback, name -> name));
        assertArrayEquals(new byte[] { 42 }, Files.readAllBytes(primary.resolve("mods/a.txt")));
        assertArrayEquals(new byte[] { 42 }, Files.readAllBytes(fallback.resolve("mods/a.txt")));
    }

    @Test
    void bothExtractorsRejectTraversalInZipEntryNames() throws IOException {
        for (String entry : new String[] { "../outside.txt", "./../outside.txt", "mods/../../outside.txt",
                "mods\\..\\../outside.txt" }) {
            Path zip = archive(entry);
            assertFalse(ArchiveUtils.extract(zip, temp.resolve("primary")), entry);
            assertFalse(Files.exists(temp.resolve("outside.txt")), entry);
            assertFalse(ArchiveUtils.extractWithCommons(zip, temp.resolve("fallback"), name -> name), entry);
            assertFalse(Files.exists(temp.resolve("outside.txt")), entry);
        }
    }

    @Test
    void rejectsTraversal() throws IOException {
        Path zip = archive("mods/a.txt", "../outside.txt");
        boolean extracted = ArchiveUtils.extract(zip, temp.resolve("pack"));
        assertFalse(Files.exists(temp.resolve("outside.txt")));
        assertFalse(extracted);
    }

    @Test
    void fallbackRejectsTraversalAndPreservesExistingFile() throws IOException {
        Path outside = Files.write(temp.resolve("outside.txt"), new byte[] { 7 });
        Path zip = archive("mods/a.txt", "../outside.txt");
        assertFalse(ArchiveUtils.extractWithCommons(zip, temp.resolve("pack"), name -> name));
        assertArrayEquals(new byte[] { 7 }, Files.readAllBytes(outside));
    }

    @Test
    void bothExtractorsCheckMappedNames() throws IOException {
        Path zip = archive("safe.txt");
        Path root = temp.resolve("pack");
        for (String mapped : new String[] { "..\\outside.txt", "../pack-other/file.txt",
                "/absolute.txt", "C:relative.txt", "C:\\absolute.txt", "\\\\host\\share\\file", "." }) {
            assertFalse(ArchiveUtils.extract(zip, root, name -> mapped), mapped);
            assertFalse(ArchiveUtils.extractWithCommons(zip, root, name -> mapped), mapped);
        }
        assertFalse(Files.exists(temp.resolve("outside.txt")));
        assertFalse(Files.exists(temp.resolve("pack-other")));
    }

    @Test
    void bothExtractorsSupportNestedMappedAndSkippedFiles() throws IOException {
        Path zip = archive("mods/", "mods/a.txt", "skip");
        NameMapper mapper = name -> name.equals("skip") ? null : name.replace("mods", "config");
        Path primary = temp.resolve("primary");
        Path fallback = temp.resolve("fallback");
        assertTrue(ArchiveUtils.extract(zip, primary, mapper));
        assertTrue(ArchiveUtils.extractWithCommons(zip, fallback, mapper));
        for (Path root : new Path[] { primary, fallback }) {
            assertArrayEquals(new byte[] { 42 }, Files.readAllBytes(root.resolve("config/a.txt")));
            assertFalse(Files.exists(root.resolve("skip")));
        }
    }

    @Test
    void preservesLegacyPackFilenameCompatibility() throws IOException {
        String name = "overrides/resourcepacks/?cAdvanced GUI ?8DARK.zip";
        Path zip = archive(name);
        String expected = File.separatorChar == '\\' ? name.replace("?", "") : name;
        Path primary = temp.resolve("primary");
        Path fallback = temp.resolve("fallback");
        assertTrue(ArchiveUtils.extract(zip, primary));
        assertTrue(ArchiveUtils.extractWithCommons(zip, fallback, entry -> entry));
        assertTrue(Files.exists(primary.resolve(expected)));
        assertTrue(Files.exists(fallback.resolve(expected)));
    }

    @Test
    void handlesLegacyZipEncoding() throws IOException {
        Path zip = temp.resolve("legacy.zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip), StandardCharsets.ISO_8859_1)) {
            out.putNextEntry(new ZipEntry("resourcepacks/\u00a7cAdvanced.zip"));
            out.write(42);
            out.closeEntry();
        }
        assertTrue(ArchiveUtils.extract(zip, temp.resolve("pack")));
        try (java.util.stream.Stream<Path> files = Files.list(temp.resolve("pack/resourcepacks"))) {
            assertEquals(1, files.count());
        }
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void rejectsTraversalAfterWindowsFilenameCleanup() throws IOException {
        Path zip = archive(".?./outside.txt");
        assertFalse(ArchiveUtils.extract(zip, temp.resolve("pack")));
        assertFalse(ArchiveUtils.extractWithCommons(zip, temp.resolve("pack"), name -> name));
        assertFalse(Files.exists(temp.resolve("outside.txt")));
    }

    @Test
    void doesNotRetryRejectedEntryWithCommons() throws IOException {
        Path zip = archive("safe.txt");
        AtomicInteger calls = new AtomicInteger();
        assertFalse(ArchiveUtils.extract(zip, temp.resolve("pack"), name -> {
            calls.incrementAndGet();
            return "../outside.txt";
        }));
        assertEquals(1, calls.get());
        assertFalse(Files.exists(temp.resolve("outside.txt")));
    }

    @Test
    void decoderFailureFallsBackAndChecksEveryEntry() throws IOException {
        // Simulate the JDK 8 decoder error from #474 independently of the JDK running the tests.
        try (MockedStatic<ZipUtil> primary = mockStatic(ZipUtil.class)) {
            primary.when(() -> ZipUtil.unpack(any(File.class), any(File.class), any(NameMapper.class)))
                    .thenThrow(new IllegalArgumentException("MALFORMED"));

            String name = "resourcepacks/?cAdvanced.zip";
            String expected = File.separatorChar == '\\' ? name.replace("?", "") : name;
            Path root = temp.resolve("pack");
            assertTrue(ArchiveUtils.extract(archive(name), root));
            assertArrayEquals(new byte[] { 42 }, Files.readAllBytes(root.resolve(expected)));

            Path outside = Files.write(temp.resolve("outside.txt"), new byte[] { 7 });
            Path other = temp.resolve("other");
            assertFalse(ArchiveUtils.extract(archive(name, "../outside.txt"), other));
            assertTrue(Files.exists(other.resolve(expected)));
            assertArrayEquals(new byte[] { 7 }, Files.readAllBytes(outside));
        }
    }
}
