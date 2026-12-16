package com.modhub.api;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.modhub.config.ModHubConfig;
import com.modhub.model.ModCategory;
import com.modhub.model.ModEntry;
import com.modhub.model.ModSource;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class CurseForgeApi {
    private static final String BASE_URL = "https://api.curseforge.com/v1";
    private static final String TARGET_MC_VERSION = "1.21.11";
    private static final int MINECRAFT_GAME_ID = 432;
    private static final int MODS_CLASS_ID = 6;
    private static final int FABRIC_LOADER_TYPE = 4;
    private static final int RELATION_REQUIRED_DEPENDENCY = 3;

    public static final class SearchResultPage {
        public final List<ModEntry> mods;
        public final int totalCount;

        public SearchResultPage(List<ModEntry> mods, int totalCount) {
            this.mods = Collections.unmodifiableList(mods);
            this.totalCount = Math.max(mods.size(), totalCount);
        }
    }

    public static final class FileDownload {
        public final int modId;
        public final int fileId;
        public final String fileName;
        public final String downloadUrl;
        public final List<Integer> requiredModIds;

        public FileDownload(int modId, int fileId, String fileName, String downloadUrl, List<Integer> requiredModIds) {
            this.modId = modId;
            this.fileId = fileId;
            this.fileName = fileName;
            this.downloadUrl = downloadUrl;
            this.requiredModIds = Collections.unmodifiableList(requiredModIds);
        }
    }

    private CurseForgeApi() {
    }

    public static SearchResultPage searchMods(
            String query,
            ModCategory category,
            int limit,
            String apiKey
    ) throws IOException {
        String cleanKey = ModHubConfig.sanitizeApiKey(apiKey);
        if (cleanKey.isEmpty()) {
            return new SearchResultPage(Collections.emptyList(), 0);
        }

        StringBuilder url = new StringBuilder();
        url.append(BASE_URL)
                .append("/mods/search?gameId=").append(MINECRAFT_GAME_ID)
                .append("&classId=").append(MODS_CLASS_ID)
                .append("&gameVersion=").append(TARGET_MC_VERSION)
                .append("&modLoaderType=").append(FABRIC_LOADER_TYPE)
                .append("&sortField=2&sortOrder=desc")
                .append("&pageSize=").append(Math.max(1, Math.min(50, limit)));

        if (category != null && category.getCurseForgeCategoryId() > 0) {
            url.append("&categoryId=").append(category.getCurseForgeCategoryId());
        }
        if (query != null && !query.trim().isEmpty()) {
            url.append("&searchFilter=").append(HttpClientUtil.urlEncode(query.trim()));
        }

        JsonElement root = HttpClientUtil.getJson(url.toString(), authHeaders(cleanKey));
        if (root == null || !root.isJsonObject()) {
            return new SearchResultPage(Collections.emptyList(), 0);
        }

        JsonObject obj = root.getAsJsonObject();
        int totalCount = 0;
        if (obj.has("pagination") && obj.get("pagination").isJsonObject()) {
            totalCount = getInt(obj.getAsJsonObject("pagination"), "totalCount", 0);
        }

        JsonArray data = obj.has("data") && obj.get("data").isJsonArray()
                ? obj.getAsJsonArray("data")
                : new JsonArray();

        List<ModEntry> results = new ArrayList<>(data.size());
        for (JsonElement element : data) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject mod = element.getAsJsonObject();
            int id = getInt(mod, "id", 0);
            if (id <= 0) {
                continue;
            }
            String slug = getString(mod, "slug", String.valueOf(id));
            String title = getString(mod, "name", slug);
            String description = getString(mod, "summary", "");
            long downloads = getLong(mod, "downloadCount", 0L);

            String iconUrl = "";
            if (mod.has("logo") && mod.get("logo").isJsonObject()) {
                JsonObject logo = mod.getAsJsonObject("logo");
                iconUrl = getString(logo, "thumbnailUrl", "");
                if (iconUrl.isEmpty()) {
                    iconUrl = getString(logo, "url", "");
                }
            }

            String author = "Unknown";
            if (mod.has("authors") && mod.get("authors").isJsonArray()) {
                JsonArray authors = mod.getAsJsonArray("authors");
                if (!authors.isEmpty() && authors.get(0).isJsonObject()) {
                    author = getString(authors.get(0).getAsJsonObject(), "name", "Unknown");
                }
            }

            List<String> categories = new ArrayList<>();
            if (mod.has("categories") && mod.get("categories").isJsonArray()) {
                for (JsonElement catEl : mod.getAsJsonArray("categories")) {
                    if (catEl.isJsonObject()) {
                        String catName = getString(catEl.getAsJsonObject(), "name", "");
                        if (!catName.isEmpty()) {
                            categories.add(catName);
                        }
                    }
                }
            }

            results.add(new ModEntry(
                    String.valueOf(id),
                    slug,
                    title,
                    author,
                    description,
                    downloads,
                    ModSource.CURSEFORGE,
                    categories,
                    iconUrl
            ));
        }

        return new SearchResultPage(results, totalCount);
    }

    public static FileDownload getLatestFileForTarget(int modId, String apiKey) throws IOException {
        String cleanKey = ModHubConfig.sanitizeApiKey(apiKey);
        if (cleanKey.isEmpty()) {
            throw new IOException("CurseForge API key is required.");
        }

        String url = BASE_URL + "/mods/" + modId
                + "/files?gameVersion=" + TARGET_MC_VERSION
                + "&modLoaderType=" + FABRIC_LOADER_TYPE + "&pageSize=20";

        JsonElement root = HttpClientUtil.getJson(url, authHeaders(cleanKey));
        if (root == null || !root.isJsonObject()) {
            return null;
        }

        JsonObject obj = root.getAsJsonObject();
        if (!obj.has("data") || !obj.get("data").isJsonArray()) {
            return null;
        }

        JsonArray files = obj.getAsJsonArray("data");
        if (files.isEmpty()) {
            return null;
        }

        JsonObject selected = pickPreferredFile(files);
        if (selected == null) {
            return null;
        }

        int fileId = getInt(selected, "id", 0);
        String fileName = getString(selected, "fileName", "");
        String downloadUrl = getString(selected, "downloadUrl", "");

        if (downloadUrl.isEmpty() && fileId > 0 && !fileName.isEmpty()) {
            int part1 = fileId / 1000;
            int part2 = fileId % 1000;
            downloadUrl = "https://edge.forgecdn.net/files/" + part1 + "/" + part2 + "/"
                    + HttpClientUtil.urlEncode(fileName).replace("+", "%20");
        }

        if (downloadUrl.isEmpty() || fileName.isEmpty()) {
            return null;
        }

        List<Integer> requiredDeps = new ArrayList<>();
        if (selected.has("dependencies") && selected.get("dependencies").isJsonArray()) {
            for (JsonElement depEl : selected.getAsJsonArray("dependencies")) {
                if (!depEl.isJsonObject()) {
                    continue;
                }
                JsonObject dep = depEl.getAsJsonObject();
                int relationType = getInt(dep, "relationType", 0);
                int depModId = getInt(dep, "modId", 0);
                if (relationType == RELATION_REQUIRED_DEPENDENCY && depModId > 0) {
                    requiredDeps.add(depModId);
                }
            }
        }

        return new FileDownload(modId, fileId, fileName, downloadUrl, requiredDeps);
    }

    public static Map<String, String> authHeaders(String apiKey) {
        Map<String, String> headers = new HashMap<>();
        String cleanKey = ModHubConfig.sanitizeApiKey(apiKey);
        if (!cleanKey.isEmpty()) {
            headers.put("x-api-key", cleanKey);
        }
        headers.put("Accept", "application/json");
        headers.put("User-Agent", HttpClientUtil.USER_AGENT);
        return headers;
    }

    public static Map<String, String> downloadHeaders(String apiKey) {
        Map<String, String> headers = new HashMap<>();
        String cleanKey = ModHubConfig.sanitizeApiKey(apiKey);
        if (!cleanKey.isEmpty()) {
            headers.put("x-api-key", cleanKey);
        }
        headers.put("Accept", "*/*");
        headers.put("User-Agent", HttpClientUtil.USER_AGENT);
        return headers;
    }

    private static JsonObject pickPreferredFile(JsonArray files) {
        JsonObject firstBeta = null;
        JsonObject firstAny = null;

        for (JsonElement el : files) {
            if (!el.isJsonObject()) {
                continue;
            }
            JsonObject file = el.getAsJsonObject();
            String fileName = getString(file, "fileName", "");
            if (!fileName.toLowerCase().endsWith(".jar")) {
                continue;
            }
            if (firstAny == null) {
                firstAny = file;
            }
            int releaseType = getInt(file, "releaseType", 1);
            if (releaseType == 1) {
                return file;
            }
            if (releaseType == 2 && firstBeta == null) {
                firstBeta = file;
            }
        }
        return firstBeta != null ? firstBeta : firstAny;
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
