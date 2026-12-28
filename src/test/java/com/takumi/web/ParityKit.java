package com.takumi.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.takumi.domain.PartListing;
import com.takumi.repo.memory.CatalogJson;

import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.takumi.web.TestHttp.MAPPER;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Shared pieces of the replay tests: reading recorded data, translating ids, and comparing JSON. */
final class ParityKit {

    final CatalogJson.Loaded catalog = CatalogJson.load();
    private final Map<String, String> toPrototypeId = new HashMap<>();

    ParityKit() {
        catalog.partsByPrototypeId().forEach((js, p) -> toPrototypeId.put(p.partId().toString(), js));
        catalog.listingsByPrototypeId().forEach((js, l) -> toPrototypeId.put(l.listingId().toString(), js));
    }

    static JsonNode scenarios(String resource) throws Exception {
        try (InputStream in = ParityKit.class.getResourceAsStream(resource)) {
            return MAPPER.readTree(in).get("scenarios");
        }
    }

    String partUuid(String prototypePartId) {
        return catalog.partsByPrototypeId().get(prototypePartId).partId().toString();
    }

    String listingUuid(String prototypePartId, int index) {
        UUID partId = catalog.partsByPrototypeId().get(prototypePartId).partId();
        List<PartListing> listings = catalog.listings().stream().filter(l -> l.partId().equals(partId)).toList();
        return listings.get(index).listingId().toString();
    }

    String prototypeId(String uuid) {
        return toPrototypeId.getOrDefault(uuid, uuid);
    }

    /** True when the recorded step is an error: checks status, code and message, and returns true. */
    static boolean checkError(String where, JsonNode want, TestHttp.Result r) {
        if (!want.has("error")) {
            return false;
        }
        JsonNode err = want.get("error");
        assertEquals(where + " status", err.get("status").asInt(), r.status());
        assertEquals(where + " code", err.get("code").asText(), r.json().get("error").get("code").asText());
        assertEquals(where + " message", err.get("message").asText(), r.json().get("error").get("message").asText());
        return true;
    }

    static void assertSuccess(String where, TestHttp.Result r) {
        assertTrue(where + ": expected success but got " + r.status() + " " + r.json(), r.status() < 300);
    }

    /** A copy of the JSON with every part and listing UUID replaced by the prototype's id for it. */
    JsonNode translate(JsonNode node) {
        if (node.isTextual()) {
            String mapped = toPrototypeId.get(node.asText());
            return mapped == null ? node : MAPPER.getNodeFactory().textNode(mapped);
        }
        if (node.isObject()) {
            ObjectNode out = MAPPER.createObjectNode();
            node.fields().forEachRemaining(e -> out.set(e.getKey(), translate(e.getValue())));
            return out;
        }
        if (node.isArray()) {
            ArrayNode out = MAPPER.createArrayNode();
            node.forEach(x -> out.add(translate(x)));
            return out;
        }
        return node;
    }

    /** Every field in {@code want} must be in {@code got} with an equal value. Extra fields in {@code got} are allowed. */
    static void compare(String path, JsonNode want, JsonNode got) {
        if (want.isNull()) {
            assertTrue(path + " expected null, got " + got, got == null || got.isNull());
            return;
        }
        assertTrue(path + " is missing", got != null && !got.isNull());
        if (want.isObject()) {
            assertTrue(path + " expected an object, got " + got, got.isObject());
            want.fieldNames().forEachRemaining(key -> {
                assertTrue(path + "." + key + " is missing from " + got, got.has(key));
                compare(path + "." + key, want.get(key), got.get(key));
            });
        } else if (want.isArray()) {
            assertTrue(path + " expected an array, got " + got, got.isArray());
            assertEquals(path + " length", want.size(), got.size());
            for (int i = 0; i < want.size(); i++) {
                compare(path + "[" + i + "]", want.get(i), got.get(i));
            }
        } else if (want.isNumber()) {
            assertTrue(path + " expected a number, got " + got, got.isNumber());
            assertEquals(path + " expected " + want + " got " + got, 0, want.decimalValue().compareTo(got.decimalValue()));
        } else {
            assertEquals(path, want.asText(), got.asText());
        }
    }

    static List<String> sorted(JsonNode array) {
        List<String> out = new java.util.ArrayList<>();
        array.forEach(x -> out.add(x.asText()));
        java.util.Collections.sort(out);
        return out;
    }
}
