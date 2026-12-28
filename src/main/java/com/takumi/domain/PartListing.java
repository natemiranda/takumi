package com.takumi.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * One retailer's offer for one part. Price lives here and not on Part because the same part is sold by
 * several retailers at different prices.
 */
public record PartListing(UUID listingId, UUID partId, Retailer retailer, BigDecimal price, boolean inStock,
                          String productUrl, Instant lastCheckedAt) {
}
