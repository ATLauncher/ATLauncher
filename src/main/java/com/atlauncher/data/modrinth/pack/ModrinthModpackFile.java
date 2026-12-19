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
package com.atlauncher.data.modrinth.pack;

import java.util.List;
import java.util.Map;

import com.atlauncher.data.json.DownloadType;
import com.atlauncher.data.json.Mod;
import com.atlauncher.data.json.ModType;

public class ModrinthModpackFile {
    public String path;
    public Map<String, String> hashes;
    public Map<String, String> env;
    public List<String> downloads;
    public Long fileSize = null;

    public ModType getType() {
        return getType(path.replace('\\', '/'));
    }

    private static ModType getType(String path) {
        if (path.startsWith("datapacks/")) {
            return ModType.datapack;
        }

        if (path.startsWith("resourcepacks/")) {
            return ModType.resourcepack;
        }

        if (path.startsWith("texturepacks/")) {
            return ModType.texturepack;
        }

        if (path.startsWith("shaderpacks/")) {
            return ModType.shaderpack;
        }

        if (path.startsWith("coremods/")) {
            return ModType.coremods;
        }

        return ModType.mods;
    }

    public Mod convertToMod(boolean isServer) {
        Mod mod = new Mod();

        String clientEnv = "required";
        String serverEnv = "required";

        if (env != null) {
            clientEnv = env.getOrDefault("client", "required");
            serverEnv = env.getOrDefault("server", "required");
        }

        String normalized = path.replace('\\', '/');
        int lastIndexOfSlash = normalized.lastIndexOf('/');
        if (lastIndexOfSlash < 0 || normalized.contains(":")) {
            throw new IllegalArgumentException("Invalid Modrinth file path: " + path);
        }
        for (String component : normalized.split("/", -1)) {
            if (component.isEmpty() || component.equals(".") || component.equals("..")) {
                throw new IllegalArgumentException("Invalid Modrinth file path: " + path);
            }
        }

        mod.client = !clientEnv.equals("unsupported");
        mod.server = !serverEnv.equals("unsupported");
        mod.download = DownloadType.direct;
        mod.file = normalized.substring(lastIndexOfSlash + 1);
        mod.path = normalized.substring(0, lastIndexOfSlash);
        mod.sha1 = hashes.get("sha1");
        mod.name = path.replace("mods/", "").replace("mods\\", "").replace(".jar", "");
        mod.url = downloads.get(0);
        mod.type = getType(normalized);
        mod.version = "";
        mod.optional = isServer ? serverEnv.equals("optional") : clientEnv.equals("optional");

        if (fileSize != null) {
            mod.filesize = Math.toIntExact(fileSize);
        }

        return mod;
    }
}
