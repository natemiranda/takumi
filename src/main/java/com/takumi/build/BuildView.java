package com.takumi.build;

import com.takumi.domain.Part;
import com.takumi.domain.PartListing;
import com.takumi.domain.PartType;
import com.takumi.engine.BuildIssue;
import com.takumi.engine.Tier;
import com.takumi.flow.BuildStep;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * What the front end shows for a build: the parts with their live prices, every issue and piece of
 * advice, the tier, and the guided-flow state. It is computed from the build and the current catalog
 * each time, so it never goes stale.
 *
 * @param issues      compatibility issues first, then price and stock advice
 * @param tier        null until the build has a CPU or a GPU
 * @param totalPrice  sum of listing price x quantity over every part
 */
public record BuildView(UUID buildId, String name, BuildStatus status, BuildMode mode, BuildStep currentStep,
                        Instant updatedAt, List<Row> parts, List<BuildIssue> issues, BigDecimal totalPrice,
                        Tier tier, boolean hasBottleneck, Flow flow) {

    public record Row(UUID buildPartId, Part part, PartListing listing, int quantity, String slotLabel,
                      BigDecimal lineTotal) {
    }

    /**
     * Guided-flow state.
     *
     * @param availableCategories category slugs the user can browse now: the current step's in guided mode, all in free mode
     * @param requiredNow         category slugs the current step still requires
     * @param blockedReason       why the user cannot advance, or null when they can
     * @param nextStep            null on the last step
     */
    public record Flow(List<Step> steps, List<String> availableCategories, List<String> requiredNow,
                       boolean canAdvance, String blockedReason, BuildStep nextStep) {
    }

    public record Step(BuildStep step, String label, List<String> categories, boolean complete, boolean reachable) {
    }

    /** One line of the build list. */
    public record Summary(UUID buildId, String name, BuildStatus status, Instant updatedAt, int partCount,
                          BigDecimal totalPrice, Tier tier, boolean hasBottleneck, boolean blocking, BuildMode mode) {
    }

    /** One selectable part in a category, with what picking it would break. */
    public record Option(Part part, boolean selected, List<BuildIssue> conflicts) {
    }

    /** The parts of one category the user may pick. Guided mode hides parts that would block the build. */
    public record Options(PartType type, List<Option> options, int hiddenCount) {
    }
}
