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
package com.atlauncher.managers;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;

import java.awt.Dialog.ModalityType;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;

import com.atlauncher.Gsons;
import com.atlauncher.constants.Constants;
import com.atlauncher.data.Instance;
import com.atlauncher.data.InstanceLauncher;
import com.atlauncher.data.curseforge.CurseForgeAttachment;
import com.atlauncher.data.curseforge.CurseForgeFile;
import com.atlauncher.data.curseforge.CurseForgeProject;
import com.atlauncher.data.modrinth.ModrinthProject;
import com.atlauncher.data.modrinth.ModrinthProjectType;
import com.atlauncher.data.modrinth.ModrinthVersion;
import com.atlauncher.gui.dialogs.ProgressDialog;
import com.atlauncher.repository.impl.InstanceMetadataRepository;
import com.atlauncher.utils.CurseForgeApi;
import com.atlauncher.utils.ModrinthApi;

import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;

class PackTransferManagerTest {
    @TempDir
    Path root;

    private Instance seed(String name, String version) throws IOException {
        Path dir = Files.createDirectory(root.resolve(name));
        String json = "{\"id\":\"1.16.5\",\"launcher\":{\"name\":\"" + name + "\",\"pack\":\"Pokehaan Craft 2\","
            + "\"packId\":588,\"version\":\"" + version + "\",\"isPlayable\":true,\"maximumMemory\":8192},"
            + "\"mainClass\":\"net.minecraft.client.main.Main\",\"libraries\":[],"
            + "\"downloads\":{\"client\":{\"url\":\"https://example.org/client.jar\"}},"
            + "\"assetIndex\":{\"id\":\"1.16\",\"url\":\"https://example.org/assets.json\"}}";
        Files.write(dir.resolve("instance.json"), json.getBytes(StandardCharsets.UTF_8));
        return InstanceMetadataRepository.load(dir).instance;
    }

    private CurseForgeProject project() {
        CurseForgeProject project = new CurseForgeProject();
        project.id = 905973;
        project.name = "Pokehaan Craft 2";
        project.summary = "CurseForge summary";
        project.classId = Constants.CURSEFORGE_MODPACKS_SECTION_ID;
        return project;
    }

    private CurseForgeFile file(int id, String version) {
        CurseForgeFile file = new CurseForgeFile();
        file.modId = 905973;
        file.id = id;
        file.isAvailable = true;
        file.displayName = "Pokehaan Craft 2-" + version + ".zip";
        file.releaseType = 1;
        file.gameVersions = Collections.singletonList("1.16.5");
        return file;
    }

    @Test
    void configuredTransferOnlyShowsOnceForMatchingNativeInstances() throws IOException {
        Instance installed = seed("Personal", "2.16.0");
        Instance unrelated = seed("Other", "2.16.0");
        unrelated.launcher.packId = 589;
        Instance vanilla = seed("Vanilla", "2.16.0");
        vanilla.launcher.vanillaInstance = true;
        String rules = "[{\"fromPack\":\"588\",\"toPack\":\"905973\",\"toPlatform\":\"CurseForge\"}]";
        try (MockedStatic<ConfigManager> config = mockStatic(ConfigManager.class);
            MockedStatic<CurseForgeApi> api = mockStatic(CurseForgeApi.class);
            MockedConstruction<ProgressDialog> dialogs = mockConstruction(ProgressDialog.class, (dialog, context) -> {
                // Run on this thread so the worker sees the mocked API.
                doAnswer(call -> {
                    call.getArgument(0, Thread.class).run();
                    return null;
                }).when(dialog).addThread(any(Thread.class));
            })) {
            config.when(() -> ConfigManager.getConfigItem("packTransfer", Collections.emptyList()))
                .thenReturn(Gsons.DEFAULT.fromJson(rules, List.class));
            api.when(() -> CurseForgeApi.getProjectById(905973)).thenReturn(project());
            api.when(() -> CurseForgeApi.getProjectDescription(905973)).thenReturn("Full description");
            api.when(() -> CurseForgeApi.getFilesForProject(905973))
                .thenReturn(Collections.singletonList(file(7702210, "2.16.0")));
            PackTransferManager.transferPacks(Arrays.asList(installed, unrelated, vanilla));
            PackTransferManager.transferPacks(Arrays.asList(
                InstanceMetadataRepository.load(installed.getRoot()).instance, unrelated, vanilla));

            assertTrue(installed.isCurseForgePack());
            assertEquals(589, unrelated.launcher.packId);
            assertEquals(588, vanilla.launcher.packId);
            assertEquals(1, dialogs.constructed().size());
            ProgressDialog<?> dialog = dialogs.constructed().get(0);
            verify(dialog).setModalityType(ModalityType.APPLICATION_MODAL);
            verify(dialog).setCancellable(false);
            verify(dialog).start();
            verify(dialog).close();
        }
    }

    @Test
    void onlyPublishesDecodablePackArtwork() throws IOException {
        Path image = root.resolve("instance.png");
        String url = "https://example.org/pack.png";
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        OkHttpClient client = new OkHttpClient.Builder().addInterceptor(chain ->
            new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(ResponseBody.create(bytes.toByteArray(), null)).build()).build();

        assertThrows(IOException.class, () -> PackTransferManager.installImage(client, url, image));
        assertFalse(Files.exists(image));
        ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", bytes);
        PackTransferManager.installImage(client, url, image);
        assertArrayEquals(bytes.toByteArray(), Files.readAllBytes(image));
    }

    @Test
    void matchesInstalledReleaseForEachInstanceAndSkipsAmbiguousOrMissingVersions() throws IOException {
        Instance installed = seed("Personal", "2.16.0");
        installed.launcher.enableEditingMods = false;
        installed.launcher.ignoredUpdates.add("2.16.4");
        installed.launcher.requiredPermGen = 256;
        Files.write(Files.createDirectory(installed.getRoot().resolve("config")).resolve("memorysettings.json"),
            "{\"minimumClient\":{\"minimumClient\":4096}}".getBytes(StandardCharsets.UTF_8));
        Instance missing = seed("Missing", "2.16");
        Instance ambiguous = seed("Ambiguous", "2.15.0");
        Path missingFile = missing.getRoot().resolve("instance.json");
        byte[] original = Files.readAllBytes(missingFile);
        CurseForgeFile server = file(1, "2.16.0");
        server.isServerPack = true;
        CurseForgeFile otherGame = file(2, "2.16.0");
        otherGame.gameVersions = Collections.singletonList("1.20");
        CurseForgeProject project = project();
        project.logo = new CurseForgeAttachment();
        project.logo.url = "https://example.org/pack.png";
        Path customImage = installed.getRoot().resolve("instance.png");
        byte[] custom = { 1, 2, 3 };
        Files.write(customImage, custom);

        try (MockedStatic<CurseForgeApi> api = mockStatic(CurseForgeApi.class)) {
            api.when(() -> CurseForgeApi.getProjectById(905973)).thenReturn(project);
            api.when(() -> CurseForgeApi.getProjectDescription(905973)).thenReturn("Full description");
            api.when(() -> CurseForgeApi.getFilesForProject(905973)).thenReturn(Arrays.asList(
                file(8829241, "2.16.4"), server, otherGame, file(7702210, "2.16.0"),
                file(3, "2.15.0"), file(4, "2.15.0")));
            PackTransferManager.transfer(Arrays.asList(missing, installed, ambiguous), "CurseForge", "905973");
            api.verify(() -> CurseForgeApi.getFilesForProject(905973));
        }

        Instance saved = InstanceMetadataRepository.load(installed.getRoot()).instance;
        assertArrayEquals(custom, Files.readAllBytes(customImage));
        assertTrue(saved.isCurseForgePack());
        assertEquals(7702210, saved.launcher.curseForgeFile.id);
        assertEquals(905973, saved.launcher.externalPackId);
        assertEquals("2.16.0", saved.launcher.version);
        assertEquals("CurseForge summary", saved.launcher.description);
        assertEquals("Full description", saved.launcher.curseForgeProjectDescription);
        assertTrue(saved.launcher.enableCurseForgeIntegration);
        assertTrue(saved.launcher.enableEditingMods);
        assertEquals(4096, saved.launcher.requiredMemory);
        assertEquals(0, saved.launcher.requiredPermGen);
        assertTrue(saved.launcher.ignoredUpdates.isEmpty());
        assertEquals(0, saved.launcher.packId);
        assertEquals("Personal", saved.launcher.name);
        assertEquals(8192, saved.launcher.maximumMemory);
        assertEquals(588, ambiguous.launcher.packId);
        assertEquals(588, missing.launcher.packId);
        assertArrayEquals(original, Files.readAllBytes(missingFile));
    }

    @Test
    void tracksModrinthWithoutAnImportedManifest() throws IOException {
        Instance instance = seed("Custom", "1.2.3");
        ModrinthProject project = new ModrinthProject();
        project.id = "abCD1234";
        project.title = "New name";
        project.projectType = ModrinthProjectType.MODPACK;
        ModrinthVersion version = new ModrinthVersion();
        version.id = "installed";
        version.projectId = project.id;
        version.name = "Release";
        version.versionNumber = "1.2.3";
        version.gameVersions = Collections.singletonList("1.16.5");
        try (MockedStatic<ModrinthApi> api = mockStatic(ModrinthApi.class)) {
            api.when(() -> ModrinthApi.getProject(project.id)).thenReturn(project);
            api.when(() -> ModrinthApi.getVersions(project.id)).thenReturn(Collections.singletonList(version));
            PackTransferManager.transfer(Collections.singletonList(instance), "modrinth", project.id);
        }

        Instance saved = InstanceMetadataRepository.load(instance.getRoot()).instance;
        assertTrue(saved.isModrinthPack());
        assertEquals("installed", saved.launcher.modrinthVersion.id);
        assertEquals(project.id, saved.launcher.modrinthProject.id);
        assertEquals("1.2.3", saved.launcher.version);
    }

    @Test
    void failedLookupAndFailedSaveRetainOriginalMetadata() throws IOException {
        Instance instance = seed("Original", "2.16.0");
        InstanceLauncher original = instance.launcher;
        Path path = instance.getRoot().resolve("instance.json");
        byte[] bytes = Files.readAllBytes(path);
        try (MockedStatic<CurseForgeApi> api = mockStatic(CurseForgeApi.class)) {
            api.when(() -> CurseForgeApi.getProjectById(905973)).thenReturn(project());
            api.when(() -> CurseForgeApi.getProjectDescription(905973)).thenReturn("Full description");
            PackTransferManager.transfer(Collections.singletonList(instance), "CurseForge", "905973");
            assertSame(original, instance.launcher);
            api.when(() -> CurseForgeApi.getFilesForProject(905973))
                .thenReturn(Collections.singletonList(file(7702210, "2.16.0")));
            try (MockedStatic<InstanceMetadataRepository> metadata = mockStatic(InstanceMetadataRepository.class)) {
                metadata.when(() -> InstanceMetadataRepository.save(instance)).thenThrow(new IOException("Failed"));
                PackTransferManager.transfer(Collections.singletonList(instance), "CurseForge", "905973");
                metadata.verify(() -> InstanceMetadataRepository.save(instance));
            }
        }
        assertSame(original, instance.launcher);
        assertEquals(588, instance.launcher.packId);
        assertArrayEquals(bytes, Files.readAllBytes(path));
    }
}
