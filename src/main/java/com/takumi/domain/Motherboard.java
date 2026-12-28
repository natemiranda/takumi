package com.takumi.domain;

import java.util.UUID;

public final class Motherboard extends Part {

    private final String socket;
    private final String chipset;
    private final String formFactor;
    private final String memoryType;
    private final int memorySlots;
    private final int m2Slots;

    public Motherboard(UUID partId, String name, String brand, Integer performanceScore,
                       String socket, String chipset, String formFactor, String memoryType,
                       int memorySlots, int m2Slots) {
        super(partId, name, brand, performanceScore);
        this.socket = socket;
        this.chipset = chipset;
        this.formFactor = formFactor;
        this.memoryType = memoryType;
        this.memorySlots = memorySlots;
        this.m2Slots = m2Slots;
    }

    @Override
    public PartType type() {
        return PartType.MOTHERBOARD;
    }

    public String socket() {
        return socket;
    }

    public String chipset() {
        return chipset;
    }

    public String formFactor() {
        return formFactor;
    }

    public String memoryType() {
        return memoryType;
    }

    public int memorySlots() {
        return memorySlots;
    }

    public int m2Slots() {
        return m2Slots;
    }
}
