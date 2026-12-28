package com.takumi.repo.jdbc;

import com.takumi.ServiceParityTest;
import com.takumi.web.TestServices;
import org.junit.After;
import org.junit.Assume;
import org.junit.Before;

import java.util.UUID;

/**
 * The same 140 scenarios as {@link ServiceParityTest}, run against a real PostgreSQL through the JDBC
 * repositories. It needs the PostgreSQL JDBC driver on the classpath and a database that already has the V1
 * to V4 migrations applied. Set TAKUMI_DB_URL (for example jdbc:postgresql://localhost/takumi?user=postgres).
 * Without it the test is skipped.
 *
 * It clears the users table first and restores the V3 demo account afterwards.
 */
public class JdbcServiceParityTest extends ServiceParityTest {

    private JdbcSession session;

    @Before
    public void requireDatabase() {
        Assume.assumeTrue("TAKUMI_DB_URL is not set", System.getenv("TAKUMI_DB_URL") != null);
        String url = System.getenv("TAKUMI_DB_URL");
        // The recorded scenarios create their own user with the demo email, so start without the V3 demo account.
        TestServices.resetDatabase(url, false);
        session = new JdbcSession(new DriverManagerDataSource(url));
    }

    @After
    public void restoreDemoUser() {
        if (System.getenv("TAKUMI_DB_URL") != null) {
            TestServices.resetDatabase(System.getenv("TAKUMI_DB_URL"), true);
        }
    }

    @Override
    protected Wiring wire() {
        return new Wiring(new JdbcCatalogRepository(session), new JdbcUserRepository(session),
                new JdbcBuildRepository(session), new JdbcCartRepository(session), new JdbcOrderRepository(session),
                new JdbcTransactions(session));
    }

    @Override
    protected boolean sameCatalogOrder() {
        return false;
    }

    /** Deleting the user removes their builds, cart and orders (ON DELETE CASCADE). */
    @Override
    protected void cleanUp(UUID user) {
        session.update("DELETE FROM users WHERE user_id = ?", user);
    }
}
