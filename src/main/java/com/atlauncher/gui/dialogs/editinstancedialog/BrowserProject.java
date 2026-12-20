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
package com.atlauncher.gui.dialogs.editinstancedialog;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

import org.mini2Dx.gettext.GetText;

import com.atlauncher.constants.Constants;
import com.atlauncher.data.ContentCompatibility;
import com.atlauncher.data.DisableableMod;
import com.atlauncher.data.ModManagement;
import com.atlauncher.data.ModPlatform;
import com.atlauncher.data.Type;
import com.atlauncher.data.curseforge.CurseForgeProject;
import com.atlauncher.data.modrinth.ModrinthProject;
import com.atlauncher.data.modrinth.ModrinthSearchHit;
import com.atlauncher.data.modrinth.ModrinthSearchResult;
import com.atlauncher.gui.dialogs.ContentSearch;
import com.atlauncher.utils.CurseForgeApi;
import com.atlauncher.utils.ModrinthApi;

final class BrowserProject {
    final CurseForgeProject curse;
    final String id;
    final String name;
    final String description;
    final String author;
    final String icon;
    final int downloads;
    final String website;
    final Type type;
    final String key;

    BrowserProject(CurseForgeProject project, Type type) {
        this.type = type;
        curse = project;
        id = String.valueOf(project.id);
        key = "cf:" + id;
        name = project.name;
        description = project.summary;
        author = authors(project);
        downloads = project.downloadCount;
        icon = project.getLogo().map(logo -> logo.getThumbnailUrl()).orElse(null);
        website = project.getWebsiteUrl();
    }

    static String authors(CurseForgeProject project) {
        return project.authors == null ? null : project.authors.stream()
            .map(contributor -> contributor.name)
            .filter(name -> name != null && !name.isEmpty())
            .distinct()
            .collect(Collectors.joining(", "));
    }

    BrowserProject(String id, String title, String description, String icon, int downloads, String slug,
        String author, Type type) {
        this.type = type;
        curse = null;
        this.id = id;
        key = "mr:" + id;
        name = title;
        this.description = description;
        this.author = author;
        this.icon = icon;
        this.downloads = downloads;
        website = "https://modrinth.com/" + path(type) + "/" + slug;
    }

    DisableableMod installed(ModManagement target) {
        for (DisableableMod mod : target.getMods()) {
            if (curse != null ? Integer.valueOf(curse.id).equals(mod.curseForgeProjectId)
                : mod.matchesModrinthProject(id, type)) {
                return mod;
            }
        }
        return null;
    }

    static String path(Type type) {
        switch (type) {
            case plugins: return "plugin";
            case datapack: return "datapack";
            case shaderpack: return "shader";
            case resourcepack: return "resourcepack";
            default: return "mod";
        }
    }

    private static int classId(Type type) {
        switch (type) {
            case plugins: return Constants.CURSEFORGE_PLUGINS_SECTION_ID;
            case datapack: return Constants.CURSEFORGE_DATA_PACKS_SECTION_ID;
            case shaderpack: return Constants.CURSEFORGE_SHADER_PACKS_SECTION_ID;
            case resourcepack: return Constants.CURSEFORGE_RESOURCE_PACKS_SECTION_ID;
            default: return Constants.CURSEFORGE_MODS_SECTION_ID;
        }
    }

    static final class Link {
        final ModPlatform platform;
        final String slug;

        Link(String text) {
            URI uri = URI.create(text);
            if (!"https".equalsIgnoreCase(uri.getScheme()) && !"http".equalsIgnoreCase(uri.getScheme())) {
                throw new IllegalArgumentException();
            }
            String host = uri.getHost();
            if ("modrinth.com".equalsIgnoreCase(host) || "www.modrinth.com".equalsIgnoreCase(host)) {
                platform = ModPlatform.MODRINTH;
            } else if ("curseforge.com".equalsIgnoreCase(host) || "www.curseforge.com".equalsIgnoreCase(host)) {
                platform = ModPlatform.CURSEFORGE;
            } else {
                throw new IllegalArgumentException();
            }
            String[] parts = uri.getPath().split("/");
            int index = platform == ModPlatform.MODRINTH ? 2 : 3;
            if (parts.length <= index || !parts[index].matches("[A-Za-z0-9_-]+")
                || (index == 3 && !"minecraft".equals(parts[1]))) {
                throw new IllegalArgumentException();
            }
            slug = parts[index];
        }
    }

    static final class Page {
        final List<BrowserProject> results = new ArrayList<>();
        boolean more;
        String message;

        static Page search(ModManagement target, Type type, String section, ModPlatform platform, String query,
            int page, String sort, String category, Link link) {
            Page result = new Page();
            if (link != null) {
                if (platform == ModPlatform.CURSEFORGE) {
                    CurseForgeProject project = CurseForgeApi.getProjectBySlug(link.slug, classId(type));
                    if (project != null && link.slug.equalsIgnoreCase(project.slug)) {
                        result.results.add(new BrowserProject(project, type));
                    }
                } else {
                    ModrinthProject project = ModrinthApi.getProject(link.slug);
                    if (project != null && project.projectType != null
                        && (path(type).equals(project.projectType.name().toLowerCase(Locale.ROOT))
                        || (type == Type.plugins && target.supportsPlugins()
                            && ContentCompatibility.compatibleLoader(target, java.util.stream.Stream.empty(), false)
                                .test(project.loaders))
                        || (type == Type.datapack && project.loaders != null && project.loaders.contains("datapack")))) {
                        result.results.add(new BrowserProject(project.id, project.title, project.description,
                            project.iconUrl, project.downloads, project.slug, null, type));
                    }
                }
                if (result.results.isEmpty()) {
                    result.message = GetText.tr("Project not found. Check the link and content type.");
                }
            } else if (platform == ModPlatform.CURSEFORGE) {
                List<CurseForgeProject> hits = ContentSearch.curseForge(target, section, query, page, sort, category);
                if (hits == null) {
                    throw new IllegalStateException("CurseForge search unavailable");
                }
                for (CurseForgeProject hit : hits) {
                    result.results.add(new BrowserProject(hit, type));
                }
                result.more = hits.size() == Constants.CURSEFORGE_PAGINATION_SIZE;
            } else {
                ModrinthSearchResult response = ContentSearch.modrinth(target, section, query, page, sort, category);
                if (response == null || response.hits == null) {
                    throw new IllegalStateException("Modrinth search unavailable");
                }
                for (ModrinthSearchHit hit : response.hits) {
                    result.results.add(new BrowserProject(hit.projectId, hit.title, hit.description, hit.iconUrl,
                        hit.downloads, hit.slug, hit.author, type));
                }
                result.more = response.offset + response.hits.size() < response.totalHits;
            }
            return result;
        }
    }
}
