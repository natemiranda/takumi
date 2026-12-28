package com.takumi.engine;

import com.takumi.domain.Cpu;
import com.takumi.domain.Gpu;
import com.takumi.domain.Part;
import com.takumi.domain.Parts;

import java.util.List;
import java.util.Optional;

/**
 * Runs every compatibility rule over a build and rates its performance tier. It is stateless: it is
 * called after every add, swap or remove, in both guided and free mode, and the caller stores the
 * result on the build.
 */
public final class OptimizationEngine {

    private final List<CompatibilityRule> rules;
    private final BottleneckRule bottleneckRule = new BottleneckRule();

    public OptimizationEngine() {
        this(defaultRules());
    }

    public OptimizationEngine(List<CompatibilityRule> rules) {
        this.rules = List.copyOf(rules);
    }

    /** The seven rules, in the order their issues are reported. */
    public static List<CompatibilityRule> defaultRules() {
        return List.of(
                new SocketMatchRule(),
                new MemoryTypeRule(),
                new GpuClearanceRule(),
                new CoolerClearanceRule(),
                new PowerBudgetRule(),
                new BottleneckRule(),
                new FormFactorRule());
    }

    public List<BuildIssue> validate(List<Part> parts) {
        return rules.stream().flatMap(rule -> rule.check(parts).stream()).toList();
    }

    public boolean detectBottleneck(List<Part> parts) {
        return !bottleneckRule.check(parts).isEmpty();
    }

    /**
     * Tier from 0.4 x CPU score + 0.6 x GPU score, or from whichever of the two is present. Empty when
     * the build has neither.
     */
    public Optional<Tier> rateTier(List<Part> parts) {
        Cpu cpu = Parts.first(parts, Cpu.class);
        Gpu gpu = Parts.first(parts, Gpu.class);
        if (cpu == null && gpu == null) {
            return Optional.empty();
        }
        double score;
        if (cpu != null && gpu != null) {
            score = 0.4 * cpu.performanceScore() + 0.6 * gpu.performanceScore();
        } else {
            score = (cpu != null ? cpu : gpu).performanceScore();
        }
        return Optional.of(Tier.forScore(score));
    }
}
