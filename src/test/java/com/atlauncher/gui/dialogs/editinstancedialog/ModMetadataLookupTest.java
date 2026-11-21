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
package com.atlauncher.gui.dialogs.editinstancedialog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mockStatic;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;

import com.atlauncher.data.DisableableMod;
import com.atlauncher.data.Server;
import com.atlauncher.data.Type;
import com.atlauncher.data.curseforge.CurseForgeFile;
import com.atlauncher.data.curseforge.CurseForgeFingerprint;
import com.atlauncher.data.curseforge.CurseForgeFingerprintedMod;
import com.atlauncher.data.curseforge.CurseForgeProject;
import com.atlauncher.data.modrinth.ModrinthProject;
import com.atlauncher.data.modrinth.ModrinthVersion;
import com.atlauncher.utils.CurseForgeApi;
import com.atlauncher.utils.Hashing;
import com.atlauncher.utils.ModrinthApi;

class ModMetadataLookupTest {
    @TempDir
    Path root;

    @Test
    void looksUpBothSelectedFilesWhenEnabledAndDisabledFilesShareAHash() throws Exception {
        Server server = new Server();
        server.ROOT = root;
        Path folder = Files.createDirectory(root.resolve("datapacks"));
        Path enabled = Files.write(folder.resolve("enabled.zip"), new byte[] { 1, 2, 3 });
        Path disabled = Files.copy(enabled, folder.resolve("disabled.zip.disabled"));
        Path unselected = Files.copy(enabled, folder.resolve("unselected.zip"));

        DisableableMod enabledMod = DisableableMod.generateMod(enabled.toFile(), Type.datapack, true);
        DisableableMod disabledMod = DisableableMod.generateMod(disabled.toFile(), Type.datapack, false);
        server.mods.addAll(Arrays.asList(enabledMod, disabledMod,
            DisableableMod.generateMod(unselected.toFile(), Type.datapack, true)));
        ModMetadataLookup lookup = new ModMetadataLookup(server, Arrays.asList(enabledMod, disabledMod));

        long fingerprint = Hashing.murmur(enabled);
        CurseForgeProject curseForgeProject = new CurseForgeProject();
        curseForgeProject.id = 15;
        CurseForgeFile curseForgeFile = new CurseForgeFile();
        curseForgeFile.packageFingerprint = fingerprint;
        CurseForgeFingerprintedMod matchedMod = new CurseForgeFingerprintedMod();
        matchedMod.id = curseForgeProject.id;
        matchedMod.file = curseForgeFile;
        CurseForgeFingerprint matches = new CurseForgeFingerprint();
        matches.exactMatches = Collections.singletonList(matchedMod);

        String sha1 = Hashing.sha1(enabled).toString();
        ModrinthProject modrinthProject = new ModrinthProject();
        modrinthProject.id = "project";
        ModrinthVersion modrinthVersion = new ModrinthVersion();
        modrinthVersion.projectId = modrinthProject.id;

        try (MockedStatic<CurseForgeApi> curseForge = mockStatic(CurseForgeApi.class);
            MockedStatic<ModrinthApi> modrinth = mockStatic(ModrinthApi.class)) {
            curseForge.when(() -> CurseForgeApi.checkFingerprints(new Long[] { fingerprint })).thenReturn(matches);
            curseForge.when(() -> CurseForgeApi.getProjectsAsMap(new int[] { curseForgeProject.id }))
                .thenReturn(Collections.singletonMap(curseForgeProject.id, curseForgeProject));
            modrinth.when(() -> ModrinthApi.getVersionsFromSha1Hashes(new String[] { sha1 }))
                .thenReturn(Collections.singletonMap(sha1, modrinthVersion));
            modrinth.when(() -> ModrinthApi.getProjectsAsMap(new String[] { modrinthProject.id }))
                .thenReturn(Collections.singletonMap(modrinthProject.id, modrinthProject));

            assertEquals(new HashSet<>(Arrays.asList(enabledMod, disabledMod)), lookup.findOnCurseForge().keySet());
            assertSame(curseForgeFile, lookup.findOnCurseForge().get(disabledMod).right());
            assertEquals(new HashSet<>(Arrays.asList(enabledMod, disabledMod)), lookup.findOnModrinth().keySet());
            assertSame(modrinthVersion, lookup.findOnModrinth().get(disabledMod).right());
        }
    }
}
