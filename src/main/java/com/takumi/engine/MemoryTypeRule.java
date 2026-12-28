package com.takumi.engine;

import com.takumi.domain.Memory;
import com.takumi.domain.Motherboard;
import com.takumi.domain.Part;
import com.takumi.domain.Parts;

import java.util.List;

/** Memory type (DDR4, DDR5) must match what the motherboard takes. */
public final class MemoryTypeRule implements CompatibilityRule {

    @Override
    public List<BuildIssue> check(List<Part> parts) {
        Memory ram = Parts.first(parts, Memory.class);
        Motherboard mb = Parts.first(parts, Motherboard.class);
        if (ram == null || mb == null || ram.memoryType().equals(mb.memoryType())) {
            return List.of();
        }
        return List.of(BuildIssue.of(IssueType.MEMORY_MISMATCH, Severity.BLOCKING, ram, mb,
                ram.name() + " is " + ram.memoryType() + ", but " + mb.name()
                        + " only takes " + mb.memoryType() + "."));
    }
}
