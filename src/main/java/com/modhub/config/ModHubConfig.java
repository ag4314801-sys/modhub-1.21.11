package com.modhub.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.modhub.ModHubClient;
import net.fabricmc.loader.api.FabricLoader;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public class ModHubConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String CONFIG_FILE_NAME = "modhub.json";

    public String curseForgeApiKey = "";
    public boolean autoDownloadDependencies = true;
    public int maxResultsPerSource = 20;

    public static Path getConfigPath() {
        return FabricLoader.getInstance().getConfigDir().resolve(CONFIG_FILE_NAME);
    }

    public static ModHubConfig load() {
        Path path = getConfigPath();
        if (Files.exists(path)) {
            try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
                ModHubConfig loaded = GSON.fromJson(reader, ModHubConfig.class);
                if (loaded != null) {
                    loaded.sanitize();
                    return loaded;
                }
            } catch (Exception e) {
                ModHubClient.LOGGER.error("Failed to read config/modhub.json; using defaults.", e);
            }
        }
        ModHubConfig defaults = new ModHubConfig();
        defaults.save();
        return defaults;
    }

    public void save() {
        sanitize();
        Path path = getConfigPath();
        try {
            Path parent = path.getParent();
            if (parent != null && !Files.exists(parent)) {
                Files.createDirectories(parent);
            }
            try (BufferedWriter writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
                GSON.toJson(this, writer);
            }
        } catch (IOException e) {
            ModHubClient.LOGGER.error("Failed to save config/modhub.json.", e);
        }
    }

    public boolean hasCurseForgeApiKey() {
        return curseForgeApiKey != null && !curseForgeApiKey.trim().isEmpty();
    }

    public String getTrimmedCurseForgeApiKey() {
        return curseForgeApiKey == null ? "" : curseForgeApiKey.trim();
    }

    private void sanitize() {
        if (curseForgeApiKey == null) {
            curseForgeApiKey = "";
        } else {
            curseForgeApiKey = curseForgeApiKey.trim();
        }
        if (maxResultsPerSource < 5) {
            maxResultsPerSource = 5;
        } else if (maxResultsPerSource > 50) {
            maxResultsPerSource = 50;
        }
    }
}
