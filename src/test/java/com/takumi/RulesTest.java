package com.takumi;

import com.takumi.domain.Part;
import com.takumi.engine.BottleneckRule;
import com.takumi.engine.BuildIssue;
import com.takumi.engine.CompatibilityRule;
import com.takumi.engine.CoolerClearanceRule;
import com.takumi.engine.FormFactorRule;
import com.takumi.engine.GpuClearanceRule;
import com.takumi.engine.IssueType;
import com.takumi.engine.MemoryTypeRule;
import com.takumi.engine.OptimizationEngine;
import com.takumi.engine.PowerBudgetRule;
import com.takumi.engine.Severity;
import com.takumi.engine.SocketMatchRule;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static com.takumi.Fixtures.board;
import static com.takumi.Fixtures.cooler;
import static com.takumi.Fixtures.cpu;
import static com.takumi.Fixtures.gpu;
import static com.takumi.Fixtures.pcCase;
import static com.takumi.Fixtures.psu;
import static com.takumi.Fixtures.ram;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** One group of tests per rule, using small hand-built parts so each boundary is explicit. */
public class RulesTest {

    // ----- SocketMatchRule -----

    @Test
    public void socketMismatchBetweenCpuAndBoardIsBlocking() {
        Part cpu = cpu("Ryzen", "AM5", 65, 50, false);
        Part mb = board("Z890", "LGA1851", "ATX", "DDR5");
        List<BuildIssue> issues = new SocketMatchRule().check(List.of(cpu, mb));
        assertEquals(1, issues.size());
        BuildIssue issue = issues.get(0);
        assertEquals(IssueType.SOCKET_MISMATCH, issue.type());
        assertEquals(Severity.BLOCKING, issue.severity());
        assertEquals(Fixtures.id("mb-Z890"), issue.part().partId());
        assertEquals(Fixtures.id("cpu-Ryzen"), issue.conflictingPart().partId());
        assertEquals("Ryzen uses socket AM5, but Z890 has socket LGA1851.", issue.message());
    }

    @Test
    public void matchingSocketsPass() {
        assertTrue(new SocketMatchRule().check(List.of(
                cpu("Ryzen", "AM5", 65, 50, false), board("B850", "AM5", "ATX", "DDR5"))).isEmpty());
    }

    @Test
    public void coolerThatDoesNotMountOnCpuSocketIsBlocking() {
        List<BuildIssue> issues = new SocketMatchRule().check(List.of(
                cpu("Ryzen", "AM5", 65, 50, false), cooler("Old", 150, "AM4", "LGA1700")));
        assertEquals(1, issues.size());
        assertEquals("Old doesn't mount on socket AM5, which Ryzen uses.", issues.get(0).message());
        assertEquals(Fixtures.id("cooler-Old"), issues.get(0).part().partId());
        assertEquals(Fixtures.id("cpu-Ryzen"), issues.get(0).conflictingPart().partId());
    }

    @Test
    public void coolerIsCheckedAgainstTheBoardWhenThereIsNoCpu() {
        List<BuildIssue> issues = new SocketMatchRule().check(List.of(
                board("B850", "AM5", "ATX", "DDR5"), cooler("Old", 150, "AM4")));
        assertEquals(1, issues.size());
        assertEquals("Old doesn't mount on socket AM5, which B850 uses.", issues.get(0).message());
    }

    @Test
    public void socketRuleDoesNothingWithoutTheParts() {
        assertTrue(new SocketMatchRule().check(List.of(cpu("Ryzen", "AM5", 65, 50, false))).isEmpty());
        assertTrue(new SocketMatchRule().check(List.of()).isEmpty());
    }

    // ----- MemoryTypeRule -----

    @Test
    public void memoryTypeMismatchIsBlocking() {
        List<BuildIssue> issues = new MemoryTypeRule().check(List.of(
                ram("Old RAM", "DDR4"), board("B850", "AM5", "ATX", "DDR5")));
        assertEquals(1, issues.size());
        assertEquals(IssueType.MEMORY_MISMATCH, issues.get(0).type());
        assertEquals(Severity.BLOCKING, issues.get(0).severity());
        assertEquals("Old RAM is DDR4, but B850 only takes DDR5.", issues.get(0).message());
        assertEquals(Fixtures.id("ram-Old RAM"), issues.get(0).part().partId());
        assertEquals(Fixtures.id("mb-B850"), issues.get(0).conflictingPart().partId());
    }

    @Test
    public void matchingMemoryTypePasses() {
        assertTrue(new MemoryTypeRule().check(List.of(
                ram("RAM", "DDR5"), board("B850", "AM5", "ATX", "DDR5"))).isEmpty());
    }

    // ----- GpuClearanceRule -----

    @Test
    public void gpuLongerThanCaseAllowsIsBlocking() {
        List<BuildIssue> issues = new GpuClearanceRule().check(List.of(
                gpu("Big", 341, 300, 750, 80), pcCase("Small", 340, 160, "ATX")));
        assertEquals(1, issues.size());
        assertEquals(IssueType.GPU_TOO_LONG, issues.get(0).type());
        assertEquals("Big is 341mm long, but Small fits GPUs up to 340mm.", issues.get(0).message());
    }

    @Test
    public void gpuExactlyAsLongAsTheLimitPasses() {
        assertTrue(new GpuClearanceRule().check(List.of(
                gpu("Fit", 340, 300, 750, 80), pcCase("Small", 340, 160, "ATX"))).isEmpty());
    }

    // ----- CoolerClearanceRule -----

    @Test
    public void coolerTallerThanCaseAllowsIsBlocking() {
        List<BuildIssue> issues = new CoolerClearanceRule().check(List.of(
                cooler("Tower", 165, "AM5"), pcCase("Slim", 300, 160, "ATX")));
        assertEquals(1, issues.size());
        assertEquals(IssueType.COOLER_TOO_TALL, issues.get(0).type());
        assertEquals("Tower is 165mm tall, but Slim fits coolers up to 160mm.", issues.get(0).message());
    }

    @Test
    public void coolerExactlyAtTheLimitPasses() {
        assertTrue(new CoolerClearanceRule().check(List.of(
                cooler("Tower", 160, "AM5"), pcCase("Slim", 300, 160, "ATX"))).isEmpty());
    }

    // ----- PowerBudgetRule -----

    @Test
    public void powerSupplyBelowTheDrawIsBlockingAndBlamesTheGpu() {
        // 65 + 150 + 100 headroom = 315 W needed.
        List<BuildIssue> issues = new PowerBudgetRule().check(List.of(
                cpu("C", "AM5", 65, 50, false), gpu("G", 250, 150, 300, 50), psu("Small", 314)));
        assertEquals(1, issues.size());
        assertEquals(Severity.BLOCKING, issues.get(0).severity());
        assertEquals("This build needs about 315W, but Small supplies 314W.", issues.get(0).message());
        assertEquals(Fixtures.id("psu-Small"), issues.get(0).part().partId());
        assertEquals(Fixtures.id("gpu-G"), issues.get(0).conflictingPart().partId());
    }

    @Test
    public void powerSupplyExactlyAtTheDrawPasses() {
        assertTrue(new PowerBudgetRule().check(List.of(
                cpu("C", "AM5", 65, 50, false), gpu("G", 250, 150, 300, 50), psu("Exact", 315))).isEmpty());
    }

    @Test
    public void supplyBelowTheGpuRecommendationIsOnlyAWarning() {
        List<BuildIssue> issues = new PowerBudgetRule().check(List.of(
                cpu("C", "AM5", 65, 50, false), gpu("G", 250, 150, 650, 50), psu("OK", 600)));
        assertEquals(1, issues.size());
        assertEquals(Severity.WARNING, issues.get(0).severity());
        assertEquals("G recommends a 650W power supply. OK is 600W.", issues.get(0).message());
    }

    @Test
    public void cpuAloneIsEnoughToCheckThePowerSupply() {
        List<BuildIssue> issues = new PowerBudgetRule().check(List.of(
                cpu("C", "AM5", 300, 50, false), psu("Tiny", 350)));
        assertEquals(1, issues.size());
        assertEquals(Fixtures.id("cpu-C"), issues.get(0).conflictingPart().partId());
    }

    @Test
    public void powerRuleNeedsAPowerSupplyAndACpuOrGpu() {
        assertTrue(new PowerBudgetRule().check(List.of(cpu("C", "AM5", 65, 50, false))).isEmpty());
        assertTrue(new PowerBudgetRule().check(List.of(psu("P", 500))).isEmpty());
    }

    // ----- BottleneckRule -----

    @Test
    public void gapOfExactlyThirtyFivePasses() {
        assertTrue(new BottleneckRule().check(List.of(
                cpu("C", "AM5", 65, 40, false), gpu("G", 250, 150, 500, 75))).isEmpty());
    }

    @Test
    public void gapOfThirtySixWarnsAndNamesTheSlowerCpu() {
        List<BuildIssue> issues = new BottleneckRule().check(List.of(
                cpu("C", "AM5", 65, 40, false), gpu("G", 250, 150, 500, 76)));
        assertEquals(1, issues.size());
        assertEquals(IssueType.BOTTLENECK, issues.get(0).type());
        assertEquals(Severity.WARNING, issues.get(0).severity());
        assertEquals(Fixtures.id("cpu-C"), issues.get(0).part().partId());
        assertEquals(Fixtures.id("gpu-G"), issues.get(0).conflictingPart().partId());
        assertEquals("C will hold back G. You'd pay for performance you can't use.", issues.get(0).message());
    }

    @Test
    public void slowerGpuIsNamedWhenTheGpuIsTheWeakerPart() {
        List<BuildIssue> issues = new BottleneckRule().check(List.of(
                cpu("C", "AM5", 65, 90, false), gpu("G", 250, 150, 500, 30)));
        assertEquals(Fixtures.id("gpu-G"), issues.get(0).part().partId());
        assertEquals(Fixtures.id("cpu-C"), issues.get(0).conflictingPart().partId());
    }

    // ----- FormFactorRule -----

    @Test
    public void boardFormFactorTheCaseDoesNotSupportIsBlocking() {
        List<BuildIssue> issues = new FormFactorRule().check(List.of(
                board("Big", "AM5", "ATX", "DDR5"), pcCase("Tiny", 300, 160, "Mini-ITX", "Micro-ATX")));
        assertEquals(1, issues.size());
        assertEquals(IssueType.FORM_FACTOR_MISMATCH, issues.get(0).type());
        assertEquals("Big is ATX, but Tiny supports Mini-ITX, Micro-ATX.", issues.get(0).message());
    }

    @Test
    public void supportedFormFactorPasses() {
        assertTrue(new FormFactorRule().check(List.of(
                board("Small", "AM5", "Micro-ATX", "DDR5"), pcCase("Tiny", 300, 160, "Mini-ITX", "Micro-ATX"))).isEmpty());
    }

    // ----- OptimizationEngine -----

    @Test
    public void defaultEngineHasSevenRulesAndReportsIssuesInRuleOrder() {
        assertEquals(7, OptimizationEngine.defaultRules().size());
        // Socket rule runs before the form-factor rule, so the socket issue comes first.
        List<BuildIssue> issues = new OptimizationEngine().validate(List.of(
                cpu("C", "AM5", 65, 50, false), board("B", "LGA1851", "ATX", "DDR5"),
                pcCase("Tiny", 300, 160, "Mini-ITX")));
        assertEquals(IssueType.SOCKET_MISMATCH, issues.get(0).type());
        assertEquals(IssueType.FORM_FACTOR_MISMATCH, issues.get(1).type());
    }

    @Test
    public void aNewRuleCanBeAddedByImplementingTheInterface() {
        CompatibilityRule alwaysComplains = parts -> List.of(
                BuildIssue.of(IssueType.BOTTLENECK, Severity.INFO, parts.get(0), null, "custom"));
        List<CompatibilityRule> rules = new ArrayList<>(OptimizationEngine.defaultRules());
        rules.add(alwaysComplains);
        List<BuildIssue> issues = new OptimizationEngine(rules).validate(List.of(cpu("C", "AM5", 65, 50, false)));
        assertEquals(1, issues.size());
        assertEquals("custom", issues.get(0).message());
        assertNull(issues.get(0).conflictingPart());
    }

    @Test
    public void emptyBuildHasNoIssues() {
        assertTrue(new OptimizationEngine().validate(List.of()).isEmpty());
    }
}
