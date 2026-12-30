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
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.util.HashSet;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;
import java.util.zip.ZipFile;

import com.atlauncher.FileSystem;
import com.atlauncher.managers.LogManager;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

// Only client processors with a known, complete set of local inputs and outputs.
// A profile with published hashes always takes the loader's native validation path.
public final class ProcessorCache {
    private static final ReentrantLock LOCK = new ReentrantLock();
    private static final Path ROOT = FileSystem.CACHE.resolve("processors");

    private ProcessorCache() {}

    // Forge and NeoForge share mapping and intermediate paths across loader versions.
    // Keep the entire chain together, including steps with native validation.
    private static FileChannel openLock() throws IOException {
        Files.createDirectories(ROOT);
        return FileChannel.open(ROOT.resolve("install.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
    }

    private static final ThreadLocal<Boolean> BYPASS = new ThreadLocal<>();

    public static void install(Runnable processors) {
        LOCK.lock();
        try {
            boolean started = false;
            try (FileChannel channel = openLock(); FileLock ignored = channel.lock()) {
                started = true;
                processors.run();
            } catch (IOException e) {
                LogManager.debug("Processor cache lock unavailable: " + e.getMessage());
                if (!started) {
                    BYPASS.set(true);
                    processors.run();
                }
            }
        } finally {
            BYPASS.remove();
            LOCK.unlock();
        }
    }

    public static boolean clear(boolean forge, boolean neoForge) throws IOException {
        if (LOCK.isHeldByCurrentThread() || !LOCK.tryLock()) return false;
        try (FileChannel channel = openLock(); FileLock lock = channel.tryLock()) {
            if (lock == null) return false;
            if (forge) clearDirectory(ROOT.resolve("forge"));
            if (neoForge) clearDirectory(ROOT.resolve("neoforge"));
            return true;
        } finally {
            LOCK.unlock();
        }
    }

    static void clearDirectory(Path folder) throws IOException {
        if (!Files.exists(folder, LinkOption.NOFOLLOW_LINKS)) return;
        if (!folder.toRealPath().equals(folder.toAbsolutePath().normalize())) {
            throw new IOException("Unexpected cache path");
        }
        try (DirectoryStream<Path> files = Files.newDirectoryStream(folder, "*.json")) {
            for (Path file : files) {
                if (file.getFileName().toString().matches("[0-9a-f]{64}[.]json")
                        && Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                    Files.delete(file);
                }
            }
        }
    }

    private static final Set<String> OUTPUT_ARGUMENTS = new HashSet<>(Arrays.asList("--output", "--slim", "--extra"));
    private static final Set<String> INPUT_ARGUMENTS = new HashSet<>(Arrays.asList("--input", "--clean", "--apply",
            "--srg", "--names", "--merge", "--base", "--left", "--right", "--input-mappings", "--neoform-data",
            "--apply-patches"));

    private static String task(List<String> raw) {
        int i = raw.indexOf("--task");
        return i >= 0 && i + 1 < raw.size() ? raw.get(i + 1) : "";
    }

    // Flags may move or be added. An unfamiliar file argument could be another output.
    static boolean supported(String jar, List<String> raw) {
        String[] id = jar.split(":");
        if (id.length < 3 || !Arrays.asList("net.minecraftforge", "net.neoforged",
                "net.neoforged.installertools").contains(id[0])) return false;

        if ("installertools".equals(id[1])) {
            if (raw.indexOf("--task") != raw.lastIndexOf("--task")
                    || !Arrays.asList("MCP_DATA", "MERGE_MAPPING", "PROCESS_MINECRAFT_JAR").contains(task(raw))) {
                return false;
            }
        } else if (!Arrays.asList("jarsplitter", "ForgeAutoRenamingTool", "AutoRenamingTool", "binarypatcher")
                .contains(id[1]) || raw.contains("--task")) {
            return false;
        }

        Set<String> outputs = new HashSet<>();
        for (int i = 0; i < raw.size(); i++) {
            String arg = raw.get(i);
            if (OUTPUT_ARGUMENTS.contains(arg)) {
                if (!outputs.add(arg) || ++i >= raw.size() || !raw.get(i).matches("[{][^{}]+[}]")) return false;
            } else if (INPUT_ARGUMENTS.contains(arg)) {
                if (++i >= raw.size() || !raw.get(i).matches("[{][^{}]+[}]|\\[[^\\[\\]]+\\]")) return false;
            } else if ("--extract-libraries-to".equals(arg)) {
                // Only bundled servers extract libraries here. Servers bypass this cache.
                if (!"PROCESS_MINECRAFT_JAR".equals(task(raw)) || ++i >= raw.size()
                        || !"{ROOT}/libraries/".equals(raw.get(i))) return false;
            } else if (arg.contains("{") || arg.contains("[") || arg.contains("/") || arg.contains("\\")) {
                return false;
            }
        }
        if ("jarsplitter".equals(id[1])) {
            return outputs.contains("--slim") && outputs.contains("--extra")
                    && raw.contains("--input") && raw.contains("--srg");
        }
        return outputs.contains("--output");
    }

    private static String digest(Path file) throws IOException {
        if (!Files.isRegularFile(file) || Files.size(file) == 0) throw new IOException("Missing or empty " + file);
        return com.google.common.io.Files.asByteSource(file.toFile())
                .hash(com.google.common.hash.Hashing.sha256()).toString();
    }

    static final class Entry {
        final boolean splitter;
        final Path record;
        final Path libraries;
        final JsonObject inputs = new JsonObject();
        final Map<Path, FileTime> outputs = new LinkedHashMap<>();

        Entry(Path folder, Path libraries, String version, Path installer, String jar, List<String> raw,
                List<String> args, List<String> classpath) throws IOException {
            splitter = raw.contains("--slim");
            this.libraries = libraries.toRealPath();
            inputs.addProperty("schema", 2);
            inputs.addProperty("runtime", System.getProperty("java.runtime.version"));
            inputs.addProperty("installer", digest(installer));
            inputs.addProperty("tool", jar);
            JsonArray arguments = new JsonArray();
            raw.forEach(arguments::add);
            inputs.add("arguments", arguments);
            int index = 0;
            for (String item : classpath) inputs.addProperty("classpath" + index++, digest(Paths.get(item)));
            for (int i = 1; i < raw.size(); i++) {
                String token = raw.get(i);
                if (token.startsWith("{ROOT}")) continue;
                if (!token.startsWith("{") && !token.startsWith("[")) continue;
                Path path = Paths.get(args.get(i)).toAbsolutePath().normalize();
                if (OUTPUT_ARGUMENTS.contains(raw.get(i - 1))) {
                    if (!path.startsWith(this.libraries)) throw new IOException("Non-library output");
                    if (outputs.containsKey(path)) throw new IOException("Duplicate processor output");
                    outputs.put(path, Files.exists(path) ? Files.getLastModifiedTime(path) : null);
                } else {
                    inputs.addProperty("input" + i, digest(path));
                }
            }
            if (outputs.isEmpty()) throw new IOException("Missing processor outputs");
            String key = version + "/" + jar + "/" + task(raw);
            record = folder.resolve(com.google.common.hash.Hashing.sha256()
                    .hashString(key, StandardCharsets.UTF_8) + ".json");
        }

        // Compare the canonical bytes directly. Cache contents never supply paths or commands.
        byte[] snapshot() throws IOException {
            JsonObject state = new JsonObject();
            state.add("inputs", inputs);
            for (Path output : outputs.keySet()) {
                if (!output.toRealPath().equals(output)) throw new IOException("Linked output");
                JsonObject file = new JsonObject();
                file.addProperty("size", Files.size(output));
                file.addProperty("sha256", digest(output));
                // Some JarSplitter releases also maintain input/output checksum sidecars.
                if (splitter) {
                    Path sidecar = output.resolveSibling(output.getFileName() + ".cache");
                    if (Files.isRegularFile(sidecar, LinkOption.NOFOLLOW_LINKS)) {
                        file.addProperty("sidecar", digest(sidecar));
                    }
                }
                state.add(libraries.relativize(output).toString(), file);
            }
            return state.toString().getBytes(StandardCharsets.UTF_8);
        }

        boolean matches() throws IOException {
            if (!Files.isRegularFile(record, LinkOption.NOFOLLOW_LINKS)
                    || Files.size(record) > 65536 || outputs.containsValue(null)) return false;
            for (Path path : outputs.keySet()) {
                if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || Files.size(path) == 0) return false;
            }
            return Arrays.equals(snapshot(), Files.readAllBytes(record));
        }

        void save() throws IOException {
            for (Map.Entry<Path, FileTime> output : outputs.entrySet()) {
                Path path = output.getKey();
                if (Files.getLastModifiedTime(path).equals(output.getValue())) return;
                if (path.toString().endsWith(".jar")) {
                    try (ZipFile zip = new ZipFile(path.toFile())) {
                        if (zip.size() == 0) return;
                    }
                }
            }
            byte[] bytes = snapshot();
            Path folder = Files.createDirectories(record.getParent());
            if (!folder.toRealPath().equals(folder.toAbsolutePath().normalize())) return;
            Path tmp = Files.createTempFile(folder, "processor", ".tmp");
            try {
                Files.write(tmp, bytes);
                Files.move(tmp, record, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(tmp);
            }
        }
    }

    public static void run(String loader, String version, String installer, String jar, List<String> raw,
            List<String> classpath, String mainClass, List<String> args) throws IOException {
        Entry entry = null;
        try {
            if (BYPASS.get() == null && installer != null && supported(jar, raw)) {
                entry = new Entry(ROOT.resolve(loader), FileSystem.LIBRARIES, version, Paths.get(installer),
                        jar, raw, args, classpath);
                if (entry.matches()) {
                    LogManager.debug("Verified processor outputs for " + jar);
                    return;
                }
            }
        } catch (IOException | RuntimeException e) {
            LogManager.debug("Processor cache miss: " + e.getMessage());
        }

        ProcessorRunner.run(classpath, mainClass, args);
        if (entry != null) {
            try {
                entry.save();
            } catch (IOException | RuntimeException e) {
                LogManager.debug("Cannot save processor cache: " + e.getMessage());
            }
        }
    }
}
