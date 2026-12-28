package com.takumi.domain;

import java.util.UUID;

public final class Cpu extends Part {

    private final String socket;
    private final int cores;
    private final int threads;
    private final int tdpWatts;
    private final boolean hasIgpu;

    public Cpu(UUID partId, String name, String brand, Integer performanceScore,
               String socket, int cores, int threads, int tdpWatts, boolean hasIgpu) {
        super(partId, name, brand, performanceScore);
        this.socket = socket;
        this.cores = cores;
        this.threads = threads;
        this.tdpWatts = tdpWatts;
        this.hasIgpu = hasIgpu;
    }

    @Override
    public PartType type() {
        return PartType.CPU;
    }

    public String socket() {
        return socket;
    }

    public int cores() {
        return cores;
    }

    public int threads() {
        return threads;
    }

    public int tdpWatts() {
        return tdpWatts;
    }

    /** A CPU with integrated graphics makes the GPU step optional in guided mode. */
    public boolean hasIgpu() {
        return hasIgpu;
    }
}
