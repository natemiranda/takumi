package com.takumi.domain;

import java.util.UUID;

public final class Memory extends Part {

    private final String memoryType;
    private final int speedMhz;
    private final int capacityGb;
    private final int moduleCount;

    public Memory(UUID partId, String name, String brand, Integer performanceScore,
                  String memoryType, int speedMhz, int capacityGb, int moduleCount) {
        super(partId, name, brand, performanceScore);
        this.memoryType = memoryType;
        this.speedMhz = speedMhz;
        this.capacityGb = capacityGb;
        this.moduleCount = moduleCount;
    }

    @Override
    public PartType type() {
        return PartType.MEMORY;
    }

    public String memoryType() {
        return memoryType;
    }

    public int speedMhz() {
        return speedMhz;
    }

    public int capacityGb() {
        return capacityGb;
    }

    public int moduleCount() {
        return moduleCount;
    }
}
