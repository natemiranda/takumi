package com.takumi.domain;

import java.util.UUID;

import java.util.List;

public final class Cooler extends Part {

    private final String coolerType;
    private final int heightMm;
    private final int radiatorMm;
    private final List<String> sockets;

    public Cooler(UUID partId, String name, String brand, Integer performanceScore,
                  String coolerType, int heightMm, int radiatorMm, List<String> sockets) {
        super(partId, name, brand, performanceScore);
        this.coolerType = coolerType;
        this.heightMm = heightMm;
        this.radiatorMm = radiatorMm;
        this.sockets = List.copyOf(sockets);
    }

    @Override
    public PartType type() {
        return PartType.COOLER;
    }

    public String coolerType() {
        return coolerType;
    }

    public int heightMm() {
        return heightMm;
    }

    public int radiatorMm() {
        return radiatorMm;
    }

    /** CPU sockets this cooler mounts on. */
    public List<String> sockets() {
        return sockets;
    }
}
