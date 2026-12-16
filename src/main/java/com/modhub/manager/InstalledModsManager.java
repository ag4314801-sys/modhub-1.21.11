package com.modhub.manager;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.modhub.ModHubClient;
import com.modhub.model.InstalledModFile;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public class InstalledModsManager {
    private static final String JAR_SUFFIX = ".jar";
    private static final String DISABLED_SUFFIX = ".jar.disabled";

    private volatile List<InstalledModFile> cachedMods = Collections.emptyList();
    private volatile Set<String> cachedModIds = Collections.emptySet();
    private volatile Set<String> cachedFileNames = Collections.emptySet();

    public Path getModsDir() {
        return FabricLoader.getInstance().getGameDir().resolve("mods");
    }

    public synchronized List<InstalledModFile> scanMods() {
        Path modsDir = getModsDir();
        List<InstalledModFile> found = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        Set<String> names = new HashSet<>();

        if (!Files.exists(modsDir)) {
            try {
                Files.createDirectories(modsDir);
            } catch (IOException e) {
                ModHubClient.LOGGER.error("Could not create mods directory: {}", modsDir, e);
            }
        }

        if (Files.isDirectory(modsDir)) {
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(modsDir)) {
                for (Path entry : stream) {
                    if (!Files.isRegularFile(entry)) {
                        continue;
                    }
                    String fileName = entry.getFileName().toString();
                    String lower = fileName.toLowerCase(Locale.ROOT);
                    boolean enabled;
                    if (lower.endsWith(JAR_SUFFIX)) {
                        enabled = true;
                    } else if (lower.endsWith(DISABLED_SUFFIX)) {
                        enabled = false;
                    } else {
                        continue;
                    }

                    long size = 0L;
                    try {
                        size = Files.size(entry);
                    } catch (IOException ignored) {
                    }

                    InstalledModFile modFile = inspectJarMetadata(entry, fileName, enabled, size);
                    found.add(modFile);
                    names.add(lower);
                    if (lower.endsWith(DISABLED_SUFFIX)) {
                        names.add(lower.substring(0, lower.length() - ".disabled".length()));
                    }
                    if (!modFile.getModId().isEmpty()) {
                        ids.add(modFile.getModId());
                    }
                    ids.addAll(modFile.getProvidedIds());
                }
            } catch (IOException e) {
                ModHubClient.LOGGER.error("Failed to scan mods directory.", e);
            }
        }

        found.sort(Comparator.comparing(InstalledModFile::isEnabled).reversed()
                .thenComparing(InstalledModFile::getDisplayName, String.CASE_INSENSITIVE_ORDER));

        this.cachedMods = Collections.unmodifiableList(found);
        this.cachedModIds = Collections.unmodifiableSet(ids);
        this.cachedFileNames = Collections.unmodifiableSet(names);
        return this.cachedMods;
    }

    public List<InstalledModFile> getCachedMods() {
        return cachedMods;
    }

    /**
     * Counts only active enabled mods (files ending with .jar and NOT .jar.disabled / .disabled).
     */
    public int getEnabledModCount() {
        int count = 0;
        for (InstalledModFile mod : cachedMods) {
            String lower = mod.getFileName().toLowerCase(Locale.ROOT);
            if (mod.isEnabled() && lower.endsWith(JAR_SUFFIX) && !lower.endsWith(".disabled")) {
                count++;
            }
        }
        return count;
    }

    /**
     * Counts disabled mod files (.jar.disabled).
     */
    public int getDisabledModCount() {
        int count = 0;
        for (InstalledModFile mod : cachedMods) {
            if (!mod.isEnabled() || mod.getFileName().toLowerCase(Locale.ROOT).endsWith(".disabled")) {
                count++;
            }
        }
        return count;
    }

    public boolean isModIdPresent(String modId) {
        if (modId == null || modId.trim().isEmpty()) {
            return false;
        }
        String normalized = modId.trim().toLowerCase(Locale.ROOT);
        if (FabricLoader.getInstance().isModLoaded(normalized)) {
            return true;
        }
        if ("fabric-api".equals(normalized) && FabricLoader.getInstance().isModLoaded("fabric")) {
            return true;
        }
        if ("fabric".equals(normalized) && FabricLoader.getInstance().isModLoaded("fabric-api")) {
            return true;
        }
        return cachedModIds.contains(normalized)
                || ("fabric-api".equals(normalized) && cachedModIds.contains("fabric"))
                || ("fabric".equals(normalized) && cachedModIds.contains("fabric-api"));
    }

    public boolean isFileNamePresent(String fileName) {
        if (fileName == null || fileName.trim().isEmpty()) {
            return false;
        }
        String lower = fileName.trim().toLowerCase(Locale.ROOT);
        if (cachedFileNames.contains(lower)) {
            return true;
        }
        Path direct = getModsDir().resolve(fileName);
        Path disabled = getModsDir().resolve(fileName + ".disabled");
        return Files.exists(direct) || Files.exists(disabled);
    }

    public synchronized String toggleMod(InstalledModFile modFile) {
        Path current = modFile.getPath();
        String name = modFile.getFileName();
        Path target;
        if (modFile.isEnabled()) {
            target = current.resolveSibling(name + ".disabled");
        } else if (name.toLowerCase(Locale.ROOT).endsWith(DISABLED_SUFFIX)) {
            String stripped = name.substring(0, name.length() - ".disabled".length());
            target = current.resolveSibling(stripped);
        } else {
            return "Unexpected file extension: " + name;
        }

        try {
            Files.move(current, target, StandardCopyOption.REPLACE_EXISTING);
            ModHubClient.incrementPendingChanges();
            scanMods();
            return null;
        } catch (IOException e) {
            ModHubClient.LOGGER.error("Failed to toggle mod {}", name, e);
            return "Cannot rename " + name + " (file may be locked by Windows JVM).";
        }
    }

    public synchronized String deleteMod(InstalledModFile modFile) {
        Path current = modFile.getPath();
        try {
            Files.deleteIfExists(current);
            ModHubClient.incrementPendingChanges();
            scanMods();
            return null;
        } catch (IOException e) {
            ModHubClient.LOGGER.error("Failed to delete mod {}", modFile.getFileName(), e);
            return "Cannot delete " + modFile.getFileName() + " while loaded; disable or close game first.";
        }
    }

    private InstalledModFile inspectJarMetadata(Path jarPath, String fileName, boolean enabled, long size) {
        String displayName = cleanFallbackName(fileName);
        String modId = "";
        String version = "";
        String iconEntryPath = "";
        Set<String> provided = new HashSet<>();

        try (ZipFile zip = new ZipFile(jarPath.toFile())) {
            ZipEntry entry = zip.getEntry("fabric.mod.json");
            if (entry != null) {
                try (InputStream is = zip.getInputStream(entry);
                     InputStreamReader reader = new InputStreamReader(is, StandardCharsets.UTF_8)) {
                    JsonElement parsed = JsonParser.parseReader(reader);
                    if (parsed != null && parsed.isJsonObject()) {
                        JsonObject json = parsed.getAsJsonObject();
                        if (json.has("id") && json.get("id").isJsonPrimitive()) {
                            modId = json.get("id").getAsString().toLowerCase(Locale.ROOT);
                        }
                        if (json.has("name") && json.get("name").isJsonPrimitive()) {
                            displayName = json.get("name").getAsString();
                        } else if (!modId.isEmpty()) {
                            displayName = modId;
                        }
                        if (json.has("version") && json.get("version").isJsonPrimitive()) {
                            version = json.get("version").getAsString();
                        }
                        if (json.has("icon") && !json.get("icon").isJsonNull()) {
                            iconEntryPath = extractIconPath(json.get("icon"));
                        }
                        if (json.has("provides") && json.get("provides").isJsonArray()) {
                            for (JsonElement p : json.getAsJsonArray("provides")) {
                                if (p.isJsonPrimitive()) {
                                    provided.add(p.getAsString().toLowerCase(Locale.ROOT));
                                }
                            }
                        }
                    }
                }
            }
        } catch (Exception ignored) {
            // Non-Fabric JAR or unreadable zip; fall back to filename.
        }

        return new InstalledModFile(jarPath, fileName, displayName, modId, version, enabled, size, provided, iconEntryPath);
    }

    private static String extractIconPath(JsonElement iconElement) {
        if (iconElement.isJsonPrimitive()) {
            return normalizeZipPath(iconElement.getAsString());
        }
        if (iconElement.isJsonObject()) {
            JsonObject obj = iconElement.getAsJsonObject();
            String bestPath = "";
            int bestDelta = Integer.MAX_VALUE;
            for (Map.Entry<String, JsonElement> e : obj.entrySet()) {
                if (!e.getValue().isJsonPrimitive()) {
                    continue;
                }
                String candidate = normalizeZipPath(e.getValue().getAsString());
                if (candidate.isEmpty()) {
                    continue;
                }
                try {
                    int size = Integer.parseInt(e.getKey().trim());
                    int delta = Math.abs(size - 64);
                    if (delta < bestDelta) {
                        bestDelta = delta;
                        bestPath = candidate;
                    }
                } catch (NumberFormatException ex) {
                    if (bestPath.isEmpty()) {
                        bestPath = candidate;
                    }
                }
            }
            return bestPath;
        }
        return "";
    }

    private static String normalizeZipPath(String rawPath) {
        if (rawPath == null) {
            return "";
        }
        String cleaned = rawPath.trim().replace('\\', '/');
        while (cleaned.startsWith("/")) {
            cleaned = cleaned.substring(1);
        }
        return cleaned;
    }

    private static String cleanFallbackName(String fileName) {
        String lower = fileName.toLowerCase(Locale.ROOT);
        if (lower.endsWith(DISABLED_SUFFIX)) {
            return fileName.substring(0, fileName.length() - DISABLED_SUFFIX.length());
        }
        if (lower.endsWith(JAR_SUFFIX)) {
            return fileName.substring(0, fileName.length() - JAR_SUFFIX.length());
        }
        return fileName;
    }
}
