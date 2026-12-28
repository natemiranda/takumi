package com.takumi.repo.jdbc;

import com.takumi.domain.Category;
import com.takumi.domain.Cooler;
import com.takumi.domain.Cpu;
import com.takumi.domain.Fan;
import com.takumi.domain.Gpu;
import com.takumi.domain.Memory;
import com.takumi.domain.Monitor;
import com.takumi.domain.Motherboard;
import com.takumi.domain.Part;
import com.takumi.domain.PartListing;
import com.takumi.domain.PartType;
import com.takumi.domain.PcCase;
import com.takumi.domain.Prebuilt;
import com.takumi.domain.PricePoint;
import com.takumi.domain.PowerSupply;
import com.takumi.domain.Retailer;
import com.takumi.domain.Storage;
import com.takumi.repo.CatalogRepository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.time.Instant;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;

import static com.takumi.repo.jdbc.JdbcSession.integer;
import static com.takumi.repo.jdbc.JdbcSession.strings;
import static com.takumi.repo.jdbc.JdbcSession.uuid;

/** Reads the catalog, and saves what the price sync job finds. One query joins a part with its subclass spec table, so no part needs a second query. */
public final class JdbcCatalogRepository implements CatalogRepository {

    private final JdbcSession session;

    public JdbcCatalogRepository(JdbcSession session) {
        this.session = session;
    }

    @Override
    public List<Category> findAllCategories() {
        return session.query(Sql.ALL_CATEGORIES, rs -> {
            PartType type = PartType.bySlug(rs.getString("slug"));
            return new Category(type, rs.getString("name"), rs.getString("beginner_blurb"));
        }).stream().sorted(java.util.Comparator.comparing(Category::type)).toList();
    }

    @Override
    public List<Part> findAllParts() {
        return session.query(Sql.ALL_PARTS, rs -> {
            Part part = toPart(rs);
            part.describe(rs.getString("blurb"));
            return part;
        });
    }

    @Override
    public void updateListing(UUID listingId, BigDecimal price, boolean inStock, Instant checkedAt) {
        session.update(Sql.UPDATE_LISTING, price, inStock, checkedAt, listingId);
    }

    @Override
    public void addPricePoint(PricePoint point) {
        session.update(Sql.INSERT_PRICE_POINT, point.listingId(), point.recordedAt(), point.price());
    }

    @Override
    public List<PricePoint> findPriceHistory(UUID listingId) {
        return session.query(Sql.PRICE_HISTORY, rs -> new PricePoint(uuid(rs, "listing_id"),
                JdbcSession.instant(rs, "recorded_at"), rs.getBigDecimal("price")), listingId);
    }

    @Override
    public List<PartListing> findAllListings() {
        return session.query(Sql.ALL_LISTINGS, rs -> new PartListing(
                uuid(rs, "listing_id"), uuid(rs, "part_id"),
                new Retailer(uuid(rs, "retailer_id"), rs.getString("retailer_name"), rs.getString("base_url"),
                        rs.getString("logo_url")),
                rs.getBigDecimal("price"), rs.getBoolean("in_stock"), rs.getString("product_url"),
                JdbcSession.instant(rs, "last_checked_at")));
    }

    @Override
    public List<Prebuilt> findAllPrebuilts() {
        java.util.Map<UUID, List<Prebuilt.Component>> components = new java.util.HashMap<>();
        session.query(Sql.ALL_PREBUILT_COMPONENTS, rs -> {
            components.computeIfAbsent(uuid(rs, "prebuilt_id"), k -> new java.util.ArrayList<>())
                    .add(new Prebuilt.Component(uuid(rs, "part_id"), rs.getInt("quantity")));
            return null;
        });
        return session.query(Sql.ALL_PREBUILTS, rs -> new Prebuilt(uuid(rs, "prebuilt_id"), rs.getString("name"),
                rs.getString("use_case"),
                new Retailer(uuid(rs, "retailer_id"), rs.getString("retailer_name"), rs.getString("base_url"),
                        rs.getString("logo_url")),
                rs.getBigDecimal("price"), rs.getString("product_url"),
                components.getOrDefault(uuid(rs, "prebuilt_id"), List.of()),
                rs.getString("summary"), rs.getString("how_it_works")));
    }

    private static Part toPart(ResultSet rs) throws SQLException {
        UUID id = uuid(rs, "part_id");
        String name = rs.getString("name");
        String brand = rs.getString("brand");
        Integer score = integer(rs, "performance_score");
        return switch (PartType.valueOf(rs.getString("part_type"))) {
            case CPU -> new Cpu(id, name, brand, score, rs.getString("cpu_socket"), rs.getInt("cores"),
                    rs.getInt("threads"), rs.getInt("cpu_tdp"), rs.getBoolean("has_igpu"));
            case GPU -> new Gpu(id, name, brand, score, rs.getInt("vram_gb"), rs.getInt("gpu_length"),
                    rs.getInt("gpu_tdp"), rs.getInt("rec_psu_watts"));
            case MOTHERBOARD -> new Motherboard(id, name, brand, score, rs.getString("mb_socket"),
                    rs.getString("chipset"), rs.getString("mb_form_factor"), rs.getString("mb_memory_type"),
                    rs.getInt("memory_slots"), rs.getInt("m2_slots"));
            case MEMORY -> new Memory(id, name, brand, score, rs.getString("ram_memory_type"), rs.getInt("speed_mhz"),
                    rs.getInt("ram_gb"), rs.getInt("module_count"));
            case STORAGE -> new Storage(id, name, brand, score, rs.getString("storage_type"),
                    rs.getString("storage_interface"), rs.getInt("storage_gb"));
            case POWER_SUPPLY -> new PowerSupply(id, name, brand, score, rs.getInt("wattage"),
                    rs.getString("efficiency"), rs.getString("psu_form_factor"), rs.getBoolean("is_modular"));
            case CASE -> new PcCase(id, name, brand, score, rs.getInt("max_gpu_mm"), rs.getInt("max_cooler_mm"),
                    strings(rs, "case_form_factors"));
            case COOLER -> new Cooler(id, name, brand, score, rs.getString("cooler_type"), rs.getInt("cooler_height"),
                    rs.getInt("radiator_mm"), strings(rs, "cooler_sockets"));
            case FAN -> new Fan(id, name, brand, score);
            case MONITOR -> new Monitor(id, name, brand, score);
        };
    }
}
