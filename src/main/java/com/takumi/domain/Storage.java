package com.takumi.domain;

import java.util.UUID;

public final class Storage extends Part {

    private final String storageType;
    private final String interfaceName;
    private final int capacityGb;

    public Storage(UUID partId, String name, String brand, Integer performanceScore,
                   String storageType, String interfaceName, int capacityGb) {
        super(partId, name, brand, performanceScore);
        this.storageType = storageType;
        this.interfaceName = interfaceName;
        this.capacityGb = capacityGb;
    }

    @Override
    public PartType type() {
        return PartType.STORAGE;
    }

    public String storageType() {
        return storageType;
    }

    /** The connection standard, for example "PCIe 5.0 NVMe". Named interfaceName because interface is a Java keyword. */
    public String interfaceName() {
        return interfaceName;
    }

    public int capacityGb() {
        return capacityGb;
    }
}
