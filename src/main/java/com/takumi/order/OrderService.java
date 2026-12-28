package com.takumi.order;

import com.takumi.cart.Cart;
import com.takumi.cart.CartService;
import com.takumi.cart.CartView;
import com.takumi.catalog.Catalog;
import com.takumi.domain.PartListing;
import com.takumi.domain.User;
import com.takumi.engine.Severity;
import com.takumi.repo.OrderRepository;
import com.takumi.repo.Transactions;
import com.takumi.repo.UserRepository;
import com.takumi.service.ServiceException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Checkout and orders. Checkout copies each item's price at that moment into the order, so later price
 * changes never touch it. No payment is taken: the user follows each item's retailer link, and the order
 * moves from PLACED to REDIRECTED once every link has been followed. Everything here needs an account.
 */
public final class OrderService {

    private final Catalog catalog;
    private final CartService cartService;
    private final OrderRepository orders;
    private final UserRepository users;
    private final Transactions transactions;
    private final Clock clock;

    public OrderService(Catalog catalog, CartService cartService, OrderRepository orders, UserRepository users,
                        Transactions transactions, Clock clock) {
        this.catalog = catalog;
        this.cartService = cartService;
        this.orders = orders;
        this.users = users;
        this.transactions = transactions;
        this.clock = clock;
    }

    /** Turns the cart into an order and empties the cart, as one transaction. */
    public OrderView checkout(UUID userId) {
        requireAccount(userId);
        return transactions.run(() -> {
            Cart cart = cartService.cartFor(userId);
            CartView view = cartService.view(cart);
            if (view.items().isEmpty()) {
                throw new ServiceException(422, "EMPTY_CART", "Your cart is empty.");
            }
            if (view.issues().stream().anyMatch(i -> i.severity() == Severity.BLOCKING)) {
                throw new ServiceException(409, "BLOCKING_ISSUES",
                        "Fix the blocking issues in your cart before checking out.");
            }
            Order order = new Order(UUID.randomUUID(), userId, OrderStatus.PLACED, view.subtotal(), clock.instant());
            for (CartView.Line line : view.items()) {
                if (line.isPrebuilt()) {
                    order.items().add(new Order.Item(UUID.randomUUID(), null, line.prebuilt().prebuiltId(),
                            line.unitPrice(), line.quantity(), line.prebuilt().productUrl(), null));
                } else {
                    order.items().add(new Order.Item(UUID.randomUUID(), line.listing().listingId(), line.unitPrice(),
                            line.quantity(), line.listing().productUrl(), null));
                }
            }
            orders.save(order);
            cart.items().clear();
            cartService.saveCart(cart);
            return view(order);
        });
    }

    /** The user's orders, newest first. */
    public List<OrderView> listOrders(UUID userId) {
        requireAccount(userId);
        return orders.findByUser(userId).stream()
                .sorted(Comparator.comparing(Order::placedAt).reversed())
                .map(this::view)
                .toList();
    }

    public OrderView getOrder(UUID userId, UUID orderId) {
        requireAccount(userId);
        return view(requireOwned(userId, orderId));
    }

    /** Records that the user followed an item's retailer link. The order is REDIRECTED once all have been followed. */
    public OrderView markItemRedirected(UUID userId, UUID orderId, UUID orderItemId) {
        requireAccount(userId);
        Order order = requireOwned(userId, orderId);
        Instant now = clock.instant();
        order.items().stream().filter(i -> i.orderItemId().equals(orderItemId)).findFirst()
                .ifPresent(i -> {
                    if (i.redirectedAt() == null) {
                        i.setRedirectedAt(now);
                    }
                });
        if (order.status() == OrderStatus.PLACED && order.items().stream().allMatch(i -> i.redirectedAt() != null)) {
            order.setStatus(OrderStatus.REDIRECTED);
        }
        orders.save(order);
        return view(order);
    }

    /** The user closes the order themselves. Only COMPLETED and CANCELLED can be set. */
    public OrderView setOrderStatus(UUID userId, UUID orderId, OrderStatus status) {
        requireAccount(userId);
        Order order = requireOwned(userId, orderId);
        if (status != OrderStatus.COMPLETED && status != OrderStatus.CANCELLED) {
            throw new ServiceException(422, "BAD_STATUS", "That status cannot be set here.");
        }
        order.setStatus(status);
        orders.save(order);
        return view(order);
    }

    private Order requireOwned(UUID userId, UUID orderId) {
        return orders.find(orderId).filter(o -> o.userId().equals(userId))
                .orElseThrow(() -> new ServiceException(404, "NOT_FOUND", "That order does not exist."));
    }

    private void requireAccount(UUID userId) {
        User user = users.find(userId)
                .orElseThrow(() -> new ServiceException(404, "NOT_FOUND", "That user does not exist."));
        if (user.isGuest()) {
            throw new ServiceException(401, "SIGN_IN_REQUIRED", "Sign in to do that.");
        }
    }

    private OrderView view(Order order) {
        List<OrderView.Line> lines = order.items().stream().map(i -> {
            String name = "", retailer = "";
            if (i.prebuiltId() != null) {
                var pb = catalog.prebuilt(i.prebuiltId());
                name = pb == null ? "" : pb.name();
                retailer = pb == null ? "" : pb.retailer().name();
            } else {
                PartListing listing = catalog.listing(i.listingId());
                name = listing == null ? "" : displayName(listing);
                retailer = listing == null ? "" : listing.retailer().name();
            }
            return new OrderView.Line(i.orderItemId(), i.listingId(), i.prebuiltId(), name, i.unitPrice(), i.quantity(),
                    i.unitPrice().multiply(BigDecimal.valueOf(i.quantity())), retailer, i.retailerUrl(),
                    i.redirectedAt() != null, i.redirectedAt());
        }).toList();
        return new OrderView(order.orderId(), order.status(), order.total(), order.placedAt(), lines);
    }

    private String displayName(PartListing listing) {
        var part = catalog.part(listing.partId());
        return part.brand() + " " + part.name();
    }
}
