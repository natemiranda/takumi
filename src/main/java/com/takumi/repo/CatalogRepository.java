package com.takumi.repo;

import com.takumi.domain.Category;
import com.takumi.domain.Part;
import com.takumi.domain.PartListing;
import com.takumi.domain.Prebuilt;
import com.takumi.domain.PricePoint;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Access to the catalog. Mostly reads; the price sync job is the only writer. Parts come back in catalog order: by category, then by name. */
public interface CatalogRepository {

    /** The categories in part-type order. */
    List<Category> findAllCategories();

    List<Part> findAllParts();

    List<PartListing> findAllListings();

    /** The prebuilt PCs, in a stable order (use case, then name). */
    List<Prebuilt> findAllPrebuilts();

    /** Saves a fresh price and stock for one listing and stamps when it was checked. Used by the price sync job. */
    void updateListing(UUID listingId, BigDecimal price, boolean inStock, Instant checkedAt);

    /** Adds one row to price_history. */
    void addPricePoint(PricePoint point);

    /** A listing's recorded prices, oldest first. Empty until the price sync has changed its price. */
    List<PricePoint> findPriceHistory(UUID listingId);
}
