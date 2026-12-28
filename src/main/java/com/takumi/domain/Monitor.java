package com.takumi.domain;

import java.util.UUID;

/** Monitors. No spec fields yet: the compatibility rules do not use them. */
public final class Monitor extends Part {

    public Monitor(UUID partId, String name, String brand, Integer performanceScore) {
        super(partId, name, brand, performanceScore);
    }

    @Override
    public PartType type() {
        return PartType.MONITOR;
    }
}
