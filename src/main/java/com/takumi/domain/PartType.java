package com.takumi.domain;

/**
 * The kinds of part in the catalog. Each type belongs to one catalog category, which has a short
 * slug (used in URLs and by the front end), a label for the build slot, and a flag saying whether
 * a build may hold more than one part of this type.
 */
public enum PartType {
    CPU("cpu", "CPU", false),
    GPU("gpu", "GPU", false),
    MOTHERBOARD("motherboard", "Motherboard", false),
    MEMORY("ram", "Memory", false),
    STORAGE("storage", "Storage", true),
    POWER_SUPPLY("psu", "Power Supply", false),
    CASE("case", "Case", false),
    COOLER("cooler", "CPU Cooler", false),
    FAN("fans", "Fans", true),
    MONITOR("monitor", "Monitor", true);

    private final String slug;
    private final String slotLabel;
    private final boolean multi;

    PartType(String slug, String slotLabel, boolean multi) {
        this.slug = slug;
        this.slotLabel = slotLabel;
        this.multi = multi;
    }

    /** The type with this category slug. Throws if there is none. */
    public static PartType bySlug(String slug) {
        for (PartType t : values()) {
            if (t.slug.equals(slug)) {
                return t;
            }
        }
        throw new IllegalArgumentException("Unknown category slug " + slug);
    }

    public String slug() {
        return slug;
    }

    public String slotLabel() {
        return slotLabel;
    }

    public boolean multi() {
        return multi;
    }
}
