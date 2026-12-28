package com.takumi;

import com.takumi.domain.Part;
import com.takumi.domain.PartType;
import com.takumi.engine.BuildIssue;
import com.takumi.engine.IssueType;
import com.takumi.engine.OptimizationEngine;
import com.takumi.engine.Severity;
import com.takumi.engine.Tier;
import com.takumi.flow.BuildStep;
import com.takumi.flow.GuidedFlow;
import org.junit.Test;

import java.util.List;

import static com.takumi.Fixtures.board;
import static com.takumi.Fixtures.cpu;
import static com.takumi.Fixtures.gpu;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class TierAndFlowTest {

    private final OptimizationEngine engine = new OptimizationEngine();
    private final GuidedFlow flow = new GuidedFlow();

    // ----- Tier -----

    @Test
    public void tierBoundariesMoveUpAtTheLimit() {
        assertEquals(Tier.ENTRY_LEVEL, Tier.forScore(0));
        assertEquals(Tier.ENTRY_LEVEL, Tier.forScore(44.9));
        assertEquals(Tier.MID_RANGE, Tier.forScore(45));
        assertEquals(Tier.MID_RANGE, Tier.forScore(69.9));
        assertEquals(Tier.HIGH_END, Tier.forScore(70));
        assertEquals(Tier.HIGH_END, Tier.forScore(84.9));
        assertEquals(Tier.ENTHUSIAST, Tier.forScore(85));
        assertEquals(Tier.ENTHUSIAST, Tier.forScore(100));
    }

    @Test
    public void tierWeighsTheGpuMoreThanTheCpu() {
        // The same two scores land on different tiers depending on which part has which:
        // 0.4 x 100 + 0.6 x 40 = 64 (MID_RANGE), but 0.4 x 40 + 0.6 x 100 = 76 (HIGH_END).
        assertEquals(Tier.MID_RANGE, engine.rateTier(List.of(
                cpu("C", "AM5", 65, 100, false), gpu("G", 250, 150, 500, 40))).orElseThrow());
        assertEquals(Tier.HIGH_END, engine.rateTier(List.of(
                cpu("C", "AM5", 65, 40, false), gpu("G", 250, 150, 500, 100))).orElseThrow());
    }

    @Test
    public void tierUsesWhicheverOfCpuOrGpuIsPresent() {
        assertEquals(Tier.HIGH_END, engine.rateTier(List.of(cpu("C", "AM5", 65, 72, false))).orElseThrow());
        assertEquals(Tier.ENTRY_LEVEL, engine.rateTier(List.of(gpu("G", 250, 150, 500, 20))).orElseThrow());
    }

    @Test
    public void tierIsEmptyWithoutCpuAndGpu() {
        assertTrue(engine.rateTier(List.of()).isEmpty());
        assertTrue(engine.rateTier(List.of(board("B", "AM5", "ATX", "DDR5"))).isEmpty());
    }

    @Test
    public void bottleneckFlagFollowsTheBottleneckRule() {
        assertTrue(engine.detectBottleneck(List.of(
                cpu("C", "AM5", 65, 20, false), gpu("G", 250, 150, 500, 90))));
        assertFalse(engine.detectBottleneck(List.of(
                cpu("C", "AM5", 65, 60, false), gpu("G", 250, 150, 500, 70))));
    }

    // ----- GuidedFlow -----

    @Test
    public void emptyBuildStartsAtTheCpuStep() {
        assertEquals(BuildStep.CPU, flow.firstIncomplete(List.of()));
        assertEquals(List.of(PartType.CPU), flow.missing(BuildStep.CPU, List.of()));
    }

    @Test
    public void reviewStepNeedsNothing() {
        assertTrue(flow.missing(BuildStep.REVIEW, List.of()).isEmpty());
    }

    @Test
    public void cpuWithIntegratedGraphicsMakesTheGpuOptional() {
        List<Part> withIgpu = List.of(cpu("C", "AM5", 65, 50, true));
        List<Part> withoutIgpu = List.of(cpu("C", "AM5", 65, 50, false));
        assertTrue(flow.missing(BuildStep.GPU, withIgpu).isEmpty());
        assertEquals(List.of(PartType.GPU), flow.missing(BuildStep.GPU, withoutIgpu));
    }

    @Test
    public void cannotAdvanceWhileAPartIsMissing() {
        GuidedFlow.Advance advance = flow.canAdvance(BuildStep.MEMORY_STORAGE, List.of(), List.of());
        assertFalse(advance.ok());
        assertEquals("Choose Memory and Storage to continue.", advance.reason());
    }

    @Test
    public void cannotAdvanceWithABlockingIssue() {
        List<Part> parts = List.of(cpu("C", "AM5", 65, 50, false));
        BuildIssue blocking = BuildIssue.of(IssueType.SOCKET_MISMATCH, Severity.BLOCKING, parts.get(0), null, "x");
        GuidedFlow.Advance advance = flow.canAdvance(BuildStep.CPU, parts, List.of(blocking));
        assertFalse(advance.ok());
        assertEquals("Fix the blocking issue in your build to continue.", advance.reason());
    }

    @Test
    public void warningsDoNotStopTheUser() {
        List<Part> parts = List.of(cpu("C", "AM5", 65, 50, false));
        BuildIssue warning = BuildIssue.of(IssueType.BOTTLENECK, Severity.WARNING, parts.get(0), null, "x");
        GuidedFlow.Advance advance = flow.canAdvance(BuildStep.CPU, parts, List.of(warning));
        assertTrue(advance.ok());
        assertNull(advance.reason());
    }
}
