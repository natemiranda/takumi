package com.takumi.pricing;

import com.takumi.catalog.Catalog;

import java.io.IOException;
import java.util.List;

/**
 * Where fresh prices come from. The sync job does not care which feed it has: it asks for quotes, then
 * saves them. Two feeds exist: {@link RemoteFeed} reads a price list from a URL or file, and
 * {@link SimulatedMarketFeed} makes small random moves so the demo shows prices changing without one.
 */
public interface PriceFeed {

    /** A short name shown in the sync result, such as "simulated" or the feed's URL. */
    String name();

    /** Quotes for the listings this feed knows about. Unmatched counts rows the feed sent that match no listing. */
    Result fetch(Catalog catalog) throws IOException;

    record Result(List<PriceQuote> quotes, int unmatched) {
    }
}
