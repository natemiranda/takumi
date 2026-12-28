package com.takumi.web;

import com.takumi.TickingClock;
import com.takumi.account.PasswordHasher;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/** What the prototype cannot show because it keeps no passwords: hashing, wrong passwords, changing a password. */
public class AccountBehaviourTest {

    private WebApp app;
    private TestHttp http;

    @Before
    public void start() throws Exception {
        app = new WebApp(TestServices.fresh(), null, 0);
        app.start();
        http = new TestHttp(app.port());
    }

    @After
    public void stop() {
        app.stop();
    }

    private static String login(String email, String password) {
        return "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}";
    }

    @Test
    public void wrongOrMissingPasswordIsRefused() throws Exception {
        TestHttp.Result wrong = http.call("POST", "/api/session/login", login("demo@takumi.test", "not-it"));
        assertEquals(401, wrong.status());
        assertEquals("Incorrect password.", wrong.json().get("error").get("message").asText());
        assertEquals(401, http.call("POST", "/api/session/login", "{\"email\":\"demo@takumi.test\"}").status());
        assertTrue(http.call("GET", "/api/session", null).json().get("isGuest").asBoolean());
    }

    @Test
    public void registeredPasswordWorksAndIsNeverStoredOrSent() throws Exception {
        TestHttp.Result reg = http.call("POST", "/api/session/register",
                "{\"email\":\"new@example.com\",\"password\":\"correct horse\",\"displayName\":\"New\"}");
        assertEquals(200, reg.status());
        assertFalse(reg.json().toString().contains("correct horse"));
        assertFalse(reg.json().toString().contains("pbkdf2"));

        http.call("POST", "/api/session/logout", null);
        assertEquals(401, http.call("POST", "/api/session/login", login("new@example.com", "wrong password")).status());
        assertEquals(200, http.call("POST", "/api/session/login", login("new@example.com", "correct horse")).status());
    }

    @Test
    public void changingPasswordChecksTheOldOneAndReplacesIt() throws Exception {
        http.call("POST", "/api/session/login", login("demo@takumi.test", "takumi-demo"));
        assertEquals(401, http.call("PUT", "/api/me/password",
                "{\"currentPassword\":\"nope\",\"newPassword\":\"brand-new-pass\"}").status());
        assertEquals(204, http.call("PUT", "/api/me/password",
                "{\"currentPassword\":\"takumi-demo\",\"newPassword\":\"brand-new-pass\"}").status());

        http.call("POST", "/api/session/logout", null);
        assertEquals(401, http.call("POST", "/api/session/login", login("demo@takumi.test", "takumi-demo")).status());
        assertEquals(200, http.call("POST", "/api/session/login", login("demo@takumi.test", "brand-new-pass")).status());
    }

    @Test
    public void signedInUserCannotRegisterOverTheirAccount() throws Exception {
        http.call("POST", "/api/session/login", login("demo@takumi.test", "takumi-demo"));
        TestHttp.Result r = http.call("POST", "/api/session/register",
                "{\"email\":\"other@example.com\",\"password\":\"longenough1\",\"displayName\":\"Other\"}");
        assertEquals(409, r.status());
        assertEquals("ALREADY_SIGNED_IN", r.json().get("error").get("code").asText());
        assertEquals("demo@takumi.test", http.call("GET", "/api/session", null).json().get("email").asText());
    }

    @Test
    public void invalidSettingsAreRefused() throws Exception {
        assertEquals(422, http.call("PATCH", "/api/me/settings", "{\"textSize\":\"HUGE\"}").status());
        assertEquals(422, http.call("PATCH", "/api/me/settings", "{\"experienceLevel\":\"WIZARD\"}").status());
        assertEquals(422, http.call("PATCH", "/api/me/settings", "{\"highContrast\":\"yes\"}").status());
        assertEquals(200, http.call("PATCH", "/api/me/settings", "{\"unknownKey\":1}").status());
    }

    @Test
    public void hashesAreSaltedAndVerifiable() {
        String a = PasswordHasher.hash("same password"), b = PasswordHasher.hash("same password");
        assertNotEquals(a, b);
        assertTrue(PasswordHasher.matches("same password", a));
        assertFalse(PasswordHasher.matches("other", a));
        assertFalse(PasswordHasher.matches("same password", null));
        assertFalse(PasswordHasher.matches("same password", "garbage"));
    }
}
