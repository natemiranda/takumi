package com.takumi.domain;

import java.util.UUID;

import java.util.List;

/** A PC case. Named PcCase because case is a Java keyword. */
public final class PcCase extends Part {

    private final int maxGpuLengthMm;
    private final int maxCoolerHeightMm;
    private final List<String> formFactors;

    public PcCase(UUID partId, String name, String brand, Integer performanceScore,
                  int maxGpuLengthMm, int maxCoolerHeightMm, List<String> formFactors) {
        super(partId, name, brand, performanceScore);
        this.maxGpuLengthMm = maxGpuLengthMm;
        this.maxCoolerHeightMm = maxCoolerHeightMm;
        this.formFactors = List.copyOf(formFactors);
    }

    @Override
    public PartType type() {
        return PartType.CASE;
    }

    public int maxGpuLengthMm() {
        return maxGpuLengthMm;
    }

    public int maxCoolerHeightMm() {
        return maxCoolerHeightMm;
    }

    /** Motherboard form factors this case accepts. */
    public List<String> formFactors() {
        return formFactors;
    }
}
