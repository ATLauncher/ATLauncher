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
package com.atlauncher.data.minecraft.loaders;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class ProcessorCacheTest {
    private Path dir;
    private static final String TOOL = "net.neoforged.installertools:jarsplitter:2.1.2";
    private static final List<String> SPLIT = Arrays.asList("--input", "{MINECRAFT_JAR}", "--slim",
            "{MC_SLIM}", "--extra", "{MC_EXTRA}", "--srg", "{MERGED_MAPPINGS}");

    @BeforeEach
    void setUp(@TempDir Path tempDir) throws IOException {
        // macOS can expose the temp directory through /var, a symlink to /private/var.
        dir = tempDir.toRealPath();
    }

    private Path file(String name, int value) throws IOException {
        return Files.write(dir.resolve(name), new byte[] { (byte) value, 2 });
    }

    private ProcessorCache.Entry entry() throws IOException {
        return new ProcessorCache.Entry(dir.resolve("records"), dir, "test", dir.resolve("installer"), TOOL,
                SPLIT, Arrays.asList("--input", dir.resolve("input").toString(), "--slim", dir.resolve("slim").toString(),
                "--extra", dir.resolve("extra").toString(), "--srg", dir.resolve("mapping").toString()),
                Collections.singletonList(dir.resolve("tool").toString()));
    }

    private Path seed() throws IOException {
        for (String name : Arrays.asList("input", "mapping", "tool", "installer")) file(name, 1);
        ProcessorCache.Entry entry = entry();
        assertFalse(entry.matches());
        file("slim", 1);
        file("extra", 1);
        entry.save();
        assertTrue(entry().matches());
        return entry.record;
    }

    @Test void allSplitterFailureCombinations() throws IOException {
        seed();
        for (int mask = 0; mask < 16; mask++) {
            int code = mask;
            for (String name : Arrays.asList("slim", "extra")) {
                switch (code % 4) {
                    case 0: file(name, 1); break;
                    case 1: Files.deleteIfExists(dir.resolve(name)); break;
                    case 2: Files.write(dir.resolve(name), new byte[0]); break;
                    case 3: file(name, 9); break;
                }
                code /= 4;
            }
            assertEquals(mask == 0, entry().matches(), "Combined state " + mask);
        }
    }

    @Test void changedDependenciesInvalidateEvenAtSameSize() throws IOException {
        seed();
        for (String name : Arrays.asList("input", "mapping", "tool", "installer")) {
            file(name, 3);
            assertFalse(entry().matches(), name);
            entry().save();
            assertFalse(entry().matches(), "A no-op processor must not certify stale outputs");
            file(name, 1);
            assertTrue(entry().matches());
        }
    }

    @Test void damagedRecordsAndClear() throws IOException {
        Path record = seed();
        for (byte[] bytes : new byte[][] { {}, { 123 }, new byte[70000] }) {
            Files.write(record, bytes);
            assertFalse(entry().matches());
        }
        Path keep = Files.createFile(record.resolveSibling("unrelated.json"));
        ProcessorCache.clearDirectory(record.getParent());
        ProcessorCache.clearDirectory(record.getParent());
        assertFalse(Files.exists(record));
        assertTrue(Files.exists(keep));
        assertTrue(Files.exists(dir.resolve("slim")));
        assertFalse(entry().matches());
    }

    @Test void sidecarChangesInvalidateSplit() throws IOException {
        file("slim.cache", 1);
        seed();
        file("slim.cache", 3);
        assertFalse(entry().matches());
        Files.delete(dir.resolve("slim.cache"));
        assertFalse(entry().matches());
    }

    @Test void partialAndEmptyOutputsCannotBePublished() throws IOException {
        Path record = seed();
        Files.delete(record);
        Files.delete(dir.resolve("extra"));
        Files.delete(dir.resolve("slim"));
        ProcessorCache.Entry partial = entry();
        file("slim", 1);
        assertThrows(IOException.class, partial::save);
        assertFalse(Files.exists(record));
        Files.write(dir.resolve("extra"), new byte[0]);
        assertThrows(IOException.class, partial::save);
        assertFalse(entry().matches());
        assertFalse(Files.exists(record));
    }

    @Test void untrustedMetadataCannotSelectPaths() throws IOException {
        Path record = seed();
        Path outside = file("other", 1);
        String json = new String(Files.readAllBytes(record), java.nio.charset.StandardCharsets.UTF_8);
        Files.write(record, json.replace("slim", "../other").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertFalse(entry().matches());
        ProcessorCache.clearDirectory(record.getParent());
        assertArrayEquals(new byte[] { 1, 2 }, Files.readAllBytes(outside));
    }

    @Test void invalidJarCannotBePublished() throws IOException {
        seed();
        ProcessorCache.Entry patch = new ProcessorCache.Entry(dir.resolve("records"), dir, "test",
                dir.resolve("installer"), "net.minecraftforge:binarypatcher:1",
                Arrays.asList("--output", "{PATCHED}"), Arrays.asList("--output", dir.resolve("bad.jar").toString()),
                Collections.singletonList(dir.resolve("tool").toString()));
        file("bad.jar", 1);
        assertThrows(IOException.class, patch::save);
        assertFalse(Files.exists(patch.record));
    }

    @Test void rejectsOutputOutsideLibraryRoot() throws IOException {
        seed();
        assertThrows(IOException.class, () -> new ProcessorCache.Entry(dir.resolve("records"), dir, "test",
                dir.resolve("installer"), "net.minecraftforge:binarypatcher:1",
                Arrays.asList("--output", "{PATCHED}"), Arrays.asList("--output", dir.resolve("../escape.jar").toString()),
                Collections.singletonList(dir.resolve("tool").toString())));
    }

    @Test void reorderedArgumentsAndNewFlagsMissOnceThenReuse() throws IOException {
        Path record = seed();
        List<String> raw = Arrays.asList("--extra", "{MC_EXTRA}", "--slim", "{MC_SLIM}", "--input",
                "{MINECRAFT_JAR}", "--srg", "{MERGED_MAPPINGS}", "--new-flag");
        assertTrue(ProcessorCache.supported(TOOL, raw));
        List<String> args = Arrays.asList("--extra", dir.resolve("extra").toString(), "--slim",
                dir.resolve("slim").toString(), "--input", dir.resolve("input").toString(),
                "--srg", dir.resolve("mapping").toString(), "--new-flag");
        ProcessorCache.Entry changed = new ProcessorCache.Entry(dir.resolve("records"), dir, "test",
                dir.resolve("installer"), TOOL, raw, args, Collections.singletonList(dir.resolve("tool").toString()));
        assertEquals(record, changed.record);
        assertFalse(changed.matches());
        for (String name : Arrays.asList("slim", "extra")) {
            Files.setLastModifiedTime(file(name, 2), java.nio.file.attribute.FileTime.fromMillis(1000));
        }
        changed.save();
        assertTrue(changed.matches());
        assertFalse(entry().matches());
        file("extra", 3);
        assertFalse(changed.matches());
    }

    @Test void taskAndOutputMayMoveButUnknownFileOptionsBypassCache() {
        String tool = "net.neoforged.installertools:installertools:2";
        List<String> raw = Arrays.asList("--output", "{MAPPINGS}", "--input", "[group:name:1]",
                "--key", "mappings", "--task", "MCP_DATA");
        assertTrue(ProcessorCache.supported(tool, raw));
        for (List<String> extra : Arrays.asList(Arrays.asList("--output-index", "{INDEX}"),
                Arrays.asList("--output", "{SECOND}"), Arrays.asList("--task", "UNKNOWN"),
                Arrays.asList("--new", "/tmp/file"), Collections.singletonList("--input"))) {
            List<String> changed = new java.util.ArrayList<>(raw);
            changed.addAll(extra);
            assertFalse(ProcessorCache.supported(tool, changed));
        }
    }

    @Test void rejectUnexpectedLayouts() {
        assertTrue(ProcessorCache.supported(TOOL, SPLIT));
        assertFalse(ProcessorCache.supported("example:jarsplitter:1", SPLIT));
        assertFalse(ProcessorCache.supported(TOOL, SPLIT.subList(0, 6)));
        assertFalse(ProcessorCache.supported("net.minecraftforge:installertools:1",
                Arrays.asList("--task", "DOWNLOAD_MOJMAPS")));
    }

    @Test void clearRefusedDuringInstall() throws Exception {
        CountDownLatch ready = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Thread install = new Thread(() -> ProcessorCache.install(() -> {
            ready.countDown();
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }));
        install.start();
        try {
            assertTrue(ready.await(5, java.util.concurrent.TimeUnit.SECONDS));
            assertFalse(ProcessorCache.clear(false, false));
        } finally {
            release.countDown();
            install.join();
        }
    }
}
