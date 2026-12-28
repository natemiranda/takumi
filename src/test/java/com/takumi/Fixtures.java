package com.takumi;

import com.takumi.domain.Cooler;
import com.takumi.domain.Cpu;
import com.takumi.domain.Gpu;
import com.takumi.domain.Memory;
import com.takumi.domain.Motherboard;
import com.takumi.domain.PcCase;
import com.takumi.domain.PowerSupply;

import java.util.List;
import java.util.UUID;

/** Small hand-built parts for the rule tests. Only the fields a rule reads are meaningful. */
public final class Fixtures {

    private Fixtures() {
    }

    /** A stable id for a fixture, derived from its label. */
    public static UUID id(String label) {
        return UUID.nameUUIDFromBytes(label.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    public static Cpu cpu(String name, String socket, int tdpWatts, int score, boolean hasIgpu) {
        return new Cpu(id("cpu-" + name), name, "Test", score, socket, 8, 16, tdpWatts, hasIgpu);
    }

    public static Motherboard board(String name, String socket, String formFactor, String memoryType) {
        return new Motherboard(id("mb-" + name), name, "Test", null, socket, "X", formFactor, memoryType, 4, 2);
    }

    public static Memory ram(String name, String memoryType) {
        return new Memory(id("ram-" + name), name, "Test", null, memoryType, 6000, 32, 2);
    }

    public static Gpu gpu(String name, int lengthMm, int tdpWatts, int recommendedPsuWatts, int score) {
        return new Gpu(id("gpu-" + name), name, "Test", score, 12, lengthMm, tdpWatts, recommendedPsuWatts);
    }

    public static PowerSupply psu(String name, int wattage) {
        return new PowerSupply(id("psu-" + name), name, "Test", null, wattage, "80+ Gold", "ATX", true);
    }

    public static PcCase pcCase(String name, int maxGpuLengthMm, int maxCoolerHeightMm, String... formFactors) {
        return new PcCase(id("case-" + name), name, "Test", null, maxGpuLengthMm, maxCoolerHeightMm, List.of(formFactors));
    }

    public static Cooler cooler(String name, int heightMm, String... sockets) {
        return new Cooler(id("cooler-" + name), name, "Test", null, "Air", heightMm, 0, List.of(sockets));
    }
}
