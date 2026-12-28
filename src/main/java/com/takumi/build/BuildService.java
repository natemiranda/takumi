package com.takumi.build;

import com.takumi.catalog.Catalog;
import com.takumi.domain.Part;
import com.takumi.domain.PartListing;
import com.takumi.domain.PartType;
import com.takumi.domain.User;
import com.takumi.engine.BuildIssue;
import com.takumi.engine.IssueType;
import com.takumi.engine.OptimizationEngine;
import com.takumi.engine.Severity;
import com.takumi.engine.Suggestion;
import com.takumi.engine.Tier;
import com.takumi.flow.BuildStep;
import com.takumi.flow.GuidedFlow;
import com.takumi.repo.BuildRepository;
import com.takumi.repo.UserRepository;
import com.takumi.service.ServiceException;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Creating and editing builds. Every change runs the {@link OptimizationEngine}, stores the new total,
 * tier, bottleneck flag and issues on the build, and returns a fresh {@link BuildView}. Each method takes
 * the id of the user making the request and only works on that user's builds.
 */
public final class BuildService {

    private static final String DEFAULT_NAME = "Untitled build";
    private static final BigDecimal BETTER_PRICE_MIN_SAVING = new BigDecimal("5");
    private static final BigDecimal BETTER_VALUE_MIN_SAVING = new BigDecimal("20");

    private final Catalog catalog;
    private final BuildRepository builds;
    private final UserRepository users;
    private final OptimizationEngine engine;
    private final GuidedFlow flow;
    private final Clock clock;

    public BuildService(Catalog catalog, BuildRepository builds, UserRepository users, OptimizationEngine engine,
                        GuidedFlow flow, Clock clock) {
        this.catalog = catalog;
        this.builds = builds;
        this.users = users;
        this.engine = engine;
        this.flow = flow;
        this.clock = clock;
    }

    // ----- Reading -----

    public BuildView getBuild(UUID userId, UUID buildId) {
        return view(requireOwned(userId, buildId));
    }

    /** The user's builds, most recently changed first. */
    public List<BuildView.Summary> listBuilds(UUID userId) {
        return builds.findByUser(userId).stream()
                .sorted(Comparator.comparing(Build::updatedAt).reversed())
                .map(b -> {
                    BuildView v = view(b);
                    return new BuildView.Summary(v.buildId(), v.name(), v.status(), v.updatedAt(), v.parts().size(),
                            v.totalPrice(), v.tier(), v.hasBottleneck(),
                            v.issues().stream().anyMatch(i -> i.severity() == Severity.BLOCKING), v.mode());
                })
                .toList();
    }

    /**
     * The parts of one category with what each would break if added. In guided mode, parts that would add a
     * BLOCKING issue are hidden (unless already chosen) and counted in {@code hiddenCount}.
     */
    public BuildView.Options options(UUID userId, UUID buildId, PartType type) {
        Build b = requireOwned(userId, buildId);
        Set<UUID> chosen = new HashSet<>();
        b.parts().forEach(bp -> chosen.add(bp.partId()));
        List<BuildView.Option> rows = catalog.parts(type).stream()
                .map(p -> new BuildView.Option(p, chosen.contains(p.partId()), conflictsFor(b, p)))
                .toList();
        boolean guided = b.mode() == BuildMode.GUIDED;
        List<BuildView.Option> shown = guided ? rows.stream().filter(r -> !isBlocked(r)).toList() : rows;
        return new BuildView.Options(type, shown, rows.size() - shown.size());
    }

    /** Up to three cheaper parts in the same category that would not block the build, priciest first. */
    public List<Part> suggestCheaper(UUID userId, UUID buildId, UUID partId) {
        Build b = requireOwned(userId, buildId);
        Part part = requirePart(partId);
        BigDecimal current = catalog.bestListing(part).price();
        return catalog.parts(part.type()).stream()
                .filter(p -> catalog.bestListing(p).price().compareTo(current) < 0)
                .filter(p -> conflictsFor(b, p).stream().noneMatch(i -> i.severity() == Severity.BLOCKING))
                .sorted(Comparator.comparing((Part p) -> catalog.bestListing(p).price()).reversed())
                .limit(3)
                .toList();
    }

    // ----- Changing -----

    /** A new empty build. Without a mode, experienced users start in FREE mode and everyone else in GUIDED. */
    public BuildView createBuild(UUID userId, BuildMode mode) {
        User user = requireUser(userId);
        BuildMode use = mode != null ? mode
                : "EXPERIENCED".equals(user.experienceLevel()) ? BuildMode.FREE : BuildMode.GUIDED;
        Build b = new Build(UUID.randomUUID(), userId, DEFAULT_NAME, BuildStatus.DRAFT, use, BuildStep.CPU,
                clock.instant());
        return commit(b);
    }

    /** Renames the build and/or changes its mode. A null argument leaves that field alone. */
    public BuildView updateBuild(UUID userId, UUID buildId, String name, BuildMode mode) {
        Build b = requireOwned(userId, buildId);
        if (name != null) {
            String trimmed = name.trim();
            b.setName(trimmed.isEmpty() ? DEFAULT_NAME : trimmed);
        }
        if (mode != null) {
            b.setMode(mode);
            if (mode == BuildMode.GUIDED) {
                b.setCurrentStep(flow.firstIncomplete(partsOf(b)));
            }
        }
        return commit(b);
    }

    /** Moves to another step. In guided mode every step being left must be complete and free of BLOCKING issues. */
    public BuildView setStep(UUID userId, UUID buildId, BuildStep step) {
        Build b = requireOwned(userId, buildId);
        int from = b.currentStep().ordinal();
        int to = step.ordinal();
        if (b.mode() == BuildMode.GUIDED && to > from) {
            List<Part> parts = partsOf(b);
            List<BuildIssue> issues = engine.validate(parts);
            for (int i = from; i < to; i++) {
                GuidedFlow.Advance advance = flow.canAdvance(BuildStep.values()[i], parts, issues);
                if (!advance.ok()) {
                    throw new ServiceException(409, "STEP_LOCKED", advance.reason());
                }
            }
        }
        b.setCurrentStep(step);
        return commit(b);
    }

    /**
     * Adds a part. A single-slot part replaces the build's current one of that type. A multi-slot part
     * (storage, fans, monitors) is added, or its quantity goes up if the build already has it. The listing
     * defaults to the part's best one.
     */
    public BuildView addPart(UUID userId, UUID buildId, UUID partId, UUID listingId, Integer quantity) {
        Build b = requireOwned(userId, buildId);
        Part part = requirePart(partId);
        PartListing listing = listingId == null ? null : catalog.listing(listingId);
        if (listing != null && !listing.partId().equals(partId)) {
            // The prototype accepts a listing that belongs to another part. A listing must belong to its part.
            throw new ServiceException(404, "NOT_FOUND", "That listing is not available for this part.");
        }
        if (listing == null) {
            listing = catalog.bestListing(part);
        }
        int qty = quantity == null || quantity < 1 ? 1 : quantity;

        if (part.type().multi()) {
            BuildPart existing = b.parts().stream().filter(bp -> bp.partId().equals(partId)).findFirst().orElse(null);
            if (existing != null) {
                existing.setQuantity(existing.quantity() + qty);
                return commit(b);
            }
        } else {
            b.parts().removeIf(bp -> catalog.part(bp.partId()).type() == part.type());
        }
        b.parts().add(new BuildPart(UUID.randomUUID(), partId, listing.listingId(), qty, part.type().slotLabel()));
        relabel(b, part.type());
        return commit(b);
    }

    /** Switches a build part to another retailer's listing of the same part. */
    public BuildView setListing(UUID userId, UUID buildId, UUID buildPartId, UUID listingId) {
        Build b = requireOwned(userId, buildId);
        BuildPart bp = findPart(b, buildPartId);
        PartListing listing = listingId == null ? null : catalog.listing(listingId);
        if (bp == null || listing == null || !listing.partId().equals(bp.partId())) {
            throw new ServiceException(404, "NOT_FOUND", "That listing is not available for this part.");
        }
        bp.setListingId(listingId);
        return commit(b);
    }

    /** Removes a build part. Removing one that is already gone changes nothing. */
    public BuildView removePart(UUID userId, UUID buildId, UUID buildPartId) {
        Build b = requireOwned(userId, buildId);
        BuildPart bp = findPart(b, buildPartId);
        if (bp == null) {
            return view(b);
        }
        PartType type = catalog.part(bp.partId()).type();
        b.parts().remove(bp);
        relabel(b, type);
        return commit(b);
    }

    /** Marks a draft as saved. Needs an account. */
    public BuildView saveBuild(UUID userId, UUID buildId) {
        requireAccount(requireUser(userId));
        Build b = requireOwned(userId, buildId);
        if (b.status() == BuildStatus.DRAFT) {
            b.setStatus(BuildStatus.SAVED);
        }
        return commit(b);
    }

    /** Marks the build as published to the showcase. Only the showcase service calls this. */
    public Build markPublished(UUID userId, UUID buildId) {
        Build b = requireOwned(userId, buildId);
        b.setStatus(BuildStatus.PUBLISHED);
        commit(b);
        return b;
    }

    /** The build as the user would see it, without checking who owns it. For showcase posts, which anyone can read. */
    public BuildView viewOf(Build build) {
        return view(build);
    }

    public void deleteBuild(UUID userId, UUID buildId) {
        requireOwned(userId, buildId);
        builds.delete(buildId);
    }

    // ----- Shared with the cart -----

    /** The build if it exists and belongs to the user. Throws 404 or 403 otherwise. */
    public Build requireOwned(UUID userId, UUID buildId) {
        Build b = builds.find(buildId)
                .orElseThrow(() -> new ServiceException(404, "NOT_FOUND", "That build no longer exists."));
        if (!b.userId().equals(userId)) {
            throw new ServiceException(403, "FORBIDDEN", "That build belongs to someone else.");
        }
        return b;
    }

    /** The listing a build part uses. Falls back to the part's best listing if the stored one is gone. */
    public PartListing listingFor(BuildPart bp) {
        PartListing listing = catalog.listing(bp.listingId());
        return listing != null ? listing : catalog.bestListing(catalog.part(bp.partId()));
    }

    // ----- Internals -----

    private User requireUser(UUID userId) {
        return users.find(userId)
                .orElseThrow(() -> new ServiceException(404, "NOT_FOUND", "That user does not exist."));
    }

    static void requireAccount(User user) {
        if (user.isGuest()) {
            throw new ServiceException(401, "SIGN_IN_REQUIRED", "Sign in to do that.");
        }
    }

    private Part requirePart(UUID partId) {
        Part part = partId == null ? null : catalog.part(partId);
        if (part == null) {
            throw new ServiceException(404, "NOT_FOUND", "That part does not exist.");
        }
        return part;
    }

    private static BuildPart findPart(Build b, UUID buildPartId) {
        return b.parts().stream().filter(bp -> bp.buildPartId().equals(buildPartId)).findFirst().orElse(null);
    }

    private List<Part> partsOf(Build b) {
        return b.parts().stream().map(bp -> catalog.part(bp.partId())).toList();
    }

    /** Numbers repeated slots ("Storage 1", "Storage 2"). A lone slot stays "Storage". */
    private void relabel(Build b, PartType type) {
        if (!type.multi()) {
            return;
        }
        List<BuildPart> rows = b.parts().stream().filter(bp -> catalog.part(bp.partId()).type() == type).toList();
        for (int i = 0; i < rows.size(); i++) {
            rows.get(i).setSlotLabel(rows.size() > 1 ? type.slotLabel() + " " + (i + 1) : type.slotLabel());
        }
    }

    /** Stamps the build, refreshes its stored snapshot, saves it and returns the view. */
    private BuildView commit(Build b) {
        b.setUpdatedAt(clock.instant());
        List<Part> parts = partsOf(b);
        BigDecimal total = b.parts().stream()
                .map(bp -> listingFor(bp).price().multiply(BigDecimal.valueOf(bp.quantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        b.setSnapshot(total, engine.rateTier(parts).orElse(null), engine.detectBottleneck(parts),
                engine.validate(parts));
        builds.save(b);
        return view(b);
    }

    /** Issues a candidate part would add to the build, compared with the build as it stands. */
    private List<BuildIssue> conflictsFor(Build b, Part candidate) {
        List<Part> others = new ArrayList<>(partsOf(b).stream()
                .filter(p -> candidate.type().multi() || p.type() != candidate.type()).toList());
        Set<String> before = new HashSet<>();
        engine.validate(others).forEach(i -> before.add(i.type() + ":" + i.part().partId()));
        List<Part> withCandidate = new ArrayList<>(others);
        withCandidate.add(candidate);
        return engine.validate(withCandidate).stream()
                .filter(i -> !before.contains(i.type() + ":" + i.part().partId()))
                .filter(i -> i.part().partId().equals(candidate.partId())
                        || (i.conflictingPart() != null && i.conflictingPart().partId().equals(candidate.partId())))
                .toList();
    }

    private static boolean isBlocked(BuildView.Option option) {
        return !option.selected() && option.conflicts().stream().anyMatch(i -> i.severity() == Severity.BLOCKING);
    }

    private BuildView view(Build b) {
        List<Part> parts = partsOf(b);
        Tier tier = engine.rateTier(parts).orElse(null);
        boolean bottleneck = engine.detectBottleneck(parts);

        List<BuildView.Row> rows = b.parts().stream().map(bp -> {
            Part part = catalog.part(bp.partId());
            PartListing listing = listingFor(bp);
            return new BuildView.Row(bp.buildPartId(), part, listing, bp.quantity(), bp.slotLabel(),
                    listing.price().multiply(BigDecimal.valueOf(bp.quantity())));
        }).toList();

        List<BuildIssue> issues = new ArrayList<>(engine.validate(parts));
        issues.addAll(listingChecks(b, rows));

        BuildStep current = b.currentStep();
        GuidedFlow.Advance advance = flow.canAdvance(current, parts, issues);
        int currentIndex = current.ordinal();
        int firstIncompleteIndex = flow.firstIncomplete(parts).ordinal();
        List<BuildView.Step> steps = Arrays.stream(BuildStep.values())
                .map(s -> new BuildView.Step(s, s.label(), slugs(s.categories()),
                        s != BuildStep.REVIEW && flow.missing(s, parts).isEmpty(),
                        s.ordinal() <= currentIndex || s.ordinal() <= firstIncompleteIndex))
                .toList();
        List<String> available = b.mode() == BuildMode.GUIDED
                ? slugs(current.categories())
                : slugs(Arrays.asList(PartType.values()));
        BuildStep next = currentIndex < BuildStep.values().length - 1 ? BuildStep.values()[currentIndex + 1] : null;
        BuildView.Flow flowView = new BuildView.Flow(steps, available, slugs(flow.required(current, parts)),
                advance.ok(), advance.reason(), next);

        BigDecimal total = rows.stream().map(BuildView.Row::lineTotal).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new BuildView(b.buildId(), b.name(), b.status(), b.mode(), current, b.updatedAt(), rows, issues, total,
                tier, bottleneck, flowView);
    }

    private static List<String> slugs(List<PartType> types) {
        return types.stream().map(PartType::slug).toList();
    }

    /** Price and stock advice for each part: out of stock, a cheaper retailer, or an equal part for less. */
    private List<BuildIssue> listingChecks(Build b, List<BuildView.Row> rows) {
        List<BuildIssue> notes = new ArrayList<>();
        for (BuildView.Row row : rows) {
            Part p = row.part();
            PartListing l = row.listing();
            PartListing best = catalog.bestListing(p);
            boolean sameAsBest = best.listingId().equals(l.listingId());
            Suggestion switchTo = Suggestion.useListing(row.buildPartId(), best.listingId(),
                    "Switch to " + best.retailer().name());

            if (!l.inStock()) {
                boolean other = best.inStock() && !sameAsBest;
                notes.add(BuildIssue.of(IssueType.OUT_OF_STOCK, Severity.WARNING, p, null,
                        p.name() + " is out of stock at " + l.retailer().name() + "."
                                + (other ? " " + best.retailer().name() + " has it for " + dollars(best.price()) + "." : ""),
                        other ? switchTo : null));
            } else if (!sameAsBest && l.price().subtract(best.price()).compareTo(BETTER_PRICE_MIN_SAVING) >= 0) {
                notes.add(BuildIssue.of(IssueType.BETTER_PRICE, Severity.INFO, p, null,
                        p.name() + " is " + dollars(l.price().subtract(best.price())) + " less at "
                                + best.retailer().name() + ".",
                        switchTo));
            }

            if (p.performanceScore() != null && l.inStock()) {
                Part alt = catalog.parts(p.type()).stream()
                        .filter(c -> !c.partId().equals(p.partId()))
                        .filter(c -> c.performanceScore() != null && c.performanceScore() >= p.performanceScore())
                        .filter(c -> catalog.bestListing(c).inStock())
                        .filter(c -> l.price().subtract(catalog.bestListing(c).price())
                                .compareTo(BETTER_VALUE_MIN_SAVING) >= 0)
                        .filter(c -> conflictsFor(b, c).stream().noneMatch(i -> i.severity() == Severity.BLOCKING))
                        .min(Comparator.comparing(c -> catalog.bestListing(c).price()))
                        .orElse(null);
                if (alt != null) {
                    notes.add(BuildIssue.of(IssueType.BETTER_VALUE, Severity.INFO, p, null,
                            alt.name() + " has an equal or higher performance score for "
                                    + dollars(l.price().subtract(catalog.bestListing(alt).price())) + " less.",
                            Suggestion.swapPart(alt.partId(), "Swap to " + alt.name())));
                }
            }
        }
        return notes;
    }

    /** "$1,234" for whole amounts and "$12.5" for fractions, the same as the prototype prints them. */
    static String dollars(BigDecimal amount) {
        return "$" + new DecimalFormat("#,##0.##", DecimalFormatSymbols.getInstance(Locale.US)).format(amount);
    }
}
