package com.takumi.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** One row of price_history: what a listing cost at one moment. The price sync job writes these. */
public record PricePoint(UUID listingId, Instant recordedAt, BigDecimal price) {
}
