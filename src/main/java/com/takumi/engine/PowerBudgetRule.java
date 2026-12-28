package com.takumi.engine;

import com.takumi.domain.Cpu;
import com.takumi.domain.Gpu;
import com.takumi.domain.Part;
import com.takumi.domain.Parts;
import com.takumi.domain.PowerSupply;

import java.util.List;

/**
 * The power supply must cover the CPU and GPU draw plus headroom. Falling short is BLOCKING. A supply
 * that covers the draw but is below the GPU's recommended wattage is a WARNING.
 */
public final class PowerBudgetRule implements CompatibilityRule {

    /** Watts reserved for the board, memory, drives and fans on top of CPU and GPU TDP. */
    public static final int HEADROOM_WATTS = 100;

    @Override
    public List<BuildIssue> check(List<Part> parts) {
        PowerSupply psu = Parts.first(parts, PowerSupply.class);
        Cpu cpu = Parts.first(parts, Cpu.class);
        Gpu gpu = Parts.first(parts, Gpu.class);
        if (psu == null || (cpu == null && gpu == null)) {
            return List.of();
        }

        int draw = (cpu != null ? cpu.tdpWatts() : 0) + (gpu != null ? gpu.tdpWatts() : 0) + HEADROOM_WATTS;
        Part culprit = gpu != null ? gpu : cpu;
        if (draw > psu.wattage()) {
            return List.of(BuildIssue.of(IssueType.POWER_SHORTFALL, Severity.BLOCKING, psu, culprit,
                    "This build needs about " + draw + "W, but " + psu.name() + " supplies " + psu.wattage() + "W."));
        }
        if (gpu != null && gpu.recommendedPsuWatts() > psu.wattage()) {
            return List.of(BuildIssue.of(IssueType.POWER_SHORTFALL, Severity.WARNING, psu, gpu,
                    gpu.name() + " recommends a " + gpu.recommendedPsuWatts() + "W power supply. "
                            + psu.name() + " is " + psu.wattage() + "W."));
        }
        return List.of();
    }
}
