package com.modhub.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class ModEntry {
    private final String id;
    private final String slug;
    private final String title;
    private final String author;
    private final String description;
    private final long downloads;
    private final ModSource source;
    private final List<String> categories;
    private final String iconUrl;

    public ModEntry(
            String id,
            String slug,
            String title,
            String author,
            String description,
            long downloads,
            ModSource source,
            List<String> categories,
            String iconUrl
    ) {
        this.id = id == null ? "" : id;
        this.slug = slug == null ? "" : slug;
        this.title = title == null ? "Unknown Mod" : title;
        this.author = author == null ? "Unknown" : author;
        this.description = description == null ? "" : description.replace('\n', ' ').replace('\r', ' ').trim();
        this.downloads = Math.max(0L, downloads);
        this.source = source == null ? ModSource.MODRINTH : source;
        if (categories == null) {
            this.categories = Collections.emptyList();
        } else {
            this.categories = Collections.unmodifiableList(new ArrayList<>(categories));
        }
        this.iconUrl = iconUrl == null ? "" : iconUrl.trim();
    }

    public String getId() {
        return id;
    }

    public String getSlug() {
        return slug;
    }

    public String getTitle() {
        return title;
    }

    public String getAuthor() {
        return author;
    }

    public String getDescription() {
        return description;
    }

    public long getDownloads() {
        return downloads;
    }

    public ModSource getSource() {
        return source;
    }

    public List<String> getCategories() {
        return categories;
    }

    public String getIconUrl() {
        return iconUrl;
    }

    public String getUniqueKey() {
        return source.name() + ":" + id;
    }

    public String getFormattedDownloads() {
        if (downloads >= 1_000_000L) {
            return String.format(Locale.ROOT, "%.1fM", downloads / 1_000_000.0);
        }
        if (downloads >= 1_000L) {
            return String.format(Locale.ROOT, "%.1fK", downloads / 1_000.0);
        }
        return String.valueOf(downloads);
    }
}
