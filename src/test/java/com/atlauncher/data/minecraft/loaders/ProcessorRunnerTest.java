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

import static org.junit.jupiter.api.Assertions.*;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProcessorRunnerTest {
    public static class Tool {
        public static void main(String[] args) throws Exception {
            if (args.length == 0) {
                System.exit(7);
            }
            Files.write(Paths.get(args[0]), Collections.singletonList(args[1]));
            if ("wait".equals(args[1])) {
                Thread.sleep(30000);
            }
        }
    }

    private List<String> classpath() throws Exception {
        return Collections.singletonList(new File(Tool.class.getProtectionDomain()
                .getCodeSource().getLocation().toURI()).getAbsolutePath());
    }

    @Test
    void interruptsRunningProcessor(@TempDir Path temp) throws Exception {
        List<String> cp = classpath();
        Path ready = temp.resolve("ready");
        AtomicReference<IOException> failure = new AtomicReference<>();
        Thread installer = new Thread(() -> {
            try {
                ProcessorRunner.run(cp, Tool.class.getName(), Arrays.asList(ready.toString(), "wait"));
            } catch (IOException e) {
                failure.set(e);
            }
        });
        installer.start();
        try {
            long start = System.nanoTime();
            while (!Files.exists(ready) && installer.isAlive()
                    && System.nanoTime() - start < TimeUnit.SECONDS.toNanos(10)) {
                Thread.sleep(20);
            }
            assertTrue(Files.exists(ready));
        } finally {
            installer.interrupt();
            installer.join(5000);
        }
        assertFalse(installer.isAlive());
        assertNotNull(failure.get());
        assertInstanceOf(InterruptedException.class, failure.get().getCause());
    }

    @Test
    void passesPathsAndArgumentsWithSpacesAndReportsFailure(@TempDir Path temp) throws Exception {
        List<String> cp = classpath();
        Path output = temp.resolve("processor output.txt");
        ProcessorRunner.run(cp, Tool.class.getName(), Arrays.asList(output.toString(), "two words"));
        assertEquals(Collections.singletonList("two words"), Files.readAllLines(output));
        IOException error = assertThrows(IOException.class,
                () -> ProcessorRunner.run(cp, Tool.class.getName(), Collections.emptyList()));
        assertTrue(error.getMessage().contains("code 7"));
    }
}
