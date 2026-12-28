package com.takumi.flow;

import com.takumi.domain.PartType;

import java.util.List;

/** The steps of the guided build, in order. REVIEW is the last step and needs no parts. */
public enum BuildStep {
    CPU("CPU", List.of(PartType.CPU), List.of(PartType.CPU)),
    MOTHERBOARD("Motherboard", List.of(PartType.MOTHERBOARD), List.of(PartType.MOTHERBOARD)),
    MEMORY_STORAGE("Memory & Storage",
            List.of(PartType.MEMORY, PartType.STORAGE), List.of(PartType.MEMORY, PartType.STORAGE)),
    GPU("GPU", List.of(PartType.GPU), List.of(PartType.GPU)),
    POWER_COOLING("Power & Cooling",
            List.of(PartType.POWER_SUPPLY, PartType.COOLER), List.of(PartType.POWER_SUPPLY, PartType.COOLER)),
    CASE("Case & Aesthetics",
            List.of(PartType.CASE, PartType.FAN, PartType.MONITOR), List.of(PartType.CASE)),
    REVIEW("Review", List.of(), List.of());

    private final String label;
    private final List<PartType> categories;
    private final List<PartType> required;

    BuildStep(String label, List<PartType> categories, List<PartType> required) {
        this.label = label;
        this.categories = categories;
        this.required = required;
    }

    public String label() {
        return label;
    }

    /** Part types the user can browse at this step. */
    public List<PartType> categories() {
        return categories;
    }

    /** Part types the user must have chosen before moving on. */
    public List<PartType> required() {
        return required;
    }
}
