package com.takumi.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.takumi.TickingClock;
import com.takumi.repo.memory.CatalogJson;
import org.junit.Test;

import java.io.InputStream;
import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Replays the 140 recorded scenarios against a running server over real HTTP and compares the JSON
 * answers with what the JavaScript prototype returned. Every field the prototype returned has to be in the
 * server's answer with the same value, so a field dropped or renamed in the JSON mapping fails here. Ids are
 * translated: the prototype's "p-cpu-ryzen-5-7400f" is the part's UUID on the server.
 */
public class HttpParityTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final CatalogJson.Loaded catalog = CatalogJson.load();
    private final Map<String, String> toPrototypeId = new HashMap<>();
    private final Set<String> opsSeen = new HashSet<>();

    @Test
    public void serverAnswersMatchJavaScriptApiOnEveryScenario() throws Exception {
        catalog.partsByPrototypeId().forEach((js, p) -> toPrototypeId.put(p.partId().toString(), js));
        catalog.listingsByPrototypeId().forEach((js, l) -> toPrototypeId.put(l.listingId().toString(), js));

        JsonNode scenarios;
        try (InputStream in = HttpParityTest.class.getResourceAsStream("/service-parity.json")) {
            scenarios = MAPPER.readTree(in).get("scenarios");
        }
        int n = 0;
        for (JsonNode scenario : scenarios) {
            WebApp app = new WebApp(TestServices.fresh(), null, 0);
            app.start();
            try {
                replay(n++, scenario, app.port());
            } finally {
                app.stop();
            }
        }
        assertEquals(140, n);
        assertTrue("ops seen: " + opsSeen, opsSeen.containsAll(List.of("create", "add", "setListing", "remove", "step",
                "rename", "mode", "save", "delete", "options", "cheaper", "cartAddBuild", "cartAdd", "cartQty",
                "cartRemove", "cartGet", "checkout", "redirect", "orderStatus", "listOrders", "listBuilds")));
    }

    private void replay(int index, JsonNode scenario, int port) throws Exception {
        Http http = new Http(port);
        if (scenario.get("signedIn").asBoolean()) {
            http.call("POST", "/api/session/login", "{\"email\":\"demo@takumi.test\",\"password\":\"takumi-demo\"}");
        }
        JsonNode build = null;
        JsonNode cart = null;
        JsonNode order = null;
        JsonNode ops = scenario.get("ops");
        JsonNode results = scenario.get("results");

        for (int i = 0; i < ops.size(); i++) {
            JsonNode s = ops.get(i);
            JsonNode want = results.get(i);
            String op = s.get("op").asText();
            String where = "scenario " + index + " step " + i + " (" + op + ")";
            opsSeen.add(op);
            if (want.has("skipped")) {
                continue;
            }
            String buildId = build == null ? "none" : build.get("buildId").asText();
            HttpResult r;
            switch (op) {
                case "create" -> r = http.call("POST", "/api/builds", s.get("mode").isNull() ? "{}"
                        : "{\"mode\":\"" + s.get("mode").asText() + "\"}");
                case "add" -> {
                    JsonNode body = MAPPER.createObjectNode()
                            .put("partId", uuidOfPart(s.get("partId").asText()));
                    if (!s.get("listingIdx").isNull()) {
                        ((ObjectNode) body).put("listingId", listingUuid(s.get("partId").asText(), s.get("listingIdx").asInt()));
                    }
                    if (!s.get("quantity").isNull()) {
                        ((ObjectNode) body).put("quantity", s.get("quantity").asInt());
                    }
                    r = http.call("POST", "/api/builds/" + buildId + "/parts", body.toString());
                }
                case "setListing" -> {
                    JsonNode row = build.get("parts").get(s.get("idx").asInt());
                    String listing = listingUuid(toPrototypeId.get(row.get("partId").asText()), s.get("listingIdx").asInt());
                    r = http.call("PUT", "/api/builds/" + buildId + "/parts/" + row.get("buildPartId").asText() + "/listing",
                            "{\"listingId\":\"" + listing + "\"}");
                }
                case "remove" -> r = http.call("DELETE", "/api/builds/" + buildId + "/parts/"
                        + build.get("parts").get(s.get("idx").asInt()).get("buildPartId").asText(), null);
                case "step" -> r = http.call("PUT", "/api/builds/" + buildId + "/step", "{\"step\":\"" + s.get("step").asText() + "\"}");
                case "rename" -> r = http.call("PATCH", "/api/builds/" + buildId,
                        MAPPER.createObjectNode().put("name", s.get("name").asText()).toString());
                case "mode" -> r = http.call("PATCH", "/api/builds/" + buildId, "{\"mode\":\"" + s.get("mode").asText() + "\"}");
                case "save" -> r = http.call("POST", "/api/builds/" + buildId + "/save", null);
                case "delete" -> r = http.call("DELETE", "/api/builds/" + buildId, null);
                case "options" -> r = http.call("GET", "/api/builds/" + buildId + "/options/" + s.get("slug").asText(), null);
                case "cheaper" -> r = http.call("GET", "/api/builds/" + buildId + "/cheaper/"
                        + build.get("parts").get(s.get("idx").asInt()).get("partId").asText(), null);
                case "cartAddBuild" -> r = http.call("POST", "/api/cart/builds/" + buildId, null);
                case "cartAdd" -> {
                    ObjectNode body = MAPPER.createObjectNode().put("listingId",
                            listingUuid(s.get("partId").asText(), s.get("listingIdx").asInt()));
                    if (!s.get("quantity").isNull()) {
                        body.put("quantity", s.get("quantity").asInt());
                    }
                    r = http.call("POST", "/api/cart/items", body.toString());
                }
                case "cartQty" -> r = http.call("PUT", "/api/cart/items/" + cart.get("items").get(s.get("idx").asInt()).get("cartItemId").asText(),
                        "{\"quantity\":" + s.get("quantity").asInt() + "}");
                case "cartRemove" -> r = http.call("DELETE", "/api/cart/items/" + cart.get("items").get(s.get("idx").asInt()).get("cartItemId").asText(), null);
                case "cartGet" -> r = http.call("GET", "/api/cart", null);
                case "checkout" -> r = http.call("POST", "/api/orders", null);
                case "redirect" -> r = http.call("POST", "/api/orders/" + order.get("orderId").asText() + "/items/"
                        + order.get("items").get(s.get("idx").asInt()).get("orderItemId").asText() + "/redirect", null);
                case "orderStatus" -> r = http.call("PUT", "/api/orders/" + order.get("orderId").asText() + "/status",
                        "{\"status\":\"" + s.get("status").asText() + "\"}");
                case "listOrders" -> r = http.call("GET", "/api/orders", null);
                case "listBuilds" -> r = http.call("GET", "/api/builds", null);
                default -> throw new IllegalStateException("unknown op " + op);
            }

            if (want.has("error")) {
                JsonNode err = want.get("error");
                assertEquals(where + " status", err.get("status").asInt(), r.status);
                assertEquals(where + " code", err.get("code").asText(), r.json.get("error").get("code").asText());
                assertEquals(where + " message", err.get("message").asText(), r.json.get("error").get("message").asText());
                continue;
            }
            assertTrue(where + ": expected success but got " + r.status + " " + r.json, r.status < 300);

            JsonNode body = r.json;
            switch (op) {
                case "create", "add", "setListing", "remove", "step", "rename", "mode", "save" -> {
                    compare(where, want.get("build"), translate(body));
                    build = body;
                }
                case "delete" -> assertEquals(where, 204, r.status);
                case "options" -> {
                    JsonNode got = translate(body);
                    compare(where, TestServices.usesDatabase() ? inOrderOf(want.get("options"), got) : want.get("options"), got);
                }
                case "cheaper" -> {
                    ArrayNode ids = MAPPER.createArrayNode();
                    body.forEach(p -> ids.add(toPrototypeId.get(p.get("partId").asText())));
                    if (TestServices.usesDatabase()) {
                        // The database lists parts by type then name, so parts tied on price can come back in another order
                        // or swap at the cut-off. Compare the prices of the suggestions.
                        assertEquals(where, bestPrices(want.get("partIds")), bestPrices(ids));
                    } else {
                        compare(where, want.get("partIds"), ids);
                    }
                }
                case "cartAddBuild", "cartAdd", "cartQty", "cartRemove", "cartGet" -> {
                    compare(where, want.get("cart"), translate(body));
                    cart = body;
                }
                case "checkout", "redirect", "orderStatus" -> {
                    compare(where, want.get("order"), translate(body));
                    order = body;
                }
                case "listOrders" -> compare(where, want.get("orders"), translate(body));
                case "listBuilds" -> compare(where, want.get("builds"), translate(body));
                default -> throw new IllegalStateException(op);
            }
        }
    }

    // ----- Id helpers -----

    private String uuidOfPart(String prototypeId) {
        return catalog.partsByPrototypeId().get(prototypeId).partId().toString();
    }

    private String listingUuid(String partPrototypeId, int index) {
        UUID partId = catalog.partsByPrototypeId().get(partPrototypeId).partId();
        return catalog.listings().stream().filter(l -> l.partId().equals(partId)).toList().get(index).listingId().toString();
    }

    /** A copy of the JSON with every part and listing UUID replaced by the prototype's id for it. */
    private JsonNode translate(JsonNode node) {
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

    /** The expected options list, reordered to follow the order the server returned. Only used with a database. */
    private JsonNode inOrderOf(JsonNode wantOptions, JsonNode got) {
        ObjectNode out = wantOptions.deepCopy();
        ArrayNode sorted = MAPPER.createArrayNode();
        for (JsonNode g : got.get("options")) {
            for (JsonNode w : wantOptions.get("options")) {
                if (w.get("partId").asText().equals(g.get("partId").asText())) {
                    sorted.add(w);
                }
            }
        }
        out.set("options", sorted);
        return out;
    }

    private java.util.List<java.math.BigDecimal> bestPrices(JsonNode ids) throws Exception {
        java.util.Map<String, java.math.BigDecimal> best = new java.util.HashMap<>();
        for (JsonNode part : MAPPER.readTree(HttpParityTest.class.getResourceAsStream("/catalog.json")).get("parts")) {
            java.util.List<JsonNode> all = new java.util.ArrayList<>();
            part.get("listings").forEach(all::add);
            java.util.List<JsonNode> open = all.stream().filter(l -> l.get("inStock").asBoolean()).toList();
            best.put(part.get("partId").asText(), (open.isEmpty() ? all : open).stream()
                    .map(l -> l.get("price").decimalValue()).min(java.math.BigDecimal::compareTo).orElseThrow());
        }
        java.util.List<java.math.BigDecimal> out = new java.util.ArrayList<>();
        ids.forEach(id -> out.add(best.get(id.asText())));
        return out;
    }

    /** Every field in {@code want} must be in {@code got} with an equal value. Extra fields in {@code got} are allowed. */
    private void compare(String path, JsonNode want, JsonNode got) {
        if (want.isNull()) {
            assertTrue(path + " expected null, got " + got, got == null || got.isNull());
            return;
        }
        assertTrue(path + " is missing", got != null && !got.isNull());
        if (want.isObject()) {
            assertTrue(path + " expected an object, got " + got, got.isObject());
            for (Iterator<String> it = want.fieldNames(); it.hasNext(); ) {
                String key = it.next();
                assertTrue(path + "." + key + " is missing from " + got, got.has(key));
                compare(path + "." + key, want.get(key), got.get(key));
            }
        } else if (want.isArray()) {
            assertTrue(path + " expected an array, got " + got, got.isArray());
            assertEquals(path + " length", want.size(), got.size());
            for (int i = 0; i < want.size(); i++) {
                compare(path + "[" + i + "]", want.get(i), got.get(i));
            }
        } else if (want.isNumber()) {
            assertTrue(path + " expected a number, got " + got, got.isNumber());
            assertEquals(path + " expected " + want + " got " + got, 0, want.decimalValue().compareTo(got.decimalValue()));
        } else if (want.asText().startsWith("bp-")) {
            // The prototype's own build-part ids. The server has UUIDs, so only check there is one.
            assertTrue(path + " expected a build part id", got.isTextual());
        } else if (path.endsWith(".type") && want.asText().equals("INFO") && got.asText().equals("DUPLICATE_PART")) {
            // The prototype labels the cart's duplicate-part note INFO. The server gives it its own type.
        } else {
            assertEquals(path, want.asText(), got.asText());
        }
    }

    // ----- A client that keeps its cookies -----

    private record HttpResult(int status, JsonNode json) {
    }

    private static final class Http {
        private final HttpClient client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
        private final int port;

        Http(int port) {
            this.port = port;
        }

        HttpResult call(String method, String path, String body) throws Exception {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
            b.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
            HttpResponse<String> res = client.send(b.build(), HttpResponse.BodyHandlers.ofString());
            JsonNode json = res.body().isEmpty() ? null : MAPPER.readTree(res.body());
            return new HttpResult(res.statusCode(), json);
        }
    }
}
