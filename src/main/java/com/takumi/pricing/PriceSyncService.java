package com.takumi.pricing;

import com.takumi.catalog.Catalog;
import com.takumi.domain.PartListing;
import com.takumi.domain.PricePoint;
import com.takumi.repo.CatalogRepository;
import com.takumi.repo.Transactions;
import com.takumi.service.ServiceException;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;

/**
 * The price sync job. It asks the feed for fresh quotes, then in one transaction stamps every quoted
 * listing as checked, saves any new price or stock, and adds a price_history row whenever a price changes.
 * Afterwards the in-memory catalog is reloaded, so builds, carts and the "better price" checks use the new
 * numbers straight away. Orders already placed keep their frozen unit prices.
 *
 * <p>Fetching and saving are separate steps ({@link #fetch()} and {@link #apply}) so the scheduler can wait
 * on the network without holding up the web server's single request thread.
 */
public final class PriceSyncService {

    /** What one sync did. Error is null when it worked. */
    public record Result(String feed, Instant at, int checked, int changed, int unmatched, String error) {
    }

    private final Catalog catalog;
    private final CatalogRepository repository;
    private final Transactions transactions;
    private final Clock clock;
    private final Set<java.util.UUID> started = new HashSet<>();
    private volatile PriceFeed feed;
    private volatile Result last;

    public PriceSyncService(Catalog catalog, CatalogRepository repository, Transactions transactions, Clock clock,
                            PriceFeed feed) {
        this.catalog = catalog;
        this.repository = repository;
        this.transactions = transactions;
        this.clock = clock;
        this.feed = feed;
    }

    public void useFeed(PriceFeed feed) {
        this.feed = feed;
    }

    public Catalog catalog() {
        return catalog;
    }

    public PriceFeed feed() {
        return feed;
    }

    /** The last sync's result, or null if none has run since the server started. */
    public Result last() {
        return last;
    }

    /** Fetches and saves in one go. Used by the "run price sync" button. A feed that cannot be read is a 502. */
    public Result run() {
        PriceFeed current = feed;
        PriceFeed.Result quotes;
        try {
            quotes = current.fetch(catalog);
        } catch (IOException | RuntimeException e) {
            last = new Result(current.name(), clock.instant(), 0, 0, 0, e.getMessage());
            throw new ServiceException(502, "PRICE_FEED_FAILED", "Could not read the price feed: " + e.getMessage());
        }
        return apply(current, quotes);
    }

    /** Step one for the scheduler: read the feed. Touches nothing. */
    public PriceFeed.Result fetch() throws IOException {
        return feed.fetch(catalog);
    }

    /** Step two: save the quotes. Must run on the thread that serves requests. */
    public Result apply(PriceFeed from, PriceFeed.Result quotes) {
        Instant now = clock.instant();
        int changed = transactions.run(() -> {
            int n = 0;
            for (PriceQuote q : quotes.quotes()) {
                PartListing listing = catalog.listing(q.listingId());
                if (listing == null) {
                    continue;
                }
                BigDecimal price = q.price().setScale(2, RoundingMode.HALF_UP);
                if (price.remainder(BigDecimal.ONE).signum() == 0) {
                    price = price.setScale(0, RoundingMode.UNNECESSARY); // whole dollars, like the seed prices
                }
                boolean inStock = q.inStock() == null ? listing.inStock() : q.inStock();
                boolean priceMoved = price.compareTo(listing.price()) != 0;
                if (started.add(listing.listingId()) && priceMoved
                        && repository.findPriceHistory(listing.listingId()).isEmpty()) {
                    // First change seen for this listing: keep the old price too, so the chart has a starting point.
                    Instant was = listing.lastCheckedAt().isBefore(now) ? listing.lastCheckedAt() : now.minusSeconds(1);
                    repository.addPricePoint(new PricePoint(listing.listingId(), was, listing.price()));
                }
                repository.updateListing(listing.listingId(), price, inStock, now);
                if (priceMoved) {
                    repository.addPricePoint(new PricePoint(listing.listingId(), now, price));
                }
                if (priceMoved || inStock != listing.inStock()) {
                    n++;
                }
            }
            return n;
        });
        catalog.reload();
        last = new Result(from.name(), now, quotes.quotes().size(), changed, quotes.unmatched(), null);
        return last;
    }
}
