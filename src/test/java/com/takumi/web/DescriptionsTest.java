package com.takumi.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Every part has a blurb and every prebuilt has a summary and an explanation, all served from the data store. */
public class DescriptionsTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private WebApp app;

    @Before
    public void start() throws Exception {
        app = new WebApp(TestServices.fresh(), null, 0);
        app.start();
    }

    @After
    public void stop() {
        app.stop();
    }

    private JsonNode get(String path) throws Exception {
        HttpRequest r = HttpRequest.newBuilder(URI.create("http://localhost:" + app.port() + path)).GET().build();
        HttpResponse<String> res = HttpClient.newHttpClient().send(r, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, res.statusCode());
        return MAPPER.readTree(res.body());
    }

    @Test
    public void everyPartHasABlurb() throws Exception {
        int parts = 0;
        for (JsonNode category : get("/api/categories")) {
            JsonNode body = get("/api/categories/" + category.get("slug").asText() + "/parts");
            for (JsonNode part : body.isArray() ? body : body.get("parts")) {
                parts++;
                assertTrue(part.get("name").asText(), part.hasNonNull("blurb") && !part.get("blurb").asText().isBlank());
            }
        }
        assertEquals(124, parts);
    }

    @Test
    public void everyPrebuiltExplainsItselfWithItsRealNumbers() throws Exception {
        JsonNode list = get("/api/prebuilts");
        JsonNode prebuilts = list.isArray() ? list : list.get("prebuilts");
        assertEquals(8, prebuilts.size());
        for (JsonNode p : prebuilts) {
            String summary = p.get("summary").asText();
            String how = p.get("howItWorks").asText();
            assertFalse(p.get("name").asText(), summary.isBlank() || how.isBlank());
            assertTrue(how.contains("DDR5"));
            assertTrue(how.contains("mm") || how.contains("W"));
            for (JsonNode c : p.get("components")) {
                assertTrue(c.get("part").hasNonNull("blurb"));
            }
        }
    }
}
