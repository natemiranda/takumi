package com.takumi.web;

import com.takumi.build.BuildView;
import com.takumi.cart.CartView;
import com.takumi.catalog.Catalog;
import com.takumi.catalog.CatalogService;
import com.takumi.catalog.SearchService;
import com.takumi.showcase.Post;
import com.takumi.showcase.ShowcaseService;
import com.takumi.domain.Category;
import com.takumi.domain.Cooler;
import com.takumi.domain.Cpu;
import com.takumi.domain.Gpu;
import com.takumi.domain.Memory;
import com.takumi.domain.Motherboard;
import com.takumi.domain.Part;
import com.takumi.domain.PartListing;
import com.takumi.domain.PcCase;
import com.takumi.domain.PowerSupply;
import com.takumi.domain.Prebuilt;
import com.takumi.domain.Storage;
import com.takumi.domain.User;
import com.takumi.engine.BuildIssue;
import com.takumi.engine.PartRef;
import com.takumi.engine.Suggestion;
import com.takumi.order.OrderView;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Turns service results into plain maps and lists that Jackson writes as JSON. This is the shape the front end sees. */
final class Dto {

    private final Catalog catalog;

    Dto(Catalog catalog) {
        this.catalog = catalog;
    }

    /** Builds a map in the order given. Keys and values alternate. */
    static Map<String, Object> obj(Object... keysAndValues) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            map.put((String) keysAndValues[i], keysAndValues[i + 1]);
        }
        return map;
    }

    private static <T> List<Object> list(List<T> items, Function<T, Object> mapper) {
        return items.stream().map(mapper).toList();
    }

    // ----- Session and catalog -----

    Map<String, Object> user(User u) {
        User.Settings s = u.settings();
        return obj("userId", u.userId(), "email", u.email(), "displayName", u.displayName(),
                "avatarUrl", u.avatarUrl(), "bio", u.bio(), "isGuest", u.isGuest(),
                "settings", obj("experienceLevel", s.experienceLevel(), "darkMode", s.darkMode(), "textSize", s.textSize(),
                        "highContrast", s.highContrast(), "reduceMotion", s.reduceMotion()));
    }

    Map<String, Object> category(Category c) {
        return obj("slug", c.slug(), "name", c.name(), "partType", c.type().name(), "slotLabel", c.type().slotLabel(),
                "multi", c.type().multi(), "beginnerBlurb", c.beginnerBlurb());
    }

    Map<String, Object> listing(PartListing l) {
        return obj("listingId", l.listingId(), "partId", l.partId(),
                "retailer", obj("retailerId", l.retailer().retailerId(), "name", l.retailer().name(),
                        "baseUrl", l.retailer().baseUrl(), "logoUrl", l.retailer().logoUrl()),
                "price", l.price(), "inStock", l.inStock(), "productUrl", l.productUrl(),
                "lastCheckedAt", l.lastCheckedAt().toString());
    }

    Map<String, Object> part(Part p) {
        PartListing best = catalog.bestListing(p);
        return obj("partId", p.partId(), "partType", p.type().name(), "categorySlug", p.type().slug(),
                "name", p.name(), "brand", p.brand(), "blurb", p.blurb(), "performanceScore", p.performanceScore(), "specs", specs(p),
                "listings", list(catalog.listings(p.partId()), this::listing),
                "bestListingId", best == null ? null : best.listingId());
    }

    private static Map<String, Object> specs(Part p) {
        if (p instanceof Cpu c) {
            return obj("socket", c.socket(), "cores", c.cores(), "threads", c.threads(), "tdpWatts", c.tdpWatts(),
                    "hasIgpu", c.hasIgpu());
        } else if (p instanceof Gpu g) {
            return obj("vramGb", g.vramGb(), "lengthMm", g.lengthMm(), "tdpWatts", g.tdpWatts(),
                    "recommendedPsuWatts", g.recommendedPsuWatts());
        } else if (p instanceof Motherboard m) {
            return obj("socket", m.socket(), "chipset", m.chipset(), "formFactor", m.formFactor(),
                    "memoryType", m.memoryType(), "memorySlots", m.memorySlots(), "m2Slots", m.m2Slots());
        } else if (p instanceof Memory m) {
            return obj("memoryType", m.memoryType(), "speedMhz", m.speedMhz(), "capacityGb", m.capacityGb(),
                    "moduleCount", m.moduleCount());
        } else if (p instanceof Storage s) {
            return obj("storageType", s.storageType(), "interface", s.interfaceName(), "capacityGb", s.capacityGb());
        } else if (p instanceof PowerSupply s) {
            return obj("wattage", s.wattage(), "efficiencyRating", s.efficiencyRating(), "formFactor", s.formFactor(),
                    "isModular", s.modular());
        } else if (p instanceof PcCase c) {
            return obj("maxGpuLengthMm", c.maxGpuLengthMm(), "maxCoolerHeightMm", c.maxCoolerHeightMm(),
                    "formFactors", c.formFactors());
        } else if (p instanceof Cooler c) {
            return obj("coolerType", c.coolerType(), "heightMm", c.heightMm(), "radiatorMm", c.radiatorMm(),
                    "sockets", c.sockets());
        }
        return obj(); // fans and monitors have no specs
    }

    // ----- Issues -----

    private static Map<String, Object> ref(PartRef r) {
        return r == null ? null : obj("partId", r.partId(), "name", r.name(), "categorySlug", r.categorySlug(),
                "slotLabel", r.slotLabel());
    }

    private static Map<String, Object> suggestion(Suggestion s) {
        return s == null ? null : obj("kind", s.kind().name(), "buildPartId", s.buildPartId(),
                "listingId", s.listingId(), "partId", s.partId(), "label", s.label());
    }

    Map<String, Object> issue(BuildIssue i) {
        return obj("type", i.type().name(), "severity", i.severity().name(), "message", i.message(),
                "part", ref(i.part()), "conflictingPart", ref(i.conflictingPart()),
                "partId", i.part() == null ? null : i.part().partId(),
                "conflictingPartId", i.conflictingPart() == null ? null : i.conflictingPart().partId(),
                "suggestion", suggestion(i.suggestion()));
    }

    private List<Object> issues(List<BuildIssue> issues) {
        return list(issues, this::issue);
    }

    // ----- Builds -----

    Map<String, Object> build(BuildView v) {
        List<Object> rows = list(v.parts(), r -> obj("buildPartId", r.buildPartId(), "partId", r.part().partId(),
                "listingId", r.listing().listingId(), "quantity", r.quantity(), "slotLabel", r.slotLabel(),
                "lineTotal", r.lineTotal(), "part", part(r.part()), "listing", listing(r.listing())));
        BuildView.Flow f = v.flow();
        Map<String, Object> flow = obj("canAdvance", f.canAdvance(), "blockedReason", f.blockedReason(),
                "nextStep", f.nextStep() == null ? null : f.nextStep().name(), "requiredNow", f.requiredNow(),
                "availableCategories", f.availableCategories(),
                "steps", list(f.steps(), s -> obj("step", s.step().name(), "label", s.label(),
                        "categories", s.categories(), "complete", s.complete(), "reachable", s.reachable())));
        return obj("buildId", v.buildId(), "name", v.name(), "status", v.status().name(), "mode", v.mode().name(),
                "currentStep", v.currentStep().name(), "updatedAt", v.updatedAt().toString(),
                "totalPrice", v.totalPrice(), "tier", v.tier() == null ? null : v.tier().name(),
                "hasBottleneck", v.hasBottleneck(), "parts", rows, "issues", issues(v.issues()), "flow", flow);
    }

    Map<String, Object> summary(BuildView.Summary s) {
        return obj("buildId", s.buildId(), "name", s.name(), "status", s.status().name(), "mode", s.mode().name(),
                "updatedAt", s.updatedAt().toString(), "partCount", s.partCount(), "totalPrice", s.totalPrice(),
                "tier", s.tier() == null ? null : s.tier().name(), "hasBottleneck", s.hasBottleneck(),
                "blocking", s.blocking());
    }

    Map<String, Object> options(BuildView.Options o) {
        return obj("category", o.type().slug(), "hiddenCount", o.hiddenCount(),
                "options", list(o.options(), x -> obj("part", part(x.part()), "partId", x.part().partId(),
                        "selected", x.selected(), "conflicts", issues(x.conflicts()))));
    }

    // ----- Cart and orders -----

    Map<String, Object> cart(CartView c) {
        return obj("itemCount", c.itemCount(), "subtotal", c.subtotal(),
                "items", list(c.items(), i -> i.isPrebuilt()
                        ? obj("cartItemId", i.cartItemId(), "kind", "PREBUILT", "prebuiltId", i.prebuilt().prebuiltId(),
                                "quantity", i.quantity(), "unitPrice", i.unitPrice(), "lineTotal", i.lineTotal(),
                                "retailerName", i.retailerName(), "prebuilt", prebuilt(i.prebuilt()))
                        : obj("cartItemId", i.cartItemId(), "kind", "PART", "listingId", i.listing().listingId(),
                                "partId", i.part().partId(), "quantity", i.quantity(), "unitPrice", i.unitPrice(),
                                "lineTotal", i.lineTotal(), "retailerName", i.retailerName(), "part", part(i.part()),
                                "listing", listing(i.listing()))),
                "issues", issues(c.issues()), "tier", c.tier() == null ? null : c.tier().name(),
                "hasBottleneck", c.hasBottleneck(), "hasParts", c.hasParts());
    }

    Map<String, Object> order(OrderView o) {
        return obj("orderId", o.orderId(), "status", o.status().name(), "total", o.total(),
                "placedAt", o.placedAt().toString(),
                "items", list(o.items(), i -> obj("orderItemId", i.orderItemId(), "listingId", i.listingId(),
                        "prebuiltId", i.prebuiltId(),
                        "name", i.name(), "unitPrice", i.unitPrice(), "quantity", i.quantity(),
                        "lineTotal", i.lineTotal(), "retailerName", i.retailerName(), "retailerUrl", i.retailerUrl(),
                        "redirected", i.redirected(),
                        "redirectedAt", i.redirectedAt() == null ? null : i.redirectedAt().toString())));
    }

    // ----- Prebuilts, showcase, search, price history -----

    /** A prebuilt as stored, without its parts or tier. Used inside cart lines. */
    private Map<String, Object> prebuilt(Prebuilt p) {
        return obj("prebuiltId", p.prebuiltId(), "name", p.name(), "useCase", p.useCase(), "price", p.price(),
                "retailerName", p.retailer().name(), "productUrl", p.productUrl());
    }

    Map<String, Object> prebuilt(CatalogService.PrebuiltView v) {
        Prebuilt p = v.prebuilt();
        return obj("prebuiltId", p.prebuiltId(), "name", p.name(), "useCase", p.useCase(), "price", p.price(),
                "retailerId", p.retailer().retailerId(), "retailerName", p.retailer().name(),
                "retailerLogoUrl", p.retailer().logoUrl(), "productUrl", p.productUrl(),
                "tier", v.tier() == null ? null : v.tier().name(),
                "summary", p.summary(), "howItWorks", p.howItWorks(),
                "components", list(v.components(), c -> obj("part", part(c.part()), "quantity", c.quantity())));
    }

    Map<String, Object> post(ShowcaseService.PostView v) {
        Post p = v.post();
        User a = v.author();
        Map<String, Object> out = obj("postId", p.postId(), "title", p.title(), "description", p.description(),
                "photos", p.photos(), "createdAt", p.createdAt().toString(),
                "author", obj("userId", a.userId(), "displayName", a.displayName(), "avatarUrl", a.avatarUrl(), "bio", a.bio()),
                "totalPrice", v.totalPrice(), "tier", v.tier() == null ? null : v.tier().name());
        if (v.build() != null) {
            out.put("build", build(v.build()));
        }
        return out;
    }

    Map<String, Object> priceHistory(CatalogService.PriceHistory h) {
        return obj("points", list(h.points(), p -> obj("recordedAt", p.recordedAt().toString(), "price", p.price())),
                "current", h.current(), "low", h.low(), "high", h.high(), "recorded", h.recorded());
    }

    Map<String, Object> priceSync(com.takumi.pricing.PriceSyncService.Result r) {
        return obj("feed", r.feed(), "at", r.at().toString(), "checked", r.checked(), "changed", r.changed(),
                "unmatched", r.unmatched(), "error", r.error());
    }

    Map<String, Object> search(SearchService.Result r) {
        return obj("parts", list(r.parts(), this::part), "brands", r.brands(),
                "prebuilts", list(r.prebuilts(), this::prebuilt), "posts", list(r.posts(), this::post));
    }
}
