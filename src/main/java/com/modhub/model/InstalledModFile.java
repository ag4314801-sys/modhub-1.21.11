package com.modhub.model;

import java.nio.file.Path;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

public class InstalledModFile {
    private final Path path;
    private final String fileName;
    private final String displayName;
    private final String modId;
    private final String version;
    private final boolean enabled;
    private final long sizeBytes;
    private final Set<String> providedIds;
    private final String iconEntryPath;

    public InstalledModFile(
            Path path,
            String fileName,
            String displayName,
            String modId,
            String version,
            boolean enabled,
            long sizeBytes,
            Set<String> providedIds,
            String iconEntryPath
    ) {
        this.path = path;
        this.fileName = fileName;
        this.displayName = (displayName == null || displayName.trim().isEmpty()) ? fileName : displayName.trim();
        this.modId = (modId == null || modId.trim().isEmpty()) ? "" : modId.trim().toLowerCase(Locale.ROOT);
        this.version = (version == null) ? "" : version.trim();
        this.enabled = enabled;
        this.sizeBytes = Math.max(0L, sizeBytes);
        if (providedIds == null) {
            this.providedIds = Collections.emptySet();
        } else {
            this.providedIds = Collections.unmodifiableSet(new HashSet<>(providedIds));
        }
        this.iconEntryPath = iconEntryPath == null ? "" : iconEntryPath.trim();
    }

    public Path getPath() {
        return path;
    }

    public String getFileName() {
        return fileName;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getModId() {
        return modId;
    }

    public String getVersion() {
        return version;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public long getSizeBytes() {
        return sizeBytes;
    }

    public Set<String> getProvidedIds() {
        return providedIds;
    }

    public String getIconEntryPath() {
        return iconEntryPath;
    }

    public String getIconCacheKey() {
        if (iconEntryPath.isEmpty()) {
            return "";
        }
        return "jar:" + fileName.toLowerCase(Locale.ROOT) + "!" + iconEntryPath;
    }

    public String getFormattedSize() {
        if (sizeBytes >= 1024L * 1024L) {
            return String.format(Locale.ROOT, "%.1f MB", sizeBytes / (1024.0 * 1024.0));
        }
        if (sizeBytes >= 1024L) {
            return String.format(Locale.ROOT, "%.0f KB", sizeBytes / 1024.0);
        }
        return sizeBytes + " B";
    }
}
