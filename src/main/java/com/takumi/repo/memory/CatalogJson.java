package com.takumi.repo.memory;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import com.takumi.domain.PowerSupply;
import com.takumi.domain.Retailer;
import com.takumi.domain.Storage;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Reads {@code catalog.json} (exported from the HTML prototype by tools/export_parity_data.py) into
 * domain objects. It lets the server and the tests run without a database. Ids are the UUIDs in the file,
 * the same ones the SQL seed uses.
 */
public final class CatalogJson {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Everything in the file. The maps are keyed by the prototype's own ids, such as "p-cpu-ryzen-5-7400f". */
    public record Loaded(List<Category> categories, Map<String, Part> partsByPrototypeId,
                         Map<String, PartListing> listingsByPrototypeId, Map<String, Prebuilt> prebuiltsByPrototypeId) {

        public List<Prebuilt> prebuilts() {
            return new ArrayList<>(prebuiltsByPrototypeId.values());
        }

        public List<Part> parts() {
            return new ArrayList<>(partsByPrototypeId.values());
        }

        public List<PartListing> listings() {
            return new ArrayList<>(listingsByPrototypeId.values());
        }
    }

    private CatalogJson() {
    }

    /** Loads the catalog.json bundled on the classpath. */
    public static Loaded load() {
        try (InputStream in = CatalogJson.class.getResourceAsStream("/catalog.json")) {
            if (in == null) {
                throw new IOException("catalog.json is not on the classpath. Run tools/export_parity_data.py.");
            }
            return parse(MAPPER.readTree(in));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static Loaded parse(JsonNode catalog) {
        List<Category> categories = new ArrayList<>();
        for (JsonNode c : catalog.get("categories")) {
            categories.add(new Category(PartType.valueOf(c.get("partType").asText()), c.get("name").asText(),
                    c.get("beginnerBlurb").asText()));
        }
        Map<String, Retailer> retailers = new LinkedHashMap<>();
        for (JsonNode r : catalog.get("retailers")) {
            retailers.put(r.get("retailerId").asText(), new Retailer(UUID.fromString(r.get("uuid").asText()),
                    r.get("name").asText(), r.get("baseUrl").asText(), r.get("logoUrl").asText()));
        }
        Map<String, Part> parts = new LinkedHashMap<>();
        Map<String, PartListing> listings = new LinkedHashMap<>();
        for (JsonNode p : catalog.get("parts")) {
            Part part = toPart(p);
            part.describe(p.hasNonNull("blurb") ? p.get("blurb").asText() : null);
            parts.put(p.get("partId").asText(), part);
            for (JsonNode l : p.get("listings")) {
                listings.put(l.get("listingId").asText(), new PartListing(UUID.fromString(l.get("uuid").asText()),
                        UUID.fromString(l.get("partUuid").asText()), retailers.get(l.get("retailerId").asText()),
                        new BigDecimal(l.get("price").asText()), l.get("inStock").asBoolean(),
                        l.get("productUrl").asText(), Instant.parse(l.get("lastCheckedAt").asText())));
            }
        }
        Map<String, Prebuilt> prebuilts = new LinkedHashMap<>();
        for (JsonNode b : catalog.get("prebuilts")) {
            List<Prebuilt.Component> components = new ArrayList<>();
            for (JsonNode c : b.get("components")) {
                components.add(new Prebuilt.Component(UUID.fromString(c.get("partUuid").asText()), c.get("quantity").asInt()));
            }
            prebuilts.put(b.get("prebuiltId").asText(), new Prebuilt(UUID.fromString(b.get("uuid").asText()),
                    b.get("name").asText(), b.get("useCase").asText(), retailers.get(b.get("retailerId").asText()),
                    new BigDecimal(b.get("price").asText()), b.get("productUrl").asText(), components,
                    b.get("summary").asText(), b.get("howItWorks").asText()));
        }
        return new Loaded(categories, parts, listings, prebuilts);
    }

    private static Part toPart(JsonNode n) {
        PartType type = PartType.valueOf(n.get("partType").asText());
        UUID id = UUID.fromString(n.get("uuid").asText());
        String name = n.get("name").asText();
        String brand = n.get("brand").asText();
        Integer score = n.get("performanceScore").isNull() ? null : n.get("performanceScore").asInt();
        JsonNode s = n.get("specs");
        return switch (type) {
            case CPU -> new Cpu(id, name, brand, score, s.get("socket").asText(), s.get("cores").asInt(),
                    s.get("threads").asInt(), s.get("tdpWatts").asInt(), s.get("hasIgpu").asBoolean());
            case GPU -> new Gpu(id, name, brand, score, s.get("vramGb").asInt(), s.get("lengthMm").asInt(),
                    s.get("tdpWatts").asInt(), s.get("recommendedPsuWatts").asInt());
            case MOTHERBOARD -> new Motherboard(id, name, brand, score, s.get("socket").asText(),
                    s.get("chipset").asText(), s.get("formFactor").asText(), s.get("memoryType").asText(),
                    s.get("memorySlots").asInt(), s.get("m2Slots").asInt());
            case MEMORY -> new Memory(id, name, brand, score, s.get("memoryType").asText(),
                    s.get("speedMhz").asInt(), s.get("capacityGb").asInt(), s.get("moduleCount").asInt());
            case STORAGE -> new Storage(id, name, brand, score, s.get("storageType").asText(),
                    s.get("interface").asText(), s.get("capacityGb").asInt());
            case POWER_SUPPLY -> new PowerSupply(id, name, brand, score, s.get("wattage").asInt(),
                    s.get("efficiencyRating").asText(), s.get("formFactor").asText(), s.get("isModular").asBoolean());
            case CASE -> new PcCase(id, name, brand, score, s.get("maxGpuLengthMm").asInt(),
                    s.get("maxCoolerHeightMm").asInt(), strings(s.get("formFactors")));
            case COOLER -> new Cooler(id, name, brand, score, s.get("coolerType").asText(),
                    s.get("heightMm").asInt(), s.get("radiatorMm").asInt(), strings(s.get("sockets")));
            case FAN -> new Fan(id, name, brand, score);
            case MONITOR -> new Monitor(id, name, brand, score);
        };
    }

    private static List<String> strings(JsonNode array) {
        List<String> out = new ArrayList<>();
        array.forEach(item -> out.add(item.asText()));
        return out;
    }
}
