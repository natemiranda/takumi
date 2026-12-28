package com.takumi.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.takumi.TickingClock;
import com.takumi.showcase.ShowcaseSeed;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.time.Instant;

import static org.junit.Assert.assertEquals;

/** Cases the prototype handles badly or not at all: other people's builds, deleted accounts, repeated seeding, unknown prebuilts. */
public class ShowcaseBehaviourTest {

    private Services services;
    private WebApp app;

    @Before
    public void start() throws Exception {
        services = TestServices.fresh();
        app = new WebApp(services, null, 0);
        app.start();
    }

    @After
    public void stop() {
        app.stop();
    }

    private TestHttp newAccount(String email) throws Exception {
        TestHttp http = new TestHttp(app.port());
        assertEquals(200, http.call("POST", "/api/session/register",
                "{\"email\":\"" + email + "\",\"password\":\"longenough1\",\"displayName\":\"" + email + "\"}").status());
        return http;
    }

    private String buildWithOnePart(TestHttp http) throws Exception {
        String buildId = http.call("POST", "/api/builds", "{}").json().get("buildId").asText();
        String cpu = http.call("GET", "/api/categories/cpu/parts", null).json().get("parts").get(0).get("partId").asText();
        assertEquals(200, http.call("POST", "/api/builds/" + buildId + "/parts", "{\"partId\":\"" + cpu + "\"}").status());
        return buildId;
    }

    @Test
    public void nobodyCanPublishSomeoneElsesBuild() throws Exception {
        TestHttp alice = newAccount("alice@example.com");
        String aliceBuild = buildWithOnePart(alice);
        TestHttp bob = newAccount("bob@example.com");
        TestHttp.Result r = bob.call("POST", "/api/builds/" + aliceBuild + "/publish", "{\"title\":\"Mine now\"}");
        assertEquals(403, r.status());
        assertEquals(3, bob.call("GET", "/api/posts", null).json().size());
    }

    @Test
    public void deletingAnAccountRemovesItsPosts() throws Exception {
        TestHttp alice = newAccount("alice@example.com");
        String build = buildWithOnePart(alice);
        assertEquals(201, alice.call("POST", "/api/builds/" + build + "/publish", "{\"title\":\"Alice rig\"}").status());
        assertEquals(4, alice.call("GET", "/api/posts", null).json().size());
        assertEquals(200, alice.call("DELETE", "/api/me", null).status());
        assertEquals(3, alice.call("GET", "/api/posts", null).json().size());
    }

    @Test
    public void seedingTwiceDoesNotDuplicatePosts() {
        ShowcaseSeed.apply(services.users(), services.builds(), services.showcase(), Instant.parse("2026-11-16T12:00:00Z"));
        assertEquals(3, services.showcase().list().size());
    }

    @Test
    public void unknownPrebuiltIsNotAddedToTheCart() throws Exception {
        TestHttp http = new TestHttp(app.port());
        TestHttp.Result r = http.call("POST", "/api/cart/prebuilts/" + java.util.UUID.randomUUID(), null);
        assertEquals(404, r.status());
        JsonNode cart = http.call("GET", "/api/cart", null).json();
        assertEquals(0, cart.get("itemCount").asInt());
    }

    @Test
    public void searchAndHistoryHandleBadInput() throws Exception {
        TestHttp http = new TestHttp(app.port());
        assertEquals(200, http.call("GET", "/api/search", null).status());
        assertEquals(0, http.call("GET", "/api/search?q=", null).json().get("parts").size());
        assertEquals(400, http.call("GET", "/api/prebuilts?maxPrice=cheap", null).status());
        assertEquals(404, http.call("GET", "/api/parts/not-a-uuid/price-history", null).status());
    }

    @Test
    public void priceHistoryIsTheSameEveryTime() throws Exception {
        TestHttp http = new TestHttp(app.port());
        String cpu = http.call("GET", "/api/categories/cpu/parts", null).json().get("parts").get(0).get("partId").asText();
        JsonNode a = http.call("GET", "/api/parts/" + cpu + "/price-history", null).json();
        JsonNode b = http.call("GET", "/api/parts/" + cpu + "/price-history", null).json();
        assertEquals(a.get("low"), b.get("low"));
        assertEquals(a.get("high"), b.get("high"));
        for (int i = 0; i < 13; i++) {
            assertEquals(a.get("points").get(i).get("price"), b.get("points").get(i).get("price"));
        }
    }
}
