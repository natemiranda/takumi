package com.takumi;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.takumi.domain.Part;
import com.takumi.domain.PartListing;
import com.takumi.repo.memory.CatalogJson;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Test helpers over the exported JSON: the catalog (via {@link CatalogJson}) and the recorded JavaScript results. */
final class PartLoader {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private PartLoader() {
    }

    static JsonNode readResource(String name) throws IOException {
        try (InputStream in = PartLoader.class.getResourceAsStream("/" + name)) {
            if (in == null) {
                throw new IOException("Missing resource " + name + ". Run tools/export_parity_data.py.");
            }
            return MAPPER.readTree(in);
        }
    }

    /** Parts keyed by the prototype's own id (such as "p-cpu-ryzen-5-7400f"), in catalog order. */
    static Map<String, Part> loadParts() {
        return CatalogJson.load().partsByPrototypeId();
    }

    /** Listings keyed by the prototype's own id, in catalog order. */
    static Map<String, PartListing> loadListings() {
        return CatalogJson.load().listingsByPrototypeId();
    }

    static List<Part> resolve(Map<String, Part> catalog, JsonNode ids) {
        List<Part> parts = new ArrayList<>();
        for (JsonNode id : ids) {
            Part part = catalog.get(id.asText());
            if (part == null) {
                throw new IllegalStateException("Unknown part id " + id.asText());
            }
            parts.add(part);
        }
        return parts;
    }
}
