package com.takumi.pricing;

import java.math.BigDecimal;
import java.util.UUID;

/** A fresh price for one listing, as a feed reported it. A null inStock means the feed did not say, so stock stays as it was. */
public record PriceQuote(UUID listingId, BigDecimal price, Boolean inStock) {
}
