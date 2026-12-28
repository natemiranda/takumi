package com.takumi.catalog;

import com.takumi.domain.Part;
import com.takumi.domain.PartListing;
import com.takumi.domain.Prebuilt;
import com.takumi.engine.OptimizationEngine;
import com.takumi.engine.Tier;
import com.takumi.repo.CatalogRepository;
import com.takumi.service.ServiceException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Reading the catalog beyond plain part lists: prebuilt PCs and a part's price history. */
public final class CatalogService {

    /** A prebuilt with its parts resolved and its tier rated. */
    public record PrebuiltView(Prebuilt prebuilt, List<Component> components, Tier tier) {
        public record Component(Part part, int quantity) {
        }
    }

    public record PricePoint(Instant recordedAt, BigDecimal price) {
    }

    /**
     * A part's price over time, with the current price and the lowest and highest of the series. Recorded is
     * true when the points come from price_history (written by the price sync job), false when they are the
     * estimated series used before any sync has changed the price.
     */
    public record PriceHistory(List<PricePoint> points, BigDecimal current, BigDecimal low, BigDecimal high,
                               boolean recorded) {
    }

    private static final int WEEKS = 12;

    private final Catalog catalog;
    private final OptimizationEngine engine;
    private final Clock clock;
    private final CatalogRepository repository;

    public CatalogService(Catalog catalog, OptimizationEngine engine, Clock clock) {
        this(catalog, engine, clock, null);
    }

    /** With a repository, price history uses the prices the sync job recorded once there are any. */
    public CatalogService(Catalog catalog, OptimizationEngine engine, Clock clock, CatalogRepository repository) {
        this.catalog = catalog;
        this.engine = engine;
        this.clock = clock;
        this.repository = repository;
    }

    /** Prebuilts, optionally only one use case and only those at or under a price. */
    public List<PrebuiltView> prebuilts(String useCase, BigDecimal maxPrice) {
        return catalog.prebuilts().stream()
                .filter(p -> useCase == null || p.useCase().equals(useCase))
                .filter(p -> maxPrice == null || p.price().compareTo(maxPrice) <= 0)
                .map(this::view).toList();
    }

    public PrebuiltView prebuilt(UUID prebuiltId) {
        Prebuilt p = prebuiltId == null ? null : catalog.prebuilt(prebuiltId);
        if (p == null) {
            throw new ServiceException(404, "NOT_FOUND", "That prebuilt no longer exists.");
        }
        return view(p);
    }

    /** Two or more prebuilts side by side. Unknown ids are skipped. */
    public List<PrebuiltView> compare(List<UUID> ids) {
        List<PrebuiltView> found = new ArrayList<>();
        for (UUID id : ids) {
            Prebuilt p = id == null ? null : catalog.prebuilt(id);
            if (p != null) {
                found.add(view(p));
            }
        }
        if (found.size() < 2) {
            throw new ServiceException(422, "NEED_TWO", "Choose at least two prebuilts to compare.");
        }
        return found;
    }

    /**
     * The price history of the part's best listing. Once the price sync job has recorded at least two prices
     * for that listing, these are the real recorded points, ending at today's price. Until then it is an
     * estimated series for the last 90 days: it wanders a few percent around the best price and settles on
     * it today, the same every time for the same part.
     */
    public PriceHistory priceHistory(UUID partId) {
        Part part = partId == null ? null : catalog.part(partId);
        if (part == null) {
            throw new ServiceException(404, "NOT_FOUND", "That part does not exist.");
        }
        PartListing best = catalog.bestListing(part);
        BigDecimal end = best.price();
        if (repository != null) {
            List<com.takumi.domain.PricePoint> recorded = repository.findPriceHistory(best.listingId());
            if (recorded.size() >= 2) {
                List<PricePoint> points = new ArrayList<>(recorded.stream()
                        .map(p -> new PricePoint(p.recordedAt(), p.price())).toList());
                if (points.get(points.size() - 1).price().compareTo(end) != 0) {
                    points.add(new PricePoint(best.lastCheckedAt(), end));
                }
                return summarise(points, end, true);
            }
        }
        int h = (partId.toString().hashCode()) & 0x7fffffff;
        Instant now = clock.instant();
        List<PricePoint> points = new ArrayList<>();
        for (int i = 0; i <= WEEKS; i++) {
            double fade = (WEEKS - i) / (double) WEEKS;
            BigDecimal price;
            if (i == WEEKS) {
                price = end;
            } else {
                double wobble = 1 + 0.07 * Math.sin(h % 7 + i * 0.8) * fade + (((h >> i) % 5) - 2) * 0.008 * fade;
                price = BigDecimal.valueOf(Math.max(1, Math.floor(end.doubleValue() * wobble + 0.5)));
            }
            points.add(new PricePoint(now.minus(Duration.ofDays(7L * (WEEKS - i))), price));
        }
        return summarise(points, end, false);
    }

    private static PriceHistory summarise(List<PricePoint> points, BigDecimal end, boolean recorded) {
        BigDecimal low = points.stream().map(PricePoint::price).min(BigDecimal::compareTo).orElse(end);
        BigDecimal high = points.stream().map(PricePoint::price).max(BigDecimal::compareTo).orElse(end);
        return new PriceHistory(points, end, low, high, recorded);
    }

    private PrebuiltView view(Prebuilt p) {
        List<PrebuiltView.Component> components = p.components().stream()
                .map(c -> new PrebuiltView.Component(catalog.part(c.partId()), c.quantity())).toList();
        List<Part> parts = components.stream().map(PrebuiltView.Component::part).toList();
        return new PrebuiltView(p, components, engine.rateTier(parts).orElse(null));
    }
}
