package com.takumi.cart;

import com.takumi.build.Build;
import com.takumi.build.BuildPart;
import com.takumi.build.BuildService;
import com.takumi.catalog.Catalog;
import com.takumi.domain.Part;
import com.takumi.domain.PartListing;
import com.takumi.domain.Prebuilt;
import com.takumi.engine.BuildIssue;
import com.takumi.engine.IssueType;
import com.takumi.engine.OptimizationEngine;
import com.takumi.engine.Severity;
import com.takumi.repo.CartRepository;
import com.takumi.service.ServiceException;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * A user's cart. Items point at live listings, so prices follow the retailers. Every view checks the
 * parts in the cart with the same engine the builds use. Guests can use the cart; checking out needs an
 * account and is in {@link com.takumi.order.OrderService}.
 */
public final class CartService {

    private final Catalog catalog;
    private final CartRepository carts;
    private final BuildService buildService;
    private final OptimizationEngine engine;
    private final Clock clock;

    public CartService(Catalog catalog, CartRepository carts, BuildService buildService, OptimizationEngine engine,
                       Clock clock) {
        this.catalog = catalog;
        this.carts = carts;
        this.buildService = buildService;
        this.engine = engine;
        this.clock = clock;
    }

    public CartView getCart(UUID userId) {
        return view(cartFor(userId));
    }

    /** Adds a listing, or raises the quantity if it is already in the cart. A missing quantity means 1. */
    public CartView addListing(UUID userId, UUID listingId, Integer quantity) {
        Cart cart = cartFor(userId);
        if (listingId == null || catalog.listing(listingId) == null) {
            throw new ServiceException(404, "NOT_FOUND", "That listing no longer exists.");
        }
        pushListing(cart, listingId, quantity == null || quantity == 0 ? 1 : quantity);
        return save(cart);
    }

    /** Adds every part of one of the user's builds, using the listing each build part has chosen. */
    /** Adds a prebuilt PC, or raises its quantity by one if it is already in the cart. */
    public CartView addPrebuilt(UUID userId, UUID prebuiltId) {
        Cart cart = cartFor(userId);
        if (prebuiltId == null || catalog.prebuilt(prebuiltId) == null) {
            throw new ServiceException(404, "NOT_FOUND", "That prebuilt no longer exists.");
        }
        Cart.Item hit = cart.items().stream().filter(i -> prebuiltId.equals(i.prebuiltId())).findFirst().orElse(null);
        if (hit != null) {
            hit.setQuantity(hit.quantity() + 1);
        } else {
            cart.items().add(Cart.Item.prebuilt(UUID.randomUUID(), prebuiltId, 1));
        }
        return save(cart);
    }

    public CartView addBuild(UUID userId, UUID buildId) {
        Build build = buildService.requireOwned(userId, buildId);
        Cart cart = cartFor(userId);
        for (BuildPart bp : build.parts()) {
            pushListing(cart, buildService.listingFor(bp).listingId(), bp.quantity());
        }
        return save(cart);
    }

    /** Sets a line's quantity. Less than 1 removes the line. An unknown line changes nothing. */
    public CartView setQuantity(UUID userId, UUID cartItemId, int quantity) {
        Cart cart = cartFor(userId);
        Cart.Item item = cart.items().stream().filter(i -> i.cartItemId().equals(cartItemId)).findFirst().orElse(null);
        if (item == null) {
            return view(cart);
        }
        if (quantity < 1) {
            cart.items().remove(item);
        } else {
            item.setQuantity(quantity);
        }
        return save(cart);
    }

    public CartView removeItem(UUID userId, UUID cartItemId) {
        Cart cart = cartFor(userId);
        cart.items().removeIf(i -> i.cartItemId().equals(cartItemId));
        return save(cart);
    }

    // ----- Shared with OrderService -----

    public Cart cartFor(UUID userId) {
        return carts.findByUser(userId).orElseGet(() -> new Cart(UUID.randomUUID(), userId, clock.instant()));
    }

    public CartView view(Cart cart) {
        List<CartView.Line> lines = new ArrayList<>();
        for (Cart.Item item : cart.items()) {
            BigDecimal qty = BigDecimal.valueOf(item.quantity());
            if (item.prebuiltId() != null) {
                Prebuilt pb = catalog.prebuilt(item.prebuiltId());
                lines.add(new CartView.Line(item.cartItemId(), null, null, pb, item.quantity(), pb.price(),
                        pb.price().multiply(qty), pb.retailer().name()));
                continue;
            }
            PartListing listing = catalog.listing(item.listingId());
            Part part = catalog.part(listing.partId());
            lines.add(new CartView.Line(item.cartItemId(), listing, part, null, item.quantity(), listing.price(),
                    listing.price().multiply(qty), listing.retailer().name()));
        }
        List<CartView.Line> partLines = lines.stream().filter(l -> !l.isPrebuilt()).toList();

        // The compatibility check looks at one of each single-slot part: the first one in the cart.
        Set<com.takumi.domain.PartType> seen = new HashSet<>();
        Set<String> duplicateLabels = new LinkedHashSet<>();
        List<Part> unique = new ArrayList<>();
        for (CartView.Line line : partLines) {
            Part p = line.part();
            if (p.type().multi() || seen.add(p.type())) {
                unique.add(p);
            } else {
                duplicateLabels.add(p.type().slotLabel());
            }
        }

        List<BuildIssue> issues = new ArrayList<>(engine.validate(unique));
        for (String label : duplicateLabels) {
            issues.add(BuildIssue.general(IssueType.DUPLICATE_PART, Severity.INFO,
                    "Your cart has more than one " + label + ". Compatibility was checked against the first one."));
        }
        for (CartView.Line line : partLines) {
            if (!line.listing().inStock()) {
                issues.add(BuildIssue.of(IssueType.OUT_OF_STOCK, Severity.WARNING, line.part(), null,
                        line.part().name() + " is out of stock at " + line.retailerName() + "."));
            }
        }

        int count = lines.stream().mapToInt(CartView.Line::quantity).sum();
        BigDecimal subtotal = lines.stream().map(CartView.Line::lineTotal).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new CartView(lines, count, subtotal, issues, engine.rateTier(unique).orElse(null),
                engine.detectBottleneck(unique), !partLines.isEmpty());
    }

    public void saveCart(Cart cart) {
        cart.setUpdatedAt(clock.instant());
        carts.save(cart);
    }

    // ----- Internals -----

    /** Adds the listing to the cart, or raises its quantity. Does not save. */
    public void pushListing(Cart cart, UUID listingId, int quantity) {
        Cart.Item hit = cart.items().stream().filter(i -> listingId.equals(i.listingId())).findFirst().orElse(null);
        if (hit != null) {
            hit.setQuantity(hit.quantity() + quantity);
        } else {
            cart.items().add(new Cart.Item(UUID.randomUUID(), listingId, quantity));
        }
    }

    private CartView save(Cart cart) {
        saveCart(cart);
        return view(cart);
    }
}
