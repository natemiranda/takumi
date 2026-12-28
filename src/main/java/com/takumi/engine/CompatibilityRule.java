package com.takumi.engine;

import com.takumi.domain.Part;

import java.util.List;

/**
 * One compatibility check. To add a rule, implement this interface and register it with the
 * {@link OptimizationEngine}. A rule looks at the parts of a build and returns the issues it finds,
 * or an empty list when the build passes.
 */
public interface CompatibilityRule {

    List<BuildIssue> check(List<Part> parts);
}
