package com.takumi.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.takumi.TickingClock;
import com.takumi.domain.PartListing;
import com.takumi.repo.memory.CatalogJson;
import org.junit.Test;

import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.takumi.web.TestHttp.MAPPER;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Replays the account scenarios recorded from the prototype over real HTTP. The prototype signs in by
 * email only. The server also checks a password, so the test supplies the right one: "takumi-demo" for the
 * demo account, and whatever the scenario registered the email with.
 */
public class AccountParityTest {

    private final CatalogJson.Loaded catalog = CatalogJson.load();

    @Test
    public void accountBehaviourMatchesThePrototype() throws Exception {
        JsonNode scenarios;
        try (InputStream in = AccountParityTest.class.getResourceAsStream("/account-parity.json")) {
            scenarios = MAPPER.readTree(in).get("scenarios");
        }
        int n = 0;
        for (JsonNode scenario : scenarios) {
            Services services = TestServices.fresh();
            // The sample showcase authors (auser@takumi.test and others) come with the services.
            WebApp app = new WebApp(services, null, 0);
            app.start();
            try {
                replay(scenario, new TestHttp(app.port()));
            } finally {
                app.stop();
            }
            n++;
        }
        assertEquals(16, n);
    }

    private void replay(JsonNode scenario, TestHttp http) throws Exception {
        Map<String, String> passwords = new HashMap<>();
        passwords.put(Services.DEMO_EMAIL, Services.DEMO_PASSWORD);
        JsonNode ops = scenario.get("ops"), results = scenario.get("results");
        for (int i = 0; i < ops.size(); i++) {
            JsonNode s = ops.get(i), want = results.get(i);
            String op = s.get("op").asText();
            String where = scenario.get("name").asText() + " step " + i + " (" + op + ")";
            TestHttp.Result r;
            switch (op) {
                case "me" -> r = http.call("GET", "/api/session", null);
                case "register" -> {
                    r = http.call("POST", "/api/session/register", s.toString());
                    if (r.status() < 300) {
                        passwords.put(s.get("email").asText().trim().toLowerCase(), s.get("password").asText());
                    }
                }
                case "login" -> {
                    String email = s.get("email").asText().trim().toLowerCase();
                    ObjectNode body = MAPPER.createObjectNode().put("email", s.get("email").asText())
                            .put("password", passwords.getOrDefault(email, "unused-password"));
                    r = http.call("POST", "/api/session/login", body.toString());
                }
                case "logout" -> r = http.call("POST", "/api/session/logout", null);
                case "updateProfile" -> r = http.call("PATCH", "/api/me", s.get("patch").toString());
                case "changePassword" -> r = http.call("PUT", "/api/me/password", s.toString());
                case "updateSettings" -> r = http.call("PATCH", "/api/me/settings", s.get("patch").toString());
                case "deleteAccount" -> r = http.call("DELETE", "/api/me", null);
                case "createBuild" -> {
                    r = http.call("POST", "/api/builds", "{}");
                    if (s.has("name") && !s.get("name").isNull()) {
                        r = http.call("PATCH", "/api/builds/" + r.json().get("buildId").asText(),
                                MAPPER.createObjectNode().put("name", s.get("name").asText()).toString());
                    }
                }
                case "cartAdd" -> {
                    ObjectNode body = MAPPER.createObjectNode().put("listingId", listingId(s.get("partId").asText(), s.get("listingIdx").asInt()));
                    if (!s.get("quantity").isNull()) {
                        body.put("quantity", s.get("quantity").asInt());
                    }
                    r = http.call("POST", "/api/cart/items", body.toString());
                }
                case "getCart" -> r = http.call("GET", "/api/cart", null);
                case "listBuilds" -> r = http.call("GET", "/api/builds", null);
                default -> throw new IllegalStateException(op);
            }

            if (want.has("error")) {
                JsonNode err = want.get("error");
                assertEquals(where + " status", err.get("status").asInt(), r.status());
                assertEquals(where + " code", err.get("code").asText(), r.json().get("error").get("code").asText());
                assertEquals(where + " message", err.get("message").asText(), r.json().get("error").get("message").asText());
                continue;
            }
            assertTrue(where + ": expected success, got " + r.status() + " " + r.json(), r.status() < 300);
            if (want.has("user")) {
                JsonNode w = want.get("user"), g = r.json();
                for (String f : List.of("email", "displayName", "bio", "avatarUrl", "isGuest")) {
                    assertEquals(where + " " + f, w.get(f).asText(), g.get(f).asText());
                }
                JsonNode ws = w.get("settings"), gs = g.get("settings");
                for (String f : List.of("experienceLevel", "darkMode", "textSize", "highContrast", "reduceMotion")) {
                    assertEquals(where + " settings." + f, ws.get(f).asText(), gs.get(f).asText());
                }
            } else if (want.has("cart")) {
                assertEquals(where + " itemCount", want.get("cart").get("itemCount").asInt(), r.json().get("itemCount").asInt());
                assertEquals(where + " subtotal", 0, want.get("cart").get("subtotal").decimalValue()
                        .compareTo(r.json().get("subtotal").decimalValue()));
            } else if (want.has("names")) {
                assertEquals(where + " names", want.get("names").toString(), names(r.json()));
            }
        }
    }

    private static String names(JsonNode builds) {
        var out = MAPPER.createArrayNode();
        builds.forEach(b -> out.add(b.get("name").asText()));
        return out.toString();
    }

    private String listingId(String prototypePartId, int index) {
        UUID partId = catalog.partsByPrototypeId().get(prototypePartId).partId();
        List<PartListing> listings = catalog.listings().stream().filter(l -> l.partId().equals(partId)).toList();
        return listings.get(index).listingId().toString();
    }
}
