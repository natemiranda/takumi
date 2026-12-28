package com.takumi.engine;

import com.takumi.domain.Gpu;
import com.takumi.domain.Part;
import com.takumi.domain.Parts;
import com.takumi.domain.PcCase;

import java.util.List;

/** The graphics card must be no longer than the case allows. */
public final class GpuClearanceRule implements CompatibilityRule {

    @Override
    public List<BuildIssue> check(List<Part> parts) {
        Gpu gpu = Parts.first(parts, Gpu.class);
        PcCase pcCase = Parts.first(parts, PcCase.class);
        if (gpu == null || pcCase == null || gpu.lengthMm() <= pcCase.maxGpuLengthMm()) {
            return List.of();
        }
        return List.of(BuildIssue.of(IssueType.GPU_TOO_LONG, Severity.BLOCKING, gpu, pcCase,
                gpu.name() + " is " + gpu.lengthMm() + "mm long, but " + pcCase.name()
                        + " fits GPUs up to " + pcCase.maxGpuLengthMm() + "mm."));
    }
}
