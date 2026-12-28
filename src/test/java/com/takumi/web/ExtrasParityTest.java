package com.takumi.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.takumi.TickingClock;
import org.junit.Test;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.takumi.web.TestHttp.MAPPER;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Replays the recorded prebuilt, cart-with-prebuilt, checkout, search and price-history scenarios over real
 * HTTP. Price history is made up on both sides with different numbers, so it is checked by shape.
 */
public class ExtrasParityTest {

    private final ParityKit kit = new ParityKit();

    @Test
    public void prebuiltsSearchAndHistoryMatchThePrototype() throws Exception {
        JsonNode scenarios = ParityKit.scenarios("/extras-parity.json");
        int n = 0;
        for (JsonNode scenario : scenarios) {
            WebApp app = new WebApp(TestServices.fresh(), null, 0);
            app.start();
            try {
                replay(scenario, new TestHttp(app.port()));
            } finally {
                app.stop();
            }
            n++;
        }
        assertEquals(10, n);
    }

    private void replay(JsonNode scenario, TestHttp http) throws Exception {
        JsonNode cart = null, order = null;
        JsonNode ops = scenario.get("ops"), results = scenario.get("results");
        for (int i = 0; i < ops.size(); i++) {
            JsonNode s = ops.get(i), want = results.get(i);
            String op = s.get("op").asText();
            String where = scenario.get("name").asText() + " step " + i + " (" + op + ")";
            TestHttp.Result r;
            switch (op) {
                case "login" -> r = http.call("POST", "/api/session/login",
                        "{\"email\":\"demo@takumi.test\",\"password\":\"" + Services.DEMO_PASSWORD + "\"}");
                case "listPrebuilts" -> {
                    JsonNode f = s.has("filter") ? s.get("filter") : MAPPER.createObjectNode();
                    StringBuilder q = new StringBuilder("/api/prebuilts?");
                    if (f.has("useCase")) {
                        q.append("useCase=").append(URLEncoder.encode(f.get("useCase").asText(), StandardCharsets.UTF_8)).append('&');
                    }
                    if (f.has("maxPrice")) {
                        q.append("maxPrice=").append(f.get("maxPrice").asText());
                    }
                    r = http.call("GET", q.toString(), null);
                }
                case "getPrebuilt" -> r = http.call("GET", "/api/prebuilts/" + prebuiltId(http, nameOrNull(s)), null);
                case "comparePrebuilts" -> {
                    ArrayNode ids = MAPPER.createArrayNode();
                    for (JsonNode name : s.get("names")) {
                        ids.add(prebuiltId(http, name.asText()));
                    }
                    r = http.call("POST", "/api/prebuilts/compare", MAPPER.createObjectNode().set("ids", ids).toString());
                }
                case "cartAddPrebuilt" -> r = http.call("POST", "/api/cart/prebuilts/" + prebuiltId(http, nameOrNull(s)), null);
                case "cartAdd" -> {
                    ObjectNode body = MAPPER.createObjectNode().put("listingId", kit.listingUuid(s.get("partId").asText(), s.get("listingIdx").asInt()));
                    if (!s.get("quantity").isNull()) {
                        body.put("quantity", s.get("quantity").asInt());
                    }
                    r = http.call("POST", "/api/cart/items", body.toString());
                }
                case "cartQty" -> r = http.call("PUT", "/api/cart/items/" + cart.get("items").get(s.get("idx").asInt()).get("cartItemId").asText(),
                        "{\"quantity\":" + s.get("quantity").asInt() + "}");
                case "cartRemove" -> r = http.call("DELETE", "/api/cart/items/" + cart.get("items").get(s.get("idx").asInt()).get("cartItemId").asText(), null);
                case "getCart" -> r = http.call("GET", "/api/cart", null);
                case "checkout" -> r = http.call("POST", "/api/orders", null);
                case "redirect" -> r = http.call("POST", "/api/orders/" + order.get("orderId").asText() + "/items/"
                        + order.get("items").get(s.get("idx").asInt()).get("orderItemId").asText() + "/redirect", null);
                case "search" -> r = http.call("GET", "/api/search?q=" + URLEncoder.encode(s.get("q").asText(), StandardCharsets.UTF_8), null);
                case "priceHistory" -> {
                    String id = s.get("partId").asText();
                    r = http.call("GET", "/api/parts/" + (kit.catalog.partsByPrototypeId().containsKey(id) ? kit.partUuid(id) : UUID.randomUUID())
                            + "/price-history", null);
                }
                default -> throw new IllegalStateException(op);
            }
            if (ParityKit.checkError(where, want, r)) {
                continue;
            }
            ParityKit.assertSuccess(where, r);
            JsonNode g = r.json();
            if (want.has("prebuilts")) {
                boolean list = op.equals("listPrebuilts");
                ParityKit.compare(where, list ? byName(want.get("prebuilts")) : want.get("prebuilts"), prebuilts(g, list));
            } else if (want.has("prebuilt")) {
                ParityKit.compare(where, want.get("prebuilt"), prebuilt(g));
            } else if (want.has("cart")) {
                ParityKit.compare(where, want.get("cart"), cartSummary(g));
                cart = g;
            } else if (want.has("order")) {
                ParityKit.compare(where, want.get("order"), orderSummary(g));
                order = g;
            } else if (want.has("search")) {
                search(where, want.get("search"), g);
            } else if (want.has("history")) {
                history(where, want.get("history"), g);
            }
        }
    }

    private static String nameOrNull(JsonNode s) {
        return s.get("name").isNull() ? null : s.get("name").asText();
    }

    /** The id of the named prebuilt, or a random id for an unknown or missing name. */
    private String prebuiltId(TestHttp http, String name) throws Exception {
        if (name != null) {
            for (JsonNode p : http.call("GET", "/api/prebuilts", null).json()) {
                if (p.get("name").asText().equals(name)) {
                    return p.get("prebuiltId").asText();
                }
            }
        }
        return UUID.randomUUID().toString();
    }

    private JsonNode prebuilt(JsonNode p) {
        ArrayNode parts = MAPPER.createArrayNode();
        p.get("components").forEach(c -> parts.add(MAPPER.createObjectNode()
                .put("partId", kit.prototypeId(c.get("part").get("partId").asText())).put("quantity", c.get("quantity").asInt())));
        ObjectNode out = MAPPER.createObjectNode();
        for (String f : List.of("name", "useCase", "retailerName", "productUrl", "tier")) {
            out.set(f, p.get(f));
        }
        out.set("price", p.get("price"));
        out.set("parts", parts);
        return out;
    }

    private static JsonNode byName(JsonNode list) {
        List<JsonNode> items = new ArrayList<>();
        list.forEach(items::add);
        items.sort((a, b) -> a.get("name").asText().compareTo(b.get("name").asText()));
        ArrayNode out = MAPPER.createArrayNode();
        items.forEach(out::add);
        return out;
    }

    /** The list order differs between the prototype and a database, so a list is compared by name. */
    private JsonNode prebuilts(JsonNode list, boolean byName) {
        List<JsonNode> items = new ArrayList<>();
        list.forEach(p -> items.add(prebuilt(p)));
        if (byName) {
            items.sort((a, b) -> a.get("name").asText().compareTo(b.get("name").asText()));
        }
        ArrayNode out = MAPPER.createArrayNode();
        items.forEach(out::add);
        return out;
    }

    private JsonNode cartSummary(JsonNode c) {
        ObjectNode out = MAPPER.createObjectNode();
        out.set("itemCount", c.get("itemCount"));
        out.set("subtotal", c.get("subtotal"));
        out.set("tier", c.get("tier"));
        out.set("hasParts", c.get("hasParts"));
        ArrayNode types = MAPPER.createArrayNode(), items = MAPPER.createArrayNode();
        c.get("issues").forEach(i -> types.add(i.get("type").asText().equals("DUPLICATE_PART") ? "INFO" : i.get("type").asText()));
        out.set("issueTypes", types);
        for (JsonNode i : c.get("items")) {
            ObjectNode item = MAPPER.createObjectNode().put("kind", i.get("kind").asText());
            if (i.get("kind").asText().equals("PREBUILT")) {
                item.put("name", i.get("prebuilt").get("name").asText());
            } else {
                item.put("partId", kit.prototypeId(i.get("partId").asText()));
            }
            for (String f : List.of("quantity", "unitPrice", "lineTotal", "retailerName")) {
                item.set(f, i.get(f));
            }
            items.add(item);
        }
        out.set("items", items);
        return out;
    }

    private JsonNode orderSummary(JsonNode o) {
        ObjectNode out = MAPPER.createObjectNode();
        out.set("status", o.get("status"));
        out.set("total", o.get("total"));
        ArrayNode items = MAPPER.createArrayNode();
        for (JsonNode i : o.get("items")) {
            ObjectNode item = MAPPER.createObjectNode();
            for (String f : List.of("name", "unitPrice", "quantity", "lineTotal", "retailerName", "retailerUrl")) {
                item.set(f, i.get(f));
            }
            item.put("isPrebuilt", !i.get("prebuiltId").isNull());
            item.put("redirected", i.get("redirected").asBoolean());
            items.add(item);
        }
        out.set("items", items);
        return out;
    }

    private void search(String where, JsonNode want, JsonNode got) {
        List<String> partIds = new ArrayList<>();
        got.get("parts").forEach(p -> partIds.add(kit.prototypeId(p.get("partId").asText())));
        java.util.Collections.sort(partIds);
        assertEquals(where + " parts", ParityKit.sorted(want.get("parts")), partIds);
        assertEquals(where + " brands", ParityKit.sorted(want.get("brands")), ParityKit.sorted(got.get("brands")));
        List<String> names = new ArrayList<>(), titles = new ArrayList<>();
        got.get("prebuilts").forEach(p -> names.add(p.get("name").asText()));
        got.get("posts").forEach(p -> titles.add(p.get("title").asText()));
        java.util.Collections.sort(names);
        java.util.Collections.sort(titles);
        assertEquals(where + " prebuilts", ParityKit.sorted(want.get("prebuilts")), names);
        assertEquals(where + " posts", ParityKit.sorted(want.get("posts")), titles);
    }

    private void history(String where, JsonNode want, JsonNode got) {
        JsonNode points = got.get("points");
        assertEquals(where + " count", want.get("count").asInt(), points.size());
        assertEquals(where + " current", 0, want.get("current").decimalValue().compareTo(got.get("current").decimalValue()));
        assertEquals(where + " last point is today's price", 0,
                got.get("current").decimalValue().compareTo(points.get(points.size() - 1).get("price").decimalValue()));
        java.math.BigDecimal min = null, max = null;
        for (JsonNode p : points) {
            java.math.BigDecimal v = p.get("price").decimalValue();
            assertTrue(where + " price is positive", v.signum() > 0);
            min = min == null || v.compareTo(min) < 0 ? v : min;
            max = max == null || v.compareTo(max) > 0 ? v : max;
        }
        assertEquals(where + " low", 0, min.compareTo(got.get("low").decimalValue()));
        assertEquals(where + " high", 0, max.compareTo(got.get("high").decimalValue()));
        // The series stays within about 10 percent of today's price, like the prototype's.
        double current = got.get("current").decimalValue().doubleValue();
        assertTrue(where + " stays near the current price",
                min.doubleValue() >= current * 0.85 - 1 && max.doubleValue() <= current * 1.15 + 1);
    }
}
