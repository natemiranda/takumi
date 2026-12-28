package com.takumi.pricing;

import com.takumi.TickingClock;
import com.takumi.catalog.Catalog;
import com.takumi.catalog.CatalogService;
import com.takumi.domain.Part;
import com.takumi.domain.PartListing;
import com.takumi.engine.OptimizationEngine;
import com.takumi.repo.memory.CatalogJson;
import com.takumi.repo.memory.InMemoryRepositories;
import com.takumi.service.ServiceException;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** The price sync job, its two feeds, and the price history it records. In memory. */
public class PriceSyncTest {

    private InMemoryRepositories db;
    private Catalog catalog;
    private TickingClock clock;
    private PriceSyncService sync;
    private Part ryzen;

    @Before
    public void setUp() {
        CatalogJson.Loaded data = CatalogJson.load();
        db = new InMemoryRepositories(data.categories(), data.parts(), data.listings(), data.prebuilts());
        catalog = new Catalog(db.catalog);
        clock = new TickingClock();
        sync = new PriceSyncService(catalog, db.catalog, db.transactions, clock, new SimulatedMarketFeed(1));
        ryzen = catalog.parts().stream().filter(p -> p.name().equals("Ryzen 5 9600")).findFirst().orElseThrow();
    }

    private PartListing listingAt(Part part, String retailer) {
        return catalog.listings(part.partId()).stream().filter(l -> l.retailer().name().equals(retailer)).findFirst().orElseThrow();
    }

    @Test
    public void csvFeedUpdatesPriceStockAndCheckedTime() throws IOException {
        PartListing before = listingAt(ryzen, "Newegg");
        Path csv = Files.createTempFile("prices", ".csv");
        Files.writeString(csv, "Part,Retailer,Price,In stock\n\"Ryzen 5 9600\",newegg,\"$1,199.00\",no\nNo Such Part,Newegg,10,yes\n",
                StandardCharsets.UTF_8);
        sync.useFeed(new RemoteFeed(csv.toString()));

        PriceSyncService.Result r = sync.run();

        assertEquals(1, r.checked());
        assertEquals(1, r.changed());
        assertEquals(1, r.unmatched());
        assertNull(r.error());
        PartListing after = listingAt(ryzen, "Newegg");
        assertEquals(0, new BigDecimal("1199").compareTo(after.price()));
        assertFalse(after.inStock());
        assertEquals(r.at(), after.lastCheckedAt());
        // Old and new price are both in the history, oldest first.
        assertEquals(2, db.catalog.findPriceHistory(after.listingId()).size());
        assertEquals(0, before.price().compareTo(db.catalog.findPriceHistory(after.listingId()).get(0).price()));
    }

    @Test
    public void jsonFeedInTheVendorSheetFormatIsAccepted() throws IOException {
        PriceFeed.Result r = RemoteFeed.parse("{\"AMD Ryzen 5 9600|B&H\": 205, \"AMD Ryzen 5 9600|Amazon\": {\"price\": 199, \"inStock\": false}, \"junk\": 1}", catalog);
        assertEquals(2, r.quotes().size());
        assertEquals(1, r.unmatched());
        assertEquals(Boolean.FALSE, r.quotes().get(1).inStock());
        assertNull(r.quotes().get(0).inStock());
    }

    @Test
    public void newBestPriceReachesTheCatalogStraightAway() throws IOException {
        Path json = Files.createTempFile("prices", ".json");
        Files.writeString(json, "{\"AMD Ryzen 5 9600|Amazon\": {\"price\": 150, \"inStock\": true}}", StandardCharsets.UTF_8);
        sync.useFeed(new RemoteFeed(json.toString()));
        sync.run();
        PartListing best = catalog.bestListing(ryzen);
        assertEquals("Amazon", best.retailer().name());
        assertEquals(0, new BigDecimal("150").compareTo(best.price()));
    }

    @Test
    public void priceHistoryUsesRecordedPricesOnceThereAreTwo() throws IOException {
        CatalogService catalogs = new CatalogService(catalog, new OptimizationEngine(), clock, db.catalog);
        assertFalse(catalogs.priceHistory(ryzen.partId()).recorded());

        Path json = Files.createTempFile("prices", ".json");
        sync.useFeed(new RemoteFeed(json.toString()));
        for (int price : new int[]{150, 160, 155}) {
            Files.writeString(json, "{\"AMD Ryzen 5 9600|Amazon\": {\"price\": " + price + ", \"inStock\": true}}", StandardCharsets.UTF_8);
            sync.run();
        }
        CatalogService.PriceHistory h = catalogs.priceHistory(ryzen.partId());
        assertTrue(h.recorded());
        List<CatalogService.PricePoint> points = h.points();
        assertEquals(4, points.size()); // starting price plus three syncs
        assertEquals(0, new BigDecimal("155").compareTo(h.current()));
        assertEquals(0, new BigDecimal("150").compareTo(h.low()));
    }

    @Test
    public void unchangedPriceAddsNoHistoryRow() throws IOException {
        PartListing listing = listingAt(ryzen, "B&H");
        Path json = Files.createTempFile("prices", ".json");
        Files.writeString(json, "{\"AMD Ryzen 5 9600|B&H\": " + listing.price().toPlainString() + "}", StandardCharsets.UTF_8);
        sync.useFeed(new RemoteFeed(json.toString()));
        PriceSyncService.Result r = sync.run();
        assertEquals(0, r.changed());
        assertTrue(db.catalog.findPriceHistory(listing.listingId()).isEmpty());
    }

    @Test
    public void simulatedFeedMovesSomePricesAndNeverBelowOneDollar() {
        PriceSyncService.Result r = sync.run();
        assertEquals(catalog.parts().stream().mapToInt(p -> catalog.listings(p.partId()).size()).sum(), r.checked());
        assertTrue("some prices should move", r.changed() > 20);
        catalog.parts().forEach(p -> catalog.listings(p.partId())
                .forEach(l -> assertTrue(l.price().compareTo(BigDecimal.ONE) >= 0)));
    }

    @Test
    public void unreadableFeedIs502AndChangesNothing() {
        BigDecimal before = listingAt(ryzen, "Newegg").price();
        sync.useFeed(new RemoteFeed("/no/such/feed.csv"));
        try {
            sync.run();
            fail("expected a 502");
        } catch (ServiceException e) {
            assertEquals(502, e.status());
            assertEquals("PRICE_FEED_FAILED", e.code());
        }
        assertEquals(0, before.compareTo(listingAt(ryzen, "Newegg").price()));
        assertNotEquals(null, sync.last().error());
    }

    @Test
    public void csvWithoutPriceColumnIsRejected() {
        try {
            RemoteFeed.parse("part,retailer\nA,B\n", catalog);
            fail("expected an error");
        } catch (IOException e) {
            assertTrue(e.getMessage().contains("price"));
        }
    }
}
