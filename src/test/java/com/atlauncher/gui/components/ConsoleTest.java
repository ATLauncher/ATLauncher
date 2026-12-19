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
package com.atlauncher.gui.components;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.Font;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

class ConsoleTest {
    @Test
    void boundsStyledTextButKeepsTheFullLogUntilCleared() throws Exception {
        AtomicReference<Console> ref = new AtomicReference<>();
        StringBuilder expected = new StringBuilder();
        SwingUtilities.invokeAndWait(() -> {
            Console console = new Console(new Font(Font.MONOSPACED, Font.PLAIN, 12));
            ref.set(console);
            for (int i = 0; i < 4000; i++) {
                String line = "Test message " + i + "\n";
                expected.append(line);
                console.write(line);
            }
        });
        SwingUtilities.invokeAndWait(() -> {
            Console console = ref.get();
            assertEquals(expected.toString(), console.getLog());
            assertTrue(console.getText().contains("Test message 3999"));
            assertFalse(console.getText().contains("Test message 0"));
            assertTrue(console.getDocument().getDefaultRootElement().getElementCount() <= 1001);
            console.write("queued");
            console.clearLog();
            console.write("after");
        });
        SwingUtilities.invokeAndWait(() -> {
            assertEquals("after", ref.get().getLog());
            assertEquals("after", ref.get().getText());
        });
    }
}
