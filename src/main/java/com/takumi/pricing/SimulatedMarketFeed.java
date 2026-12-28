package com.takumi.pricing;

import com.takumi.catalog.Catalog;
import com.takumi.domain.Part;
import com.takumi.domain.PartListing;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * A stand-in for a real price source, for demos and tests. On each fetch, about one listing in four moves
 * by up to 4 percent (whole dollars, at least $1), and about one in fifty flips between in stock and out of
 * stock. With the same seed it makes the same moves, so tests can rely on it. It is not real market data.
 */
public final class SimulatedMarketFeed implements PriceFeed {

    private final Random random;

    public SimulatedMarketFeed(long seed) {
        this.random = new Random(seed);
    }

    @Override
    public String name() {
        return "simulated";
    }

    @Override
    public Result fetch(Catalog catalog) {
        List<PriceQuote> quotes = new ArrayList<>();
        for (Part part : catalog.parts()) {
            for (PartListing listing : catalog.listings(part.partId())) {
                BigDecimal price = listing.price();
                if (random.nextDouble() < 0.25) {
                    double pct = (random.nextDouble() * 2 - 1) * 0.04;
                    long step = Math.round(price.doubleValue() * pct);
                    if (step == 0) {
                        step = pct < 0 ? -1 : 1;
                    }
                    price = price.add(BigDecimal.valueOf(step)).max(BigDecimal.ONE);
                }
                boolean inStock = random.nextDouble() < 0.02 ? !listing.inStock() : listing.inStock();
                quotes.add(new PriceQuote(listing.listingId(), price, inStock));
            }
        }
        return new Result(quotes, 0);
    }
}
