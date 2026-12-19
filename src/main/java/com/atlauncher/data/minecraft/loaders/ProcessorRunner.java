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
package com.atlauncher.data.minecraft.loaders;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import com.atlauncher.managers.LogManager;
import com.atlauncher.utils.Java;

public final class ProcessorRunner {
    private ProcessorRunner() {}

    // Processors load entire Minecraft jars and class mappings. Give each its own
    // short-lived heap so the launcher doesn't retain that capacity after install.
    public static void run(List<String> classpath, String mainClass, List<String> args) throws IOException {
        List<String> command = new ArrayList<>();
        command.add(Java.getPathToSystemJavaExecutable());
        // Avoid conflicting collectors or heap limits supplied to every Java process.
        if (System.getenv("JAVA_TOOL_OPTIONS") == null && System.getenv("_JAVA_OPTIONS") == null
                && System.getenv("JDK_JAVA_OPTIONS") == null) {
            command.add("-Xms16m");
            command.add("-XX:+UseSerialGC");
            command.add("-XX:MinHeapFreeRatio=15");
            command.add("-XX:MaxHeapFreeRatio=30");
        }
        command.add("-cp");
        command.add(String.join(File.pathSeparator, classpath));
        command.add(mainClass);
        command.addAll(args);

        LogManager.debug("Running processor " + mainClass + " with args " + String.join(" ", args));
        Process process = new ProcessBuilder(command).start();
        try {
            process.getOutputStream().close();
            Thread stdout = drain(process.getInputStream(), LogManager::debug);
            Thread stderr = drain(process.getErrorStream(), LogManager::error);
            int status = process.waitFor();
            stdout.join();
            stderr.join();
            if (status != 0) {
                throw new IOException(mainClass + " exited with code " + status);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted running " + mainClass, e);
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

    private static Thread drain(InputStream stream, Consumer<String> log) {
        Thread thread = new Thread(() -> {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, Charset.defaultCharset()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    log.accept(line);
                }
            } catch (IOException e) {
                LogManager.debug("Processor stream closed: " + e.getMessage());
            }
        }, "ATL-Processor-Output");
        thread.setDaemon(true);
        thread.start();
        return thread;
    }
}
