package com.takumi.domain;

import java.util.UUID;

public final class Gpu extends Part {

    private final int vramGb;
    private final int lengthMm;
    private final int tdpWatts;
    private final int recommendedPsuWatts;

    public Gpu(UUID partId, String name, String brand, Integer performanceScore,
               int vramGb, int lengthMm, int tdpWatts, int recommendedPsuWatts) {
        super(partId, name, brand, performanceScore);
        this.vramGb = vramGb;
        this.lengthMm = lengthMm;
        this.tdpWatts = tdpWatts;
        this.recommendedPsuWatts = recommendedPsuWatts;
    }

    @Override
    public PartType type() {
        return PartType.GPU;
    }

    public int vramGb() {
        return vramGb;
    }

    public int lengthMm() {
        return lengthMm;
    }

    public int tdpWatts() {
        return tdpWatts;
    }

    public int recommendedPsuWatts() {
        return recommendedPsuWatts;
    }
}
