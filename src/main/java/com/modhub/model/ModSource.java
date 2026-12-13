package com.modhub.model;

public enum ModSource {
    ALL("All"),
    MODRINTH("Modrinth"),
    CURSEFORGE("CurseForge");

    private final String label;

    ModSource(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    public ModSource next() {
        ModSource[] values = values();
        return values[(this.ordinal() + 1) % values.length];
    }
}
