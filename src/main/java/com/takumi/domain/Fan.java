package com.takumi.domain;

import java.util.UUID;

/** Case fans. No spec fields yet: the compatibility rules do not use them. */
public final class Fan extends Part {

    public Fan(UUID partId, String name, String brand, Integer performanceScore) {
        super(partId, name, brand, performanceScore);
    }

    @Override
    public PartType type() {
        return PartType.FAN;
    }
}
