package com.takumi.flow;

import com.takumi.domain.Cpu;
import com.takumi.domain.Part;
import com.takumi.domain.PartType;
import com.takumi.domain.Parts;
import com.takumi.engine.BuildIssue;
import com.takumi.engine.Severity;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Rules for the guided (beginner) build: which parts each step still needs and whether the user may
 * move on. Free mode has no steps. The validation engine runs in both modes.
 */
public final class GuidedFlow {

    /** Whether the user may advance, and if not, why. */
    public record Advance(boolean ok, String reason) {
    }

    /** Part types a step requires. A CPU with integrated graphics makes the GPU optional. */
    public List<PartType> required(BuildStep step, List<Part> parts) {
        Cpu cpu = Parts.first(parts, Cpu.class);
        return step.required().stream()
                .filter(type -> !(type == PartType.GPU && cpu != null && cpu.hasIgpu()))
                .toList();
    }

    /** Required part types the build does not have yet. */
    public List<PartType> missing(BuildStep step, List<Part> parts) {
        return required(step, parts).stream().filter(type -> !Parts.has(parts, type)).toList();
    }

    /** The first step that still needs a part, or REVIEW when every step is complete. */
    public BuildStep firstIncomplete(List<Part> parts) {
        return Arrays.stream(BuildStep.values())
                .filter(step -> step != BuildStep.REVIEW)
                .filter(step -> !missing(step, parts).isEmpty())
                .findFirst()
                .orElse(BuildStep.REVIEW);
    }

    public Advance canAdvance(BuildStep step, List<Part> parts, List<BuildIssue> issues) {
        List<PartType> need = missing(step, parts);
        if (!need.isEmpty()) {
            String slots = need.stream().map(PartType::slotLabel).collect(Collectors.joining(" and "));
            return new Advance(false, "Choose " + slots + " to continue.");
        }
        if (issues.stream().anyMatch(issue -> issue.severity() == Severity.BLOCKING)) {
            return new Advance(false, "Fix the blocking issue in your build to continue.");
        }
        return new Advance(true, null);
    }
}
