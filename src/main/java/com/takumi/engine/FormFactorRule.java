package com.takumi.engine;

import com.takumi.domain.Motherboard;
import com.takumi.domain.Part;
import com.takumi.domain.Parts;
import com.takumi.domain.PcCase;

import java.util.List;

/**
 * The motherboard form factor (ATX, Micro-ATX, Mini-ITX) must be one the case supports.
 *
 * <p>PROPOSED: this is the seventh rule. The back end deck shows six, so the class diagram needs
 * updating if the group keeps it.
 */
public final class FormFactorRule implements CompatibilityRule {

    @Override
    public List<BuildIssue> check(List<Part> parts) {
        Motherboard mb = Parts.first(parts, Motherboard.class);
        PcCase pcCase = Parts.first(parts, PcCase.class);
        if (mb == null || pcCase == null || pcCase.formFactors().contains(mb.formFactor())) {
            return List.of();
        }
        return List.of(BuildIssue.of(IssueType.FORM_FACTOR_MISMATCH, Severity.BLOCKING, mb, pcCase,
                mb.name() + " is " + mb.formFactor() + ", but " + pcCase.name()
                        + " supports " + String.join(", ", pcCase.formFactors()) + "."));
    }
}
