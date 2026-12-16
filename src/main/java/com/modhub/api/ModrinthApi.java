package com.modhub.api;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.modhub.model.ModCategory;
import com.modhub.model.ModEntry;
import com.modhub.model.ModSource;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class ModrinthApi {
    private static final String BASE_URL = "https://api.modrinth.com/v2";
    private static final String TARGET_MC_VERSION = "1.21.11";

    public static final class SearchResultPage {
        public final List<ModEntry> mods;
        public final int totalHits;

        public SearchResultPage(List<ModEntry> mods, int totalHits) {
            this.mods = Collections.unmodifiableList(mods);
            this.totalHits = Math.max(mods.size(), totalHits);
        }
    }

    public static final class DependencyRef {
        public final String projectId;
        public final String versionId;

        public DependencyRef(String projectId, String versionId) {
            this.projectId = projectId;
            this.versionId = versionId;
        }
    }

    public static final class VersionDownload {
        public final String versionId;
        public final String projectId;
        public final String versionNumber;
        public final String fileName;
        public final String downloadUrl;
        public final List<DependencyRef> requiredDependencies;

        public VersionDownload(
                String versionId,
                String projectId,
                String versionNumber,
                String fileName,
                String downloadUrl,
                List<DependencyRef> requiredDependencies
        ) {
            this.versionId = versionId;
            this.projectId = projectId;
            this.versionNumber = versionNumber;
            this.fileName = fileName;
            this.downloadUrl = downloadUrl;
            this.requiredDependencies = Collections.unmodifiableList(requiredDependencies);
        }
    }

    private ModrinthApi() {
    }

    public static SearchResultPage searchMods(String query, ModCategory category, int limit) throws IOException {
        StringBuilder facets = new StringBuilder();
        facets.append("[[\"versions:").append(TARGET_MC_VERSION).append("\"],[\"categories:fabric\"],[\"project_type:mod\"]");

        if (category != null && category.getModrinthCategories() != null && category.getModrinthCategories().length > 0) {
            facets.append(",[");
            String[] cats = category.getModrinthCategories();
            for (int i = 0; i < cats.length; i++) {
                if (i > 0) {
                    facets.append(',');
                }
                facets.append("\"categories:").append(cats[i]).append("\"");
            }
            facets.append(']');
        }
        facets.append(']');

        StringBuilder url = new StringBuilder();
        url.append(BASE_URL).append("/search?facets=").append(HttpClientUtil.urlEncode(facets.toString()));
        url.append("&limit=").append(Math.max(1, Math.min(50, limit)));
        if (query != null && !query.trim().isEmpty()) {
            url.append("&query=").append(HttpClientUtil.urlEncode(query.trim()));
        }

        JsonElement root = HttpClientUtil.getJson(url.toString(), null);
        if (root == null || !root.isJsonObject()) {
            return new SearchResultPage(Collections.emptyList(), 0);
        }

        JsonObject obj = root.getAsJsonObject();
        int totalHits = getInt(obj, "total_hits", 0);
        JsonArray hits = obj.has("hits") && obj.get("hits").isJsonArray()
                ? obj.getAsJsonArray("hits")
                : new JsonArray();

        List<ModEntry> results = new ArrayList<>(hits.size());
        for (JsonElement element : hits) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject hit = element.getAsJsonObject();
            String id = getString(hit, "project_id", "");
            if (id.isEmpty()) {
                continue;
            }
            String slug = getString(hit, "slug", id);
            String title = getString(hit, "title", slug);
            String author = getString(hit, "author", "Unknown");
            String description = getString(hit, "description", "");
            long downloads = getLong(hit, "downloads", 0L);
            String iconUrl = getString(hit, "icon_url", "");

            List<String> categories = new ArrayList<>();
            if (hit.has("categories") && hit.get("categories").isJsonArray()) {
                for (JsonElement catEl : hit.getAsJsonArray("categories")) {
                    if (catEl.isJsonPrimitive()) {
                        categories.add(catEl.getAsString());
                    }
                }
            }

            results.add(new ModEntry(
                    id, slug, title, author, description, downloads, ModSource.MODRINTH, categories, iconUrl
            ));
        }

        return new SearchResultPage(results, totalHits);
    }

    public static VersionDownload getLatestVersionForTarget(String projectId) throws IOException {
        String loaders = HttpClientUtil.urlEncode("[\"fabric\"]");
        String gameVersions = HttpClientUtil.urlEncode("[\"" + TARGET_MC_VERSION + "\"]");
        String url = BASE_URL + "/project/" + HttpClientUtil.urlEncode(projectId)
                + "/version?loaders=" + loaders
                + "&game_versions=" + gameVersions
                + "&include_changelog=false";

        JsonElement root = HttpClientUtil.getJson(url, null);
        if (root == null || !root.isJsonArray()) {
            return null;
        }

        JsonArray versions = root.getAsJsonArray();
        if (versions.isEmpty()) {
            return null;
        }

        JsonObject selected = pickPreferredVersion(versions);
        if (selected == null) {
            return null;
        }

        return parseVersionObject(selected);
    }

    public static VersionDownload getVersionById(String versionId) throws IOException {
        String url = BASE_URL + "/version/" + HttpClientUtil.urlEncode(versionId);
        JsonElement root = HttpClientUtil.getJson(url, null);
        if (root == null || !root.isJsonObject()) {
            return null;
        }
        return parseVersionObject(root.getAsJsonObject());
    }

    private static JsonObject pickPreferredVersion(JsonArray versions) {
        JsonObject firstBeta = null;
        JsonObject firstAny = null;

        for (JsonElement el : versions) {
            if (!el.isJsonObject()) {
                continue;
            }
            JsonObject ver = el.getAsJsonObject();
            if (!hasJarFile(ver)) {
                continue;
            }
            if (firstAny == null) {
                firstAny = ver;
            }
            String type = getString(ver, "version_type", "release");
            if ("release".equalsIgnoreCase(type)) {
                return ver;
            }
            if ("beta".equalsIgnoreCase(type) && firstBeta == null) {
                firstBeta = ver;
            }
        }
        return firstBeta != null ? firstBeta : firstAny;
    }

    private static boolean hasJarFile(JsonObject versionObj) {
        if (!versionObj.has("files") || !versionObj.get("files").isJsonArray()) {
            return false;
        }
        for (JsonElement el : versionObj.getAsJsonArray("files")) {
            if (el.isJsonObject()) {
                JsonObject file = el.getAsJsonObject();
                String url = getString(file, "url", "");
                String filename = getString(file, "filename", "");
                if (!url.isEmpty() && filename.toLowerCase().endsWith(".jar")) {
                    return true;
                }
            }
        }
        return false;
    }

    private static VersionDownload parseVersionObject(JsonObject ver) {
        String versionId = getString(ver, "id", "");
        String projectId = getString(ver, "project_id", "");
        String versionNumber = getString(ver, "version_number", "");

        String chosenUrl = "";
        String chosenFileName = "";
        if (ver.has("files") && ver.get("files").isJsonArray()) {
            for (JsonElement el : ver.getAsJsonArray("files")) {
                if (!el.isJsonObject()) {
                    continue;
                }
                JsonObject file = el.getAsJsonObject();
                String url = getString(file, "url", "");
                String name = getString(file, "filename", "");
                boolean primary = file.has("primary") && !file.get("primary").isJsonNull()
                        && file.get("primary").getAsBoolean();

                if (!url.isEmpty() && name.toLowerCase().endsWith(".jar")) {
                    if (primary || chosenUrl.isEmpty()) {
                        chosenUrl = url;
                        chosenFileName = name;
                        if (primary) {
                            break;
                        }
                    }
                }
            }
        }

        if (chosenUrl.isEmpty() || chosenFileName.isEmpty()) {
            return null;
        }

        List<DependencyRef> deps = new ArrayList<>();
        if (ver.has("dependencies") && ver.get("dependencies").isJsonArray()) {
            for (JsonElement el : ver.getAsJsonArray("dependencies")) {
                if (!el.isJsonObject()) {
                    continue;
                }
                JsonObject dep = el.getAsJsonObject();
                String depType = getString(dep, "dependency_type", "");
                if ("required".equalsIgnoreCase(depType)) {
                    String depProjectId = getString(dep, "project_id", "");
                    String depVersionId = getString(dep, "version_id", "");
                    if (!depProjectId.isEmpty() || !depVersionId.isEmpty()) {
                        deps.add(new DependencyRef(depProjectId, depVersionId));
                    }
                }
            }
        }

        return new VersionDownload(versionId, projectId, versionNumber, chosenFileName, chosenUrl, deps);
    }

    private static String getString(JsonObject obj, String key, String defaultVal) {
        if (obj.has(key) && !obj.get(key).isJsonNull() && obj.get(key).isJsonPrimitive()) {
            return obj.get(key).getAsString();
        }
        return defaultVal;
    }

    private static int getInt(JsonObject obj, String key, int defaultVal) {
        if (obj.has(key) && !obj.get(key).isJsonNull() && obj.get(key).isJsonPrimitive()) {
            try {
                return obj.get(key).getAsInt();
            } catch (NumberFormatException ignored) {
            }
        }
        return defaultVal;
    }

    private static long getLong(JsonObject obj, String key, long defaultVal) {
        if (obj.has(key) && !obj.get(key).isJsonNull() && obj.get(key).isJsonPrimitive()) {
            try {
                return obj.get(key).getAsLong();
            } catch (NumberFormatException ignored) {
            }
        }
        return defaultVal;
    }
}
