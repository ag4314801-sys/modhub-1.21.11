package com.modhub.model;

public enum ModCategory {
    ALL("All", null, 0),
    PVP_HUD("PvP / HUD", new String[]{"combat", "equipment", "social"}, 434),
    OPTIMIZATION("Optimization", new String[]{"optimization"}, 6814),
    UTILITY("Utility", new String[]{"utility"}, 5191),
    LIBRARY("Library", new String[]{"library"}, 421);

    private final String label;
    private final String[] modrinthCategories;
    private final int curseForgeCategoryId;

    ModCategory(String label, String[] modrinthCategories, int curseForgeCategoryId) {
        this.label = label;
        this.modrinthCategories = modrinthCategories;
        this.curseForgeCategoryId = curseForgeCategoryId;
    }

    public String getLabel() {
        return label;
    }

    public String[] getModrinthCategories() {
        return modrinthCategories;
    }

    public int getCurseForgeCategoryId() {
        return curseForgeCategoryId;
    }

    public ModCategory next() {
        ModCategory[] values = values();
        return values[(this.ordinal() + 1) % values.length];
    }
}
