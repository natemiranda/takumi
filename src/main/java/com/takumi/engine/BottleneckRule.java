package com.takumi.engine;

import com.takumi.domain.Cpu;
import com.takumi.domain.Gpu;
import com.takumi.domain.Part;
import com.takumi.domain.Parts;

import java.util.List;

/** Warns when the CPU and GPU performance scores are far enough apart that one holds the other back. */
public final class BottleneckRule implements CompatibilityRule {

    /** Score difference between CPU and GPU that counts as a bottleneck. A gap of exactly this much passes. */
    public static final int GAP = 35;

    @Override
    public List<BuildIssue> check(List<Part> parts) {
        Cpu cpu = Parts.first(parts, Cpu.class);
        Gpu gpu = Parts.first(parts, Gpu.class);
        if (cpu == null || gpu == null
                || Math.abs(cpu.performanceScore() - gpu.performanceScore()) <= GAP) {
            return List.of();
        }
        boolean cpuIsSlower = cpu.performanceScore() < gpu.performanceScore();
        Part slow = cpuIsSlower ? cpu : gpu;
        Part fast = cpuIsSlower ? gpu : cpu;
        return List.of(BuildIssue.of(IssueType.BOTTLENECK, Severity.WARNING, slow, fast,
                slow.name() + " will hold back " + fast.name()
                        + ". You'd pay for performance you can't use."));
    }
}
