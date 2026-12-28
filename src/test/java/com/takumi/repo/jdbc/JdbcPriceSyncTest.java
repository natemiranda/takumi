package com.takumi.repo.jdbc;

import com.takumi.TickingClock;
import com.takumi.catalog.Catalog;
import com.takumi.domain.Part;
import com.takumi.domain.PartListing;
import com.takumi.domain.PricePoint;
import com.takumi.pricing.PriceFeed;
import com.takumi.pricing.PriceQuote;
import com.takumi.pricing.PriceSyncService;
import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

/**
 * The price sync job against PostgreSQL: one listing gets a new price and stock, price_history gets the
 * old and new price, and the catalog reloads them. The listing is put back afterwards so the other database
 * tests still see the seed. Skipped without TAKUMI_DB_URL.
 */
public class JdbcPriceSyncTest {

    private JdbcSession session;
    private PartListing original;

    @Before
    public void connect() {
        String url = System.getenv("TAKUMI_DB_URL");
        Assume.assumeTrue("no TAKUMI_DB_URL", url != null);
        session = new JdbcSession(new DriverManagerDataSource(url));
    }

    @After
    public void restore() {
        if (original != null) {
            session.update("UPDATE part_listings SET price = ?, in_stock = ?, last_checked_at = ? WHERE listing_id = ?",
                    original.price(), original.inStock(), original.lastCheckedAt(), original.listingId());
            session.update("DELETE FROM price_history WHERE listing_id = ?", original.listingId());
        }
    }

    @Test
    public void syncWritesListingAndHistory() {
        JdbcCatalogRepository repo = new JdbcCatalogRepository(session);
        Catalog catalog = new Catalog(repo);
        Part part = catalog.parts().stream().filter(p -> p.name().equals("Ryzen 5 9600")).findFirst().orElseThrow();
        original = catalog.listings(part.partId()).get(0);
        session.update("DELETE FROM price_history WHERE listing_id = ?", original.listingId());
        BigDecimal newPrice = original.price().add(BigDecimal.TEN);
        PriceFeed oneQuote = new PriceFeed() {
            public String name() {
                return "test";
            }

            public Result fetch(Catalog c) {
                return new Result(List.of(new PriceQuote(original.listingId(), newPrice, !original.inStock())), 0);
            }
        };
        PriceSyncService sync = new PriceSyncService(catalog, repo, new JdbcTransactions(session), new TickingClock(), oneQuote);

        PriceSyncService.Result r = sync.run();

        assertEquals(1, r.changed());
        PartListing saved = new Catalog(repo).listing(original.listingId());
        assertEquals(0, newPrice.compareTo(saved.price()));
        assertEquals(!original.inStock(), saved.inStock());
        List<PricePoint> history = repo.findPriceHistory(original.listingId());
        assertEquals(2, history.size());
        assertEquals(0, original.price().compareTo(history.get(0).price()));
        assertEquals(0, newPrice.compareTo(history.get(1).price()));
        assertFalse(history.get(0).recordedAt().isAfter(history.get(1).recordedAt()));
    }
}
