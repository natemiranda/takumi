package com.takumi.order;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** An order as shown to the user. Prices are the ones frozen at checkout. */
public record OrderView(UUID orderId, OrderStatus status, BigDecimal total, Instant placedAt, List<Line> items) {

    public record Line(UUID orderItemId, UUID listingId, UUID prebuiltId, String name, BigDecimal unitPrice, int quantity,
                       BigDecimal lineTotal, String retailerName, String retailerUrl, boolean redirected,
                       Instant redirectedAt) {
    }
}
