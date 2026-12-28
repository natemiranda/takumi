package com.takumi.domain;

import java.util.UUID;

public final class PowerSupply extends Part {

    private final int wattage;
    private final String efficiencyRating;
    private final String formFactor;
    private final boolean modular;

    public PowerSupply(UUID partId, String name, String brand, Integer performanceScore,
                       int wattage, String efficiencyRating, String formFactor, boolean modular) {
        super(partId, name, brand, performanceScore);
        this.wattage = wattage;
        this.efficiencyRating = efficiencyRating;
        this.formFactor = formFactor;
        this.modular = modular;
    }

    @Override
    public PartType type() {
        return PartType.POWER_SUPPLY;
    }

    public int wattage() {
        return wattage;
    }

    public String efficiencyRating() {
        return efficiencyRating;
    }

    public String formFactor() {
        return formFactor;
    }

    public boolean modular() {
        return modular;
    }
}
