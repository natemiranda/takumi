package com.takumi.order;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * An order created at checkout. Each item copies the unit price at that moment and never changes it,
 * so later price updates do not touch old orders.
 */
public final class Order {

    public static final class Item {
        private final UUID orderItemId;
        private final UUID listingId;
        private final UUID prebuiltId;
        private final BigDecimal unitPrice;
        private final int quantity;
        private final String retailerUrl;
        private Instant redirectedAt;

        /** A part listing. */
        public Item(UUID orderItemId, UUID listingId, BigDecimal unitPrice, int quantity, String retailerUrl,
                    Instant redirectedAt) {
            this(orderItemId, listingId, null, unitPrice, quantity, retailerUrl, redirectedAt);
        }

        /** Exactly one of {@code listingId} and {@code prebuiltId} is set. */
        public Item(UUID orderItemId, UUID listingId, UUID prebuiltId, BigDecimal unitPrice, int quantity,
                    String retailerUrl, Instant redirectedAt) {
            if ((listingId == null) == (prebuiltId == null)) {
                throw new IllegalArgumentException("An order item is either a listing or a prebuilt PC");
            }
            this.orderItemId = orderItemId;
            this.listingId = listingId;
            this.prebuiltId = prebuiltId;
            this.unitPrice = unitPrice;
            this.quantity = quantity;
            this.retailerUrl = retailerUrl;
            this.redirectedAt = redirectedAt;
        }

        public UUID orderItemId() {
            return orderItemId;
        }

        /** The listing, or null for a prebuilt PC. */
        public UUID listingId() {
            return listingId;
        }

        /** The prebuilt PC, or null for a part listing. */
        public UUID prebuiltId() {
            return prebuiltId;
        }

        public BigDecimal unitPrice() {
            return unitPrice;
        }

        public int quantity() {
            return quantity;
        }

        public String retailerUrl() {
            return retailerUrl;
        }

        /** When the user followed this item's retailer link, or null if they have not yet. */
        public Instant redirectedAt() {
            return redirectedAt;
        }

        public void setRedirectedAt(Instant redirectedAt) {
            this.redirectedAt = redirectedAt;
        }
    }

    private final UUID orderId;
    private final UUID userId;
    private OrderStatus status;
    private final BigDecimal total;
    private final Instant placedAt;
    private final List<Item> items = new ArrayList<>();

    public Order(UUID orderId, UUID userId, OrderStatus status, BigDecimal total, Instant placedAt) {
        this.orderId = orderId;
        this.userId = userId;
        this.status = status;
        this.total = total;
        this.placedAt = placedAt;
    }

    public UUID orderId() {
        return orderId;
    }

    public UUID userId() {
        return userId;
    }

    public OrderStatus status() {
        return status;
    }

    public void setStatus(OrderStatus status) {
        this.status = status;
    }

    public BigDecimal total() {
        return total;
    }

    public Instant placedAt() {
        return placedAt;
    }

    public List<Item> items() {
        return items;
    }

    public Order copy() {
        Order c = new Order(orderId, userId, status, total, placedAt);
        items.forEach(i -> c.items.add(new Item(i.orderItemId, i.listingId, i.prebuiltId, i.unitPrice, i.quantity, i.retailerUrl,
                i.redirectedAt)));
        return c;
    }
}
