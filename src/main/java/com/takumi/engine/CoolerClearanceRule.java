package com.takumi.engine;

import com.takumi.domain.Cooler;
import com.takumi.domain.Part;
import com.takumi.domain.Parts;
import com.takumi.domain.PcCase;

import java.util.List;

/** The CPU cooler must be no taller than the case allows. */
public final class CoolerClearanceRule implements CompatibilityRule {

    @Override
    public List<BuildIssue> check(List<Part> parts) {
        Cooler cooler = Parts.first(parts, Cooler.class);
        PcCase pcCase = Parts.first(parts, PcCase.class);
        if (cooler == null || pcCase == null || cooler.heightMm() <= pcCase.maxCoolerHeightMm()) {
            return List.of();
        }
        return List.of(BuildIssue.of(IssueType.COOLER_TOO_TALL, Severity.BLOCKING, cooler, pcCase,
                cooler.name() + " is " + cooler.heightMm() + "mm tall, but " + pcCase.name()
                        + " fits coolers up to " + pcCase.maxCoolerHeightMm() + "mm."));
    }
}
