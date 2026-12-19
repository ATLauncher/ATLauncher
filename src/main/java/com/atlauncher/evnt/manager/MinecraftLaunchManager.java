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
package com.atlauncher.evnt.manager;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import javax.swing.SwingUtilities;

import com.atlauncher.data.AbstractAccount;
import com.atlauncher.data.Instance;
import com.atlauncher.evnt.listener.MinecraftLaunchListener;

public final class MinecraftLaunchManager {
    private static final List<MinecraftLaunchListener> listeners = new CopyOnWriteArrayList<>();

    // Launch events and Swing listeners are confined to the EDT. Keep the current state
    // so an editor opened after launch receives the same restrictions as an existing one.
    private static UUID active;
    private static Process process;

    public static boolean isGameRunning() {
        return active != null;
    }

    public static boolean isActive(UUID id) {
        return id.equals(active);
    }

    public static Process getProcess(UUID id) {
        return isActive(id) ? process : null;
    }

    private MinecraftLaunchManager() {
    }

    public static void addListener(MinecraftLaunchListener listener) {
        listeners.add(listener);
    }

    public static void removeListener(MinecraftLaunchListener listener) {
        listeners.remove(listener);
    }

    public static void minecraftLaunching(Instance instance) {
        SwingUtilities.invokeLater(() -> {
            active = instance.getUUID();
            process = null;
            for (MinecraftLaunchListener listener : listeners) {
                listener.minecraftLaunching(instance);
            }
        });
    }

    public static void minecraftLaunchFailed(Instance instance, String reason) {
        SwingUtilities.invokeLater(() -> {
            clear(instance);
            for (MinecraftLaunchListener listener : listeners) {
                listener.minecraftLaunchFailed(instance, reason);
            }
        });
    }

    public static void minecraftLaunched(Instance instance, AbstractAccount account, Process process) {
        SwingUtilities.invokeLater(() -> {
            active = instance.getUUID();
            MinecraftLaunchManager.process = process;
            for (MinecraftLaunchListener listener : listeners) {
                listener.minecraftLaunched(instance, account, process);
            }
        });
    }

    private static void clear(Instance instance) {
        if (isActive(instance.getUUID())) {
            active = null;
            process = null;
        }
    }

    public static void minecraftClosed(Instance instance) {
        SwingUtilities.invokeLater(() -> {
            clear(instance);
            for (MinecraftLaunchListener listener : listeners) {
                listener.minecraftClosed(instance);
            }
        });
    }
}
