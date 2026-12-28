package com.takumi;

import com.fasterxml.jackson.databind.JsonNode;
import com.takumi.build.BuildMode;
import com.takumi.build.BuildService;
import com.takumi.build.BuildView;
import com.takumi.cart.CartService;
import com.takumi.cart.CartView;
import com.takumi.catalog.Catalog;
import com.takumi.domain.Part;
import com.takumi.domain.PartListing;
import com.takumi.domain.PartType;
import com.takumi.domain.User;
import com.takumi.engine.BuildIssue;
import com.takumi.engine.IssueType;
import com.takumi.engine.OptimizationEngine;
import com.takumi.flow.BuildStep;
import com.takumi.flow.GuidedFlow;
import com.takumi.order.OrderService;
import com.takumi.order.OrderStatus;
import com.takumi.order.OrderView;
import com.takumi.repo.BuildRepository;
import com.takumi.repo.CartRepository;
import com.takumi.repo.CatalogRepository;
import com.takumi.repo.OrderRepository;
import com.takumi.repo.Transactions;
import com.takumi.repo.UserRepository;
import com.takumi.repo.memory.InMemoryRepositories;
import com.takumi.service.ServiceException;
import org.junit.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Replays 140 scenarios that were first run through the JavaScript prototype's Api (see
 * tools/export_parity_data.py) against the Java services, and requires every step to give the same
 * result: the same build, cart or order contents, the same issues and messages, and the same error
 * status, code and message when a step fails.
 */
public class ServiceParityTest {

    private final Map<String, Part> partsByJsId = new java.util.LinkedHashMap<>();
    private final Map<UUID, String> partJsIds = new HashMap<>();
    private final Map<String, PartListing> listingsByJsId = new java.util.LinkedHashMap<>();
    private final Map<UUID, String> listingJsIds = new HashMap<>();
    private final Map<String, List<UUID>> listingsOfPart = new HashMap<>();

    private final Set<String> opsSeen = new HashSet<>();
    private final Set<String> errorsSeen = new HashSet<>();
    private final Set<IssueType> issueTypesSeen = new HashSet<>();

    @Test
    public void javaServicesMatchJavaScriptApiOnEveryScenario() throws Exception {
        partsByJsId.putAll(PartLoader.loadParts());
        partsByJsId.forEach((js, p) -> partJsIds.put(p.partId(), js));
        PartLoader.loadListings().forEach((js, l) -> {
            listingsByJsId.put(js, l);
            listingJsIds.put(l.listingId(), js);
        });
        for (JsonNode node : PartLoader.readResource("catalog.json").get("parts")) {
            List<UUID> ids = new ArrayList<>();
            node.get("listings").forEach(l -> ids.add(UUID.fromString(l.get("uuid").asText())));
            listingsOfPart.put(node.get("partId").asText(), ids);
        }

        JsonNode scenarios = PartLoader.readResource("service-parity.json").get("scenarios");
        assertEquals(140, scenarios.size());
        int n = 0;
        for (JsonNode scenario : scenarios) {
            replay(n++, scenario);
        }

        for (String op : List.of("create", "add", "setListing", "remove", "step", "rename", "mode", "save", "delete",
                "options", "cheaper", "cartAddBuild", "cartAdd", "cartQty", "cartRemove", "cartGet", "checkout",
                "redirect", "orderStatus", "listOrders", "listBuilds")) {
            assertTrue("scenarios never ran op " + op + " (ran " + opsSeen + ")", opsSeen.contains(op));
        }
        for (String code : List.of("STEP_LOCKED", "SIGN_IN_REQUIRED", "NOT_FOUND", "BLOCKING_ISSUES", "EMPTY_CART",
                "BAD_STATUS")) {
            assertTrue("scenarios never produced error " + code + " (saw " + errorsSeen + ")", errorsSeen.contains(code));
        }
        assertTrue("issue types seen " + issueTypesSeen, issueTypesSeen.containsAll(
                List.of(IssueType.OUT_OF_STOCK, IssueType.BETTER_PRICE, IssueType.BETTER_VALUE,
                        IssueType.SOCKET_MISMATCH)));
    }

    private void replay(int index, JsonNode scenario) throws Exception {
        Wiring db = wire();
        UUID user = UUID.randomUUID();
        try {
            replayWith(db, user, index, scenario);
        } finally {
            cleanUp(user);
        }
    }

    /** The repositories a run uses. Subclasses supply other implementations, such as the JDBC ones. */
    public record Wiring(CatalogRepository catalog, UserRepository users, BuildRepository builds,
                            CartRepository carts, OrderRepository orders, Transactions transactions) {
    }

    protected Wiring wire() {
        InMemoryRepositories db = new InMemoryRepositories(new ArrayList<>(partsByJsId.values()),
                new ArrayList<>(listingsByJsId.values()));
        return new Wiring(db.catalog, db.users, db.builds, db.carts, db.orders, db.transactions);
    }

    /** Removes what a scenario left behind. Nothing to do in memory. */
    protected void cleanUp(UUID user) {
    }

    private void replayWith(Wiring db, UUID user, int index, JsonNode scenario) throws Exception {
        TickingClock clock = new TickingClock();
        Catalog catalog = new Catalog(db.catalog());
        OptimizationEngine engine = new OptimizationEngine();
        BuildService builds = new BuildService(catalog, db.builds(), db.users(), engine, new GuidedFlow(), clock);
        CartService carts = new CartService(catalog, db.carts(), builds, engine, clock);
        OrderService orders = new OrderService(catalog, carts, db.orders(), db.users(), db.transactions(), clock);

        boolean signedIn = scenario.get("signedIn").asBoolean();
        db.users().save(signedIn ? new User(user, "demo@takumi.test", "Demo", "EXPERIENCED")
                : new User(user, null, "Guest", null));

        BuildView build = null;
        CartView cart = null;
        OrderView order = null;
        JsonNode ops = scenario.get("ops");
        JsonNode results = scenario.get("results");
        assertEquals(ops.size(), results.size());

        for (int i = 0; i < ops.size(); i++) {
            JsonNode s = ops.get(i);
            JsonNode want = results.get(i);
            String op = s.get("op").asText();
            String where = "scenario " + index + " step " + i + " (" + op + ")";
            opsSeen.add(op);

            if (want.has("skipped")) {
                continue; // the JavaScript run had no target for this step
            }
            try {
                switch (op) {
                    case "create" -> {
                        build = builds.createBuild(user, s.get("mode").isNull() ? null
                                : BuildMode.valueOf(s.get("mode").asText()));
                        assertBuild(where, want.get("build"), build);
                    }
                    case "add" -> {
                        build = builds.addPart(user, build.buildId(), partsByJsId.get(s.get("partId").asText()).partId(),
                                listingFor(s.get("partId").asText(), s.get("listingIdx")),
                                s.get("quantity").isNull() ? null : s.get("quantity").asInt());
                        assertBuild(where, want.get("build"), build);
                    }
                    case "setListing" -> {
                        BuildView.Row row = build.parts().get(s.get("idx").asInt());
                        build = builds.setListing(user, build.buildId(), row.buildPartId(),
                                listingOf(row.part(), s.get("listingIdx").asInt()));
                        assertBuild(where, want.get("build"), build);
                    }
                    case "remove" -> {
                        build = builds.removePart(user, build.buildId(), build.parts().get(s.get("idx").asInt()).buildPartId());
                        assertBuild(where, want.get("build"), build);
                    }
                    case "step" -> {
                        build = builds.setStep(user, build.buildId(), BuildStep.valueOf(s.get("step").asText()));
                        assertBuild(where, want.get("build"), build);
                    }
                    case "rename" -> {
                        build = builds.updateBuild(user, build.buildId(), s.get("name").asText(), null);
                        assertBuild(where, want.get("build"), build);
                    }
                    case "mode" -> {
                        build = builds.updateBuild(user, build.buildId(), null, BuildMode.valueOf(s.get("mode").asText()));
                        assertBuild(where, want.get("build"), build);
                    }
                    case "save" -> {
                        build = builds.saveBuild(user, build.buildId());
                        assertBuild(where, want.get("build"), build);
                    }
                    case "delete" -> {
                        builds.deleteBuild(user, build.buildId());
                        assertTrue(where, want.get("deleted").asBoolean());
                    }
                    case "options" -> assertOptions(where, want.get("options"),
                            builds.options(user, build.buildId(), typeOfSlug(s.get("slug").asText())));
                    case "cheaper" -> {
                        List<String> got = builds.suggestCheaper(user, build.buildId(),
                                build.parts().get(s.get("idx").asInt()).part().partId()).stream()
                                .map(p -> partJsIds.get(p.partId())).toList();
                        List<String> exp = new ArrayList<>();
                        want.get("partIds").forEach(x -> exp.add(x.asText()));
                        if (sameCatalogOrder()) {
                            assertEquals(where, exp, got);
                        } else {
                            // Parts with the same best price may come back in a different order, and a tie at the cut-off may
                            // pick a different part, so compare the prices of the suggestions.
                            assertEquals(where, exp.stream().map(id -> catalog.bestListing(partsByJsId.get(id)).price()).toList(),
                                    got.stream().map(id -> catalog.bestListing(partsByJsId.get(id)).price()).toList());
                        }
                    }
                    case "cartAddBuild" -> {
                        cart = carts.addBuild(user, build.buildId());
                        assertCart(where, want.get("cart"), cart);
                    }
                    case "cartAdd" -> {
                        cart = carts.addListing(user, listingOf(partsByJsId.get(s.get("partId").asText()),
                                s.get("listingIdx").asInt()), s.get("quantity").isNull() ? null : s.get("quantity").asInt());
                        assertCart(where, want.get("cart"), cart);
                    }
                    case "cartQty" -> {
                        cart = carts.setQuantity(user, cart.items().get(s.get("idx").asInt()).cartItemId(),
                                s.get("quantity").asInt());
                        assertCart(where, want.get("cart"), cart);
                    }
                    case "cartRemove" -> {
                        cart = carts.removeItem(user, cart.items().get(s.get("idx").asInt()).cartItemId());
                        assertCart(where, want.get("cart"), cart);
                    }
                    case "cartGet" -> {
                        cart = carts.getCart(user);
                        assertCart(where, want.get("cart"), cart);
                    }
                    case "checkout" -> {
                        order = orders.checkout(user);
                        assertOrder(where, want.get("order"), order);
                    }
                    case "redirect" -> {
                        order = orders.markItemRedirected(user, order.orderId(),
                                order.items().get(s.get("idx").asInt()).orderItemId());
                        assertOrder(where, want.get("order"), order);
                    }
                    case "orderStatus" -> {
                        order = orders.setOrderStatus(user, order.orderId(), orderStatus(s.get("status").asText()));
                        assertOrder(where, want.get("order"), order);
                    }
                    case "listOrders" -> {
                        List<OrderView> got = orders.listOrders(user);
                        JsonNode exp = want.get("orders");
                        assertEquals(where + " order count", exp.size(), got.size());
                        for (int k = 0; k < got.size(); k++) {
                            assertOrder(where + " order " + k, exp.get(k), got.get(k));
                        }
                    }
                    case "listBuilds" -> assertBuildList(where, want.get("builds"), builds.listBuilds(user));
                    default -> throw new IllegalStateException("unknown op " + op);
                }
                assertTrue(where + ": the JavaScript run failed with " + want.get("error") + " but Java succeeded",
                        !want.has("error"));
            } catch (ServiceException e) {
                assertTrue(where + ": the JavaScript run succeeded but Java threw " + e.code() + " " + e.getMessage(),
                        want.has("error"));
                JsonNode err = want.get("error");
                assertEquals(where + " status", err.get("status").asInt(), e.status());
                assertEquals(where + " code", err.get("code").asText(), e.code());
                assertEquals(where + " message", err.get("message").asText(), e.getMessage());
                errorsSeen.add(e.code());
            }
        }
    }

    // ----- Lookups -----

    private UUID listingFor(String partJsId, JsonNode idx) {
        return idx.isNull() ? null : listingsOfPart.get(partJsId).get(idx.asInt());
    }

    private UUID listingOf(Part part, int idx) {
        return listingsOfPart.get(partJsIds.get(part.partId())).get(idx);
    }

    private static PartType typeOfSlug(String slug) {
        for (PartType t : PartType.values()) {
            if (t.slug().equals(slug)) {
                return t;
            }
        }
        throw new IllegalArgumentException(slug);
    }

    private static OrderStatus orderStatus(String text) {
        return OrderStatus.valueOf(text);
    }

    // ----- Comparisons -----

    private static void assertMoney(String label, JsonNode want, BigDecimal actual) {
        assertEquals(label + " expected " + want + " got " + actual, 0, want.decimalValue().compareTo(actual));
    }

    private void assertBuild(String where, JsonNode want, BuildView got) {
        assertEquals(where + " name", want.get("name").asText(), got.name());
        assertEquals(where + " status", want.get("status").asText(), got.status().name());
        assertEquals(where + " mode", want.get("mode").asText(), got.mode().name());
        assertEquals(where + " step", want.get("currentStep").asText(), got.currentStep().name());
        assertMoney(where + " total", want.get("totalPrice"), got.totalPrice());
        assertEquals(where + " tier", textOrNull(want.get("tier")), got.tier() == null ? null : got.tier().name());
        assertEquals(where + " bottleneck", want.get("hasBottleneck").asBoolean(), got.hasBottleneck());

        JsonNode wantParts = want.get("parts");
        assertEquals(where + " part count", wantParts.size(), got.parts().size());
        for (int i = 0; i < wantParts.size(); i++) {
            JsonNode w = wantParts.get(i);
            BuildView.Row r = got.parts().get(i);
            assertEquals(where + " part " + i, w.get("partId").asText(), partJsIds.get(r.part().partId()));
            assertEquals(where + " listing " + i, w.get("listingId").asText(), listingJsIds.get(r.listing().listingId()));
            assertEquals(where + " quantity " + i, w.get("quantity").asInt(), r.quantity());
            assertEquals(where + " slot " + i, w.get("slotLabel").asText(), r.slotLabel());
            assertMoney(where + " line " + i, w.get("lineTotal"), r.lineTotal());
        }
        assertIssues(where, want.get("issues"), got.issues(), got);

        JsonNode wf = want.get("flow");
        BuildView.Flow gf = got.flow();
        assertEquals(where + " canAdvance", wf.get("canAdvance").asBoolean(), gf.canAdvance());
        assertEquals(where + " blockedReason", textOrNull(wf.get("blockedReason")), gf.blockedReason());
        assertEquals(where + " nextStep", textOrNull(wf.get("nextStep")), gf.nextStep() == null ? null : gf.nextStep().name());
        assertEquals(where + " requiredNow", strings(wf.get("requiredNow")), gf.requiredNow());
        assertEquals(where + " availableCategories", strings(wf.get("availableCategories")), gf.availableCategories());
        JsonNode steps = wf.get("steps");
        assertEquals(where + " step count", steps.size(), gf.steps().size());
        for (int i = 0; i < steps.size(); i++) {
            assertEquals(where + " step " + i, steps.get(i).get("step").asText(), gf.steps().get(i).step().name());
            assertEquals(where + " complete " + i, steps.get(i).get("complete").asBoolean(), gf.steps().get(i).complete());
            assertEquals(where + " reachable " + i, steps.get(i).get("reachable").asBoolean(), gf.steps().get(i).reachable());
        }
    }

    /** Compares issues. For a build, a suggestion that points at a build part must point at that part's row. */
    private void assertIssues(String where, JsonNode want, List<BuildIssue> got, BuildView build) {
        assertEquals(where + " issue count", want.size(), got.size());
        for (int i = 0; i < got.size(); i++) {
            JsonNode w = want.get(i);
            BuildIssue g = got.get(i);
            String at = where + " issue " + i;
            // The prototype reports the cart's duplicate-part note with type INFO. Java gives it its own type.
            String type = g.type() == IssueType.DUPLICATE_PART ? "INFO" : g.type().name();
            assertEquals(at + " type", w.get("type").asText(), type);
            assertEquals(at + " severity", w.get("severity").asText(), g.severity().name());
            assertEquals(at + " part", textOrNull(w.get("partId")), g.part() == null ? null : partJsIds.get(g.part().partId()));
            assertEquals(at + " conflicting", textOrNull(w.get("conflictingPartId")),
                    g.conflictingPart() == null ? null : partJsIds.get(g.conflictingPart().partId()));
            assertEquals(at + " message", w.get("message").asText(), g.message());
            issueTypesSeen.add(g.type());

            JsonNode ws = w.get("suggestion");
            if (ws == null || ws.isNull()) {
                assertNull(at + " suggestion", g.suggestion());
                continue;
            }
            assertNotNull(at + " suggestion", g.suggestion());
            assertEquals(at + " kind", ws.get("kind").asText(), g.suggestion().kind().name());
            assertEquals(at + " label", ws.get("label").asText(), g.suggestion().label());
            assertEquals(at + " suggested listing", textOrNull(ws.get("listingId")),
                    g.suggestion().listingId() == null ? null : listingJsIds.get(g.suggestion().listingId()));
            assertEquals(at + " suggested part", textOrNull(ws.get("partId")),
                    g.suggestion().partId() == null ? null : partJsIds.get(g.suggestion().partId()));
            if (ws.get("buildPartId").isNull()) {
                assertNull(at + " buildPartId", g.suggestion().buildPartId());
            } else {
                assertNotNull(at + " buildPartId", g.suggestion().buildPartId());
                if (build != null) {
                    BuildView.Row row = build.parts().stream()
                            .filter(r -> r.buildPartId().equals(g.suggestion().buildPartId())).findFirst().orElse(null);
                    assertNotNull(at + " suggestion points at a part in this build", row);
                    assertEquals(at + " suggestion row", w.get("partId").asText(), partJsIds.get(row.part().partId()));
                }
            }
        }
    }

    /** True when parts come back in the prototype's list order. The database orders them by type, then name. */
    protected boolean sameCatalogOrder() {
        return true;
    }

    private void assertOptions(String where, JsonNode want, BuildView.Options got) {
        assertEquals(where + " hidden", want.get("hiddenCount").asInt(), got.hiddenCount());
        JsonNode list = want.get("options");
        assertEquals(where + " option count", list.size(), got.options().size());
        for (int i = 0; i < list.size(); i++) {
            BuildView.Option g = got.options().get(i);
            JsonNode w = list.get(i);
            if (!sameCatalogOrder()) {
                String id = partJsIds.get(g.part().partId());
                w = null;
                for (JsonNode candidate : list) {
                    if (candidate.get("partId").asText().equals(id)) {
                        w = candidate;
                    }
                }
                assertNotNull(where + " option " + id + " is expected", w);
            }
            assertEquals(where + " option " + i, w.get("partId").asText(), partJsIds.get(g.part().partId()));
            assertEquals(where + " selected " + i, w.get("selected").asBoolean(), g.selected());
            assertIssues(where + " option " + i, w.get("conflicts"), g.conflicts(), null);
        }
    }

    private void assertBuildList(String where, JsonNode want, List<BuildView.Summary> got) {
        assertEquals(where + " build count", want.size(), got.size());
        for (int i = 0; i < want.size(); i++) {
            JsonNode w = want.get(i);
            BuildView.Summary g = got.get(i);
            assertEquals(where + " name " + i, w.get("name").asText(), g.name());
            assertEquals(where + " status " + i, w.get("status").asText(), g.status().name());
            assertEquals(where + " parts " + i, w.get("partCount").asInt(), g.partCount());
            assertMoney(where + " total " + i, w.get("totalPrice"), g.totalPrice());
            assertEquals(where + " tier " + i, textOrNull(w.get("tier")), g.tier() == null ? null : g.tier().name());
            assertEquals(where + " bottleneck " + i, w.get("hasBottleneck").asBoolean(), g.hasBottleneck());
            assertEquals(where + " blocking " + i, w.get("blocking").asBoolean(), g.blocking());
            assertEquals(where + " mode " + i, w.get("mode").asText(), g.mode().name());
        }
    }

    private void assertCart(String where, JsonNode want, CartView got) {
        assertEquals(where + " item count", want.get("itemCount").asInt(), got.itemCount());
        assertMoney(where + " subtotal", want.get("subtotal"), got.subtotal());
        JsonNode items = want.get("items");
        assertEquals(where + " line count", items.size(), got.items().size());
        for (int i = 0; i < items.size(); i++) {
            JsonNode w = items.get(i);
            CartView.Line g = got.items().get(i);
            assertEquals(where + " listing " + i, w.get("listingId").asText(), listingJsIds.get(g.listing().listingId()));
            assertEquals(where + " part " + i, w.get("partId").asText(), partJsIds.get(g.part().partId()));
            assertEquals(where + " quantity " + i, w.get("quantity").asInt(), g.quantity());
            assertMoney(where + " unit " + i, w.get("unitPrice"), g.unitPrice());
            assertMoney(where + " line " + i, w.get("lineTotal"), g.lineTotal());
            assertEquals(where + " retailer " + i, w.get("retailerName").asText(), g.retailerName());
        }
        assertIssues(where, want.get("issues"), got.issues(), null);
        assertEquals(where + " tier", textOrNull(want.get("tier")), got.tier() == null ? null : got.tier().name());
        assertEquals(where + " bottleneck", want.get("hasBottleneck").asBoolean(), got.hasBottleneck());
        assertEquals(where + " hasParts", want.get("hasParts").asBoolean(), got.hasParts());
    }

    private void assertOrder(String where, JsonNode want, OrderView got) {
        assertEquals(where + " status", want.get("status").asText(), got.status().name());
        assertMoney(where + " total", want.get("total"), got.total());
        JsonNode items = want.get("items");
        assertEquals(where + " line count", items.size(), got.items().size());
        for (int i = 0; i < items.size(); i++) {
            JsonNode w = items.get(i);
            OrderView.Line g = got.items().get(i);
            assertEquals(where + " listing " + i, w.get("listingId").asText(), listingJsIds.get(g.listingId()));
            assertEquals(where + " name " + i, w.get("name").asText(), g.name());
            assertMoney(where + " unit " + i, w.get("unitPrice"), g.unitPrice());
            assertEquals(where + " quantity " + i, w.get("quantity").asInt(), g.quantity());
            assertMoney(where + " line " + i, w.get("lineTotal"), g.lineTotal());
            assertEquals(where + " retailer " + i, w.get("retailerName").asText(), g.retailerName());
            assertEquals(where + " url " + i, w.get("retailerUrl").asText(), g.retailerUrl());
            assertEquals(where + " redirected " + i, w.get("redirected").asBoolean(), g.redirected());
        }
    }

    private static String textOrNull(JsonNode n) {
        return n == null || n.isNull() ? null : n.asText();
    }

    private static List<String> strings(JsonNode array) {
        List<String> out = new ArrayList<>();
        array.forEach(x -> out.add(x.asText()));
        return out;
    }
}
