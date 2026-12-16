package com.modhub.manager;

import com.modhub.ModHubClient;
import com.modhub.api.CurseForgeApi;
import com.modhub.api.HttpClientUtil;
import com.modhub.api.ModrinthApi;
import com.modhub.model.ModEntry;
import com.modhub.model.ModSource;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ModInstaller {
    private static final int MAX_DEPENDENCY_DEPTH = 6;

    // Known Modrinth project IDs -> Fabric mod IDs
    private static final Map<String, String> MODRINTH_ID_TO_MOD_ID = Map.of(
            "P7dR8mSH", "fabric-api",
            "Ha28R6CL", "fabric-language-kotlin",
            "9s6osm5g", "cloth-config",
            "mOgUt4GM", "modmenu",
            "lhGA9TYQ", "architectury",
            "1eAoo2KR", "yet_another_config_lib_v3",
            "AANobbMI", "sodium",
            "gvQqBUqZ", "lithium",
            "YL57xq9U", "iris"
    );

    // Known CurseForge numeric mod IDs -> Fabric mod IDs
    private static final Map<Integer, String> CURSEFORGE_ID_TO_MOD_ID = Map.of(
            306612, "fabric-api",
            308769, "fabric-language-kotlin",
            348521, "cloth-config",
            308702, "modmenu",
            419699, "architectury"
    );

    private final InstalledModsManager installedModsManager;
    private final ExecutorService executor;
    private final Set<String> activeInstallKeys = Collections.synchronizedSet(new HashSet<>());

    private volatile boolean busy = false;
    private volatile float progress = 0.0f;
    private volatile String activeDownloadName = "";
    private volatile int activeDownloadPercent = 0;
    private volatile String statusMessage = "Ready. Search Modrinth & CurseForge for 1.21.11 Fabric mods.";

    public ModInstaller(InstalledModsManager installedModsManager) {
        this.installedModsManager = installedModsManager;
        this.executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "ModHub-Installer");
            t.setDaemon(true);
            return t;
        });
    }

    public boolean isBusy() {
        return busy;
    }

    public float getProgress() {
        return progress;
    }

    public int getActiveInstallCount() {
        return activeInstallKeys.size();
    }

    public String getStatusMessage() {
        return statusMessage;
    }

    public void setStatusMessage(String message) {
        this.statusMessage = message == null ? "" : message;
    }

    /**
     * Returns dynamic footer text while one or more downloads are active:
     * "Downloading <ModName> (<Percent>%)..." or
     * "Downloading <ModName> (<Percent>%) • <N> in queue..."
     */
    public String getActiveDownloadFooterText() {
        if (!busy) {
            return "";
        }
        String name = (activeDownloadName == null || activeDownloadName.isEmpty()) ? "mod" : activeDownloadName;
        int pct = Math.max(0, Math.min(100, activeDownloadPercent));
        int queued = Math.max(0, activeInstallKeys.size() - 1);
        if (queued > 0) {
            return "Downloading " + name + " (" + pct + "%) \u2022 " + queued + " in queue...";
        }
        return "Downloading " + name + " (" + pct + "%)...";
    }

    public boolean isInstalling(ModEntry entry) {
        return entry != null && activeInstallKeys.contains(entry.getUniqueKey());
    }

    public boolean isLikelyInstalled(ModEntry entry) {
        if (entry == null) {
            return false;
        }
        if (entry.getSource() == ModSource.MODRINTH) {
            String mapped = MODRINTH_ID_TO_MOD_ID.get(entry.getId());
            if (mapped != null && installedModsManager.isModIdPresent(mapped)) {
                return true;
            }
        } else if (entry.getSource() == ModSource.CURSEFORGE) {
            try {
                int cfId = Integer.parseInt(entry.getId());
                String mapped = CURSEFORGE_ID_TO_MOD_ID.get(cfId);
                if (mapped != null && installedModsManager.isModIdPresent(mapped)) {
                    return true;
                }
            } catch (NumberFormatException ignored) {
            }
        }
        return installedModsManager.isModIdPresent(entry.getSlug());
    }

    public CompletableFuture<Integer> installModAsync(final ModEntry entry) {
        final String key = entry.getUniqueKey();
        activeInstallKeys.add(key);

        return CompletableFuture.supplyAsync(() -> {
            busy = true;
            progress = 0.0f;
            activeDownloadName = entry.getTitle();
            activeDownloadPercent = 0;
            int downloadedCount = 0;
            try {
                installedModsManager.scanMods();
                Set<String> visited = new HashSet<>();
                if (entry.getSource() == ModSource.MODRINTH) {
                    downloadedCount = installModrinthRecursive(entry.getId(), null, entry.getTitle(), visited, 0);
                } else if (entry.getSource() == ModSource.CURSEFORGE) {
                    int cfModId = Integer.parseInt(entry.getId());
                    String apiKey = ModHubClient.getConfig().getTrimmedCurseForgeApiKey();
                    downloadedCount = installCurseForgeRecursive(cfModId, entry.getTitle(), apiKey, visited, 0);
                }

                installedModsManager.scanMods();
                progress = 1.0f;
                activeDownloadPercent = 100;
                if (downloadedCount > 0) {
                    ModHubClient.markPendingChanges();
                    statusMessage = ModHubClient.PENDING_CHANGES_HINT;
                } else {
                    statusMessage = entry.getTitle() + " is already installed in /mods.";
                }
                return downloadedCount;
            } catch (Exception e) {
                ModHubClient.LOGGER.error("Failed to install {}", entry.getTitle(), e);
                statusMessage = safeMessage(e);
                return 0;
            } finally {
                activeInstallKeys.remove(key);
                busy = !activeInstallKeys.isEmpty();
                if (!busy) {
                    progress = 0.0f;
                    activeDownloadName = "";
                    activeDownloadPercent = 0;
                }
            }
        }, executor);
    }

    private int installModrinthRecursive(
            String projectId,
            String versionId,
            String displayHint,
            Set<String> visited,
            int depth
    ) throws IOException {
        if (depth > MAX_DEPENDENCY_DEPTH) {
            return 0;
        }
        String visitKey = "MR:" + (projectId != null && !projectId.isEmpty() ? projectId : versionId);
        if (!visited.add(visitKey)) {
            return 0;
        }

        if (projectId != null && !projectId.isEmpty()) {
            String mappedModId = MODRINTH_ID_TO_MOD_ID.get(projectId);
            if (mappedModId != null && installedModsManager.isModIdPresent(mappedModId)) {
                return 0;
            }
        }

        String label = (displayHint != null && !displayHint.isEmpty()) ? displayHint : projectId;
        activeDownloadName = label;
        activeDownloadPercent = 0;
        statusMessage = "Resolving " + label + " (Modrinth 1.21.11)...";

        ModrinthApi.VersionDownload version;
        if (versionId != null && !versionId.isEmpty()) {
            version = ModrinthApi.getVersionById(versionId);
        } else {
            version = ModrinthApi.getLatestVersionForTarget(projectId);
        }

        if (version == null) {
            if (depth == 0) {
                throw new IOException("No 1.21.11 Fabric build found on Modrinth.");
            }
            ModHubClient.LOGGER.warn("No 1.21.11 Fabric build for Modrinth dependency {}", visitKey);
            return 0;
        }

        if (version.projectId != null && !version.projectId.isEmpty()) {
            String mapped = MODRINTH_ID_TO_MOD_ID.get(version.projectId);
            if (mapped != null && installedModsManager.isModIdPresent(mapped)) {
                return 0;
            }
        }

        int count = 0;
        if (!installedModsManager.isFileNamePresent(version.fileName)) {
            downloadJarWithProgress(version.downloadUrl, version.fileName, label, null);
            ModHubClient.markPendingChanges();
            installedModsManager.scanMods();
            count++;
        }

        if (ModHubClient.getConfig().autoDownloadDependencies) {
            for (ModrinthApi.DependencyRef dep : version.requiredDependencies) {
                count += installModrinthRecursive(dep.projectId, dep.versionId, "dependency", visited, depth + 1);
            }
        }
        return count;
    }

    private int installCurseForgeRecursive(
            int modId,
            String displayHint,
            String apiKey,
            Set<String> visited,
            int depth
    ) throws IOException {
        if (depth > MAX_DEPENDENCY_DEPTH) {
            return 0;
        }
        String visitKey = "CF:" + modId;
        if (!visited.add(visitKey)) {
            return 0;
        }

        String mappedModId = CURSEFORGE_ID_TO_MOD_ID.get(modId);
        if (mappedModId != null && installedModsManager.isModIdPresent(mappedModId)) {
            return 0;
        }

        String label = (displayHint != null && !displayHint.isEmpty()) ? displayHint : ("CF#" + modId);
        activeDownloadName = label;
        activeDownloadPercent = 0;
        statusMessage = "Resolving " + label + " (1.21.11)...";

        CurseForgeApi.FileDownload file = CurseForgeApi.getLatestFileForTarget(modId, apiKey);
        if (file == null) {
            if (depth == 0) {
                throw new IOException("No 1.21.11 Fabric build found on CurseForge.");
            }
            ModHubClient.LOGGER.warn("No 1.21.11 Fabric build for CurseForge dependency {}", modId);
            return 0;
        }

        int count = 0;
        if (!installedModsManager.isFileNamePresent(file.fileName)) {
            downloadJarWithProgress(file.downloadUrl, file.fileName, label, CurseForgeApi.downloadHeaders(apiKey));
            ModHubClient.markPendingChanges();
            installedModsManager.scanMods();
            count++;
        }

        if (ModHubClient.getConfig().autoDownloadDependencies) {
            for (Integer depModId : file.requiredModIds) {
                if (depModId != null && depModId > 0) {
                    count += installCurseForgeRecursive(depModId, "CF#" + depModId, apiKey, visited, depth + 1);
                }
            }
        }
        return count;
    }

    private void downloadJarWithProgress(
            String url,
            final String fileName,
            final String displayName,
            Map<String, String> headers
    ) throws IOException {
        Path target = installedModsManager.getModsDir().resolve(fileName);
        activeDownloadName = (displayName != null && !displayName.isEmpty()) ? displayName : fileName;
        activeDownloadPercent = 0;
        progress = 0.05f;
        statusMessage = getActiveDownloadFooterText();

        HttpClientUtil.downloadFile(url, target, headers, (downloadedBytes, totalBytes) -> {
            if (totalBytes > 0L) {
                progress = Math.min(1.0f, (float) downloadedBytes / (float) totalBytes);
                activeDownloadPercent = Math.round(progress * 100.0f);
            } else {
                progress = 0.5f;
                activeDownloadPercent = 50;
            }
            statusMessage = getActiveDownloadFooterText();
        });
    }

    private static String safeMessage(Exception e) {
        String msg = e.getMessage();
        if (msg == null || msg.trim().isEmpty()) {
            return "Install failed: " + e.getClass().getSimpleName();
        }
        return msg.length() > 140 ? msg.substring(0, 140) + "..." : msg;
    }
}
