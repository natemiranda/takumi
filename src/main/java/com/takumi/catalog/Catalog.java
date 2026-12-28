package com.takumi.catalog;

import com.takumi.domain.Category;
import com.takumi.domain.Part;
import com.takumi.domain.PartListing;
import com.takumi.domain.PartType;
import com.takumi.domain.Prebuilt;
import com.takumi.repo.CatalogRepository;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The whole catalog held in memory. It is small (a few hundred rows) and read on every build and cart
 * view, so it is loaded once and the services look parts and listings up here. Call {@link #reload()}
 * after the price sync changes listings.
 */
public final class Catalog {

    private final CatalogRepository repository;
    private List<Category> categories = List.of();
    private List<Part> parts = List.of();
    private Map<UUID, Part> partsById = Map.of();
    private Map<UUID, PartListing> listingsById = Map.of();
    private Map<UUID, List<PartListing>> listingsByPart = Map.of();
    private Map<UUID, PartListing> best = Map.of();
    private List<Prebuilt> prebuilts = List.of();

    public Catalog(CatalogRepository repository) {
        this.repository = repository;
        reload();
    }

    public void reload() {
        this.categories = List.copyOf(repository.findAllCategories());
        List<Part> loadedParts = List.copyOf(repository.findAllParts());
        Map<UUID, Part> byId = new HashMap<>();
        loadedParts.forEach(p -> byId.put(p.partId(), p));

        Map<UUID, PartListing> listings = new HashMap<>();
        Map<UUID, List<PartListing>> perPart = new HashMap<>();
        for (PartListing listing : repository.findAllListings()) {
            listings.put(listing.listingId(), listing);
            perPart.computeIfAbsent(listing.partId(), k -> new ArrayList<>()).add(listing);
        }
        Map<UUID, PartListing> bestByPart = new HashMap<>();
        perPart.forEach((partId, all) -> bestByPart.put(partId, pickBest(all)));

        this.parts = loadedParts;
        this.partsById = byId;
        this.listingsById = listings;
        this.listingsByPart = perPart;
        this.best = bestByPart;
        this.prebuilts = List.copyOf(repository.findAllPrebuilts());
    }

    /** The cheapest listing that is in stock. If none is in stock, the cheapest listing. The first wins a tie. */
    private static PartListing pickBest(List<PartListing> all) {
        List<PartListing> open = all.stream().filter(PartListing::inStock).toList();
        List<PartListing> pool = open.isEmpty() ? all : open;
        PartListing winner = pool.get(0);
        for (PartListing candidate : pool) {
            if (candidate.price().compareTo(winner.price()) < 0) {
                winner = candidate;
            }
        }
        return winner;
    }

    public List<Category> categories() {
        return categories;
    }

    /** The category with this slug, or null. */
    public Category category(String slug) {
        return categories.stream().filter(c -> c.slug().equals(slug)).findFirst().orElse(null);
    }

    public List<Part> parts() {
        return parts;
    }

    public List<Part> parts(PartType type) {
        return parts.stream().filter(p -> p.type() == type).toList();
    }

    /** The part, or null if there is no such part. */
    public Part part(UUID partId) {
        return partsById.get(partId);
    }

    /** The listing, or null if there is no such listing. */
    public PartListing listing(UUID listingId) {
        return listingsById.get(listingId);
    }

    public List<PartListing> listings(UUID partId) {
        return listingsByPart.getOrDefault(partId, List.of());
    }

    public List<Prebuilt> prebuilts() {
        return prebuilts;
    }

    /** The prebuilt, or null if there is no such prebuilt. */
    public Prebuilt prebuilt(UUID prebuiltId) {
        return prebuilts.stream().filter(p -> p.prebuiltId().equals(prebuiltId)).findFirst().orElse(null);
    }

    public PartListing bestListing(Part part) {
        return best.get(part.partId());
    }
}
