package com.takumi.build;

import com.takumi.engine.BuildIssue;
import com.takumi.engine.Tier;
import com.takumi.flow.BuildStep;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A user's build. It owns its parts and its engine issues: they only exist inside the build, and
 * deleting the build deletes both. The total, tier, bottleneck flag and issues are a snapshot written
 * by {@link BuildService} after every change. Views recompute them from live prices.
 */
public final class Build {

    private final UUID buildId;
    private final UUID userId;
    private String name;
    private BuildStatus status;
    private BuildMode mode;
    private BuildStep currentStep;
    private Instant updatedAt;
    private final List<BuildPart> parts = new ArrayList<>();

    private BigDecimal totalPrice = BigDecimal.ZERO;
    private Tier tier;
    private boolean hasBottleneck;
    private List<BuildIssue> issues = List.of();

    public Build(UUID buildId, UUID userId, String name, BuildStatus status, BuildMode mode, BuildStep currentStep,
                 Instant updatedAt) {
        this.buildId = buildId;
        this.userId = userId;
        this.name = name;
        this.status = status;
        this.mode = mode;
        this.currentStep = currentStep;
        this.updatedAt = updatedAt;
    }

    public UUID buildId() {
        return buildId;
    }

    public UUID userId() {
        return userId;
    }

    public String name() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public BuildStatus status() {
        return status;
    }

    public void setStatus(BuildStatus status) {
        this.status = status;
    }

    public BuildMode mode() {
        return mode;
    }

    public void setMode(BuildMode mode) {
        this.mode = mode;
    }

    public BuildStep currentStep() {
        return currentStep;
    }

    public void setCurrentStep(BuildStep currentStep) {
        this.currentStep = currentStep;
    }

    public Instant updatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }

    /** The parts in the order they were added. */
    public List<BuildPart> parts() {
        return parts;
    }

    public BigDecimal totalPrice() {
        return totalPrice;
    }

    public Tier tier() {
        return tier;
    }

    public boolean hasBottleneck() {
        return hasBottleneck;
    }

    /** The compatibility issues found the last time the build changed. */
    public List<BuildIssue> issues() {
        return issues;
    }

    void setSnapshot(BigDecimal totalPrice, Tier tier, boolean hasBottleneck, List<BuildIssue> issues) {
        this.totalPrice = totalPrice;
        this.tier = tier;
        this.hasBottleneck = hasBottleneck;
        this.issues = List.copyOf(issues);
    }

    /** A deep copy, so a repository can hand out objects that do not alias its stored state. */
    public Build copy() {
        return copy(userId);
    }

    /** A copy with a different owner. */
    public Build copy(UUID newOwner) {
        Build c = new Build(buildId, newOwner, name, status, mode, currentStep, updatedAt);
        parts.forEach(p -> c.parts.add(p.copy()));
        c.totalPrice = totalPrice;
        c.tier = tier;
        c.hasBottleneck = hasBottleneck;
        c.issues = issues;
        return c;
    }

    /** Used by repositories that rebuild a Build from stored rows. */
    public void restoreSnapshot(BigDecimal totalPrice, Tier tier, boolean hasBottleneck, List<BuildIssue> issues) {
        setSnapshot(totalPrice, tier, hasBottleneck, issues);
    }
}
