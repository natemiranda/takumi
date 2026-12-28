package com.takumi.web;

import com.takumi.TickingClock;
import com.takumi.repo.jdbc.DriverManagerDataSource;
import com.takumi.repo.jdbc.JdbcSession;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * The services every web test starts from. By default they use the in-memory repositories. When TAKUMI_DB_URL
 * is set (and the PostgreSQL JDBC driver is on the classpath), the same tests run against that database:
 * every call first clears the users (their builds, carts, orders and posts go with them, by ON DELETE CASCADE)
 * and loads the demo account from V3 again, so each test starts from the seeded state.
 */
public final class TestServices {

    private TestServices() {
    }

    public static boolean usesDatabase() {
        return System.getenv("TAKUMI_DB_URL") != null;
    }

    static Services fresh() {
        String url = System.getenv("TAKUMI_DB_URL");
        if (url == null) {
            return Services.inMemory(new TickingClock());
        }
        resetDatabase(url, true);
        return Services.jdbc(url, new TickingClock());
    }

    /** Removes every user (and, by cascade, their builds, carts, orders and posts), then optionally restores the V3 demo account. */
    public static void resetDatabase(String url, boolean withDemoUser) {
        JdbcSession session = new JdbcSession(new DriverManagerDataSource(url));
        session.update("DELETE FROM users");
        if (!withDemoUser) {
            return;
        }
        for (String statement : resource("/db/migration/V3__seed_demo_user.sql").split(";")) {
            String sql = statement.replaceAll("(?m)^--.*$", "").trim();
            if (!sql.isEmpty()) {
                session.update(sql);
            }
        }
    }

    private static String resource(String path) {
        try (InputStream in = TestServices.class.getResourceAsStream(path)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
