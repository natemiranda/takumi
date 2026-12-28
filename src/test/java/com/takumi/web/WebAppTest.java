package com.takumi.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.takumi.TickingClock;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Session, cookie and error behaviour of the server, over real HTTP. Builds and carts are covered by HttpParityTest. */
public class WebAppTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private WebApp app;
    private HttpClient client;

    @Before
    public void start() throws Exception {
        app = new WebApp(TestServices.fresh(), null, 0);
        app.start();
        client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
    }

    @After
    public void stop() {
        app.stop();
    }

    private HttpResponse<String> call(HttpClient c, String method, String path, String body) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + app.port() + path));
        b.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        return c.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> call(String method, String path, String body) throws Exception {
        return call(client, method, path, body);
    }

    private JsonNode json(HttpResponse<String> r) throws Exception {
        return MAPPER.readTree(r.body());
    }

    @Test
    public void newVisitorGetsGuestSessionThatStaysTheSame() throws Exception {
        JsonNode first = json(call("GET", "/api/session", null));
        JsonNode second = json(call("GET", "/api/session", null));
        assertEquals(first.toString(), second.toString());
        assertTrue(first.toString().toLowerCase().contains("guest"));
    }

    @Test
    public void guestCannotCheckOutButAccountCan() throws Exception {
        HttpResponse<String> built = call("POST", "/api/builds", "{}");
        assertEquals(201, built.statusCode());
        JsonNode cat = json(call("GET", "/api/categories/cpu/parts", null));
        String listing = cat.get("parts").get(0).get("listings").get(0).get("listingId").asText();
        assertEquals(200, call("POST", "/api/cart/items", "{\"listingId\":\"" + listing + "\"}").statusCode());

        HttpResponse<String> guest = call("POST", "/api/orders", null);
        assertEquals(401, guest.statusCode());

        assertEquals(200, call("POST", "/api/session/login", "{\"email\":\"demo@takumi.test\",\"password\":\"takumi-demo\"}").statusCode());
        // The guest cart moves into the account on login, so it can be checked out straight away.
        HttpResponse<String> placed = call("POST", "/api/orders", null);
        assertEquals(201, placed.statusCode());
        assertEquals(1, json(call("GET", "/api/orders", null)).size());

        assertEquals(200, call("POST", "/api/session/logout", null).statusCode());
        assertEquals(401, call("GET", "/api/orders", null).statusCode());
    }

    @Test
    public void sessionsAreIsolated() throws Exception {
        call("POST", "/api/builds", "{}");
        HttpClient other = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
        assertEquals(1, json(call("GET", "/api/builds", null)).size());
        assertEquals(0, json(call(other, "GET", "/api/builds", null)).size());
    }

    @Test
    public void unknownLoginIsRejected() throws Exception {
        HttpResponse<String> r = call("POST", "/api/session/login", "{\"email\":\"nobody@example.com\"}");
        assertTrue(r.statusCode() >= 400 && r.statusCode() < 500);
        assertFalse(json(r).get("error").get("code").asText().isEmpty());
    }

    @Test
    public void errorsUseOneShape() throws Exception {
        HttpResponse<String> badJson = call("POST", "/api/builds", "{not json");
        assertEquals(400, badJson.statusCode());
        assertEquals("BAD_REQUEST", json(badJson).get("error").get("code").asText());

        HttpResponse<String> missing = call("GET", "/api/nothing/here", null);
        assertEquals(404, missing.statusCode());
        assertEquals("NOT_FOUND", json(missing).get("error").get("code").asText());

        assertEquals(404, call("GET", "/api/builds/not-a-uuid", null).statusCode());
        assertEquals(405, call("DELETE", "/api/categories", null).statusCode());
    }

    @Test
    public void priceSyncRouteRunsTheJobAndReportsIt() throws Exception {
        // In memory only: on PostgreSQL this would change the seeded prices the other tests rely on.
        org.junit.Assume.assumeFalse(TestServices.usesDatabase());
        assertTrue(json(call("GET", "/api/price-sync", null)).get("last").isNull());
        HttpResponse<String> ran = call("POST", "/api/price-sync", null);
        assertEquals(200, ran.statusCode());
        JsonNode r = json(ran);
        assertEquals("simulated", r.get("feed").asText());
        assertTrue(r.get("checked").asInt() > 300);
        assertTrue(r.get("changed").asInt() > 0);
        assertEquals(r.toString(), json(call("GET", "/api/price-sync", null)).get("last").toString());
    }
}
