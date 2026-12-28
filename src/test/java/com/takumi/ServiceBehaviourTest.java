package com.takumi;

import com.takumi.build.BuildMode;
import com.takumi.build.BuildService;
import com.takumi.build.BuildView;
import com.takumi.cart.CartService;
import com.takumi.catalog.Catalog;
import com.takumi.domain.Part;
import com.takumi.domain.PartListing;
import com.takumi.domain.User;
import com.takumi.engine.OptimizationEngine;
import com.takumi.flow.GuidedFlow;
import com.takumi.order.OrderService;
import com.takumi.repo.memory.InMemoryRepositories;
import com.takumi.service.ServiceException;
import org.junit.Before;
import org.junit.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

/** Cases the recorded scenarios cannot reach: two users, and the one place the Java services are stricter than the prototype. */
public class ServiceBehaviourTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-11-16T12:00:00Z"), ZoneOffset.UTC);
    private final UUID alice = UUID.randomUUID();
    private final UUID bob = UUID.randomUUID();
    private BuildService builds;
    private CartService carts;
    private OrderService orders;
    private Map<String, Part> parts;
    private Map<String, PartListing> listings;

    @Before
    public void setUp() throws Exception {
        parts = PartLoader.loadParts();
        listings = PartLoader.loadListings();
        InMemoryRepositories db = new InMemoryRepositories(new ArrayList<>(parts.values()),
                new ArrayList<>(listings.values()));
        Catalog catalog = new Catalog(db.catalog);
        OptimizationEngine engine = new OptimizationEngine();
        builds = new BuildService(catalog, db.builds, db.users, engine, new GuidedFlow(), clock);
        carts = new CartService(catalog, db.carts, builds, engine, clock);
        orders = new OrderService(catalog, carts, db.orders, db.users, db.transactions, clock);
        db.users.save(new User(alice, "alice@takumi.test", "Alice", "EXPERIENCED"));
        db.users.save(new User(bob, "bob@takumi.test", "Bob", "BEGINNER"));
    }

    private static void expect(int status, String code, Runnable action) {
        try {
            action.run();
            fail("expected " + code);
        } catch (ServiceException e) {
            assertEquals(code, e.code());
            assertEquals(status, e.status());
        }
    }

    @Test
    public void anotherUsersBuildIsForbiddenAndNotListed() {
        BuildView mine = builds.createBuild(alice, BuildMode.FREE);
        expect(403, "FORBIDDEN", () -> builds.getBuild(bob, mine.buildId()));
        expect(403, "FORBIDDEN", () -> builds.deleteBuild(bob, mine.buildId()));
        expect(403, "FORBIDDEN", () -> carts.addBuild(bob, mine.buildId()));
        assertEquals(0, builds.listBuilds(bob).size());
        assertEquals(1, builds.listBuilds(alice).size());
    }

    @Test
    public void anotherUsersOrderDoesNotExist() {
        BuildView b = builds.createBuild(alice, BuildMode.FREE);
        UUID psu = parts.get("p-psu-rm1000e-atx-3-1").partId();
        builds.addPart(alice, b.buildId(), psu, null, null);
        carts.addBuild(alice, b.buildId());
        UUID orderId = orders.checkout(alice).orderId();
        expect(404, "NOT_FOUND", () -> orders.getOrder(bob, orderId));
        expect(404, "NOT_FOUND", () -> orders.setOrderStatus(bob, orderId, com.takumi.order.OrderStatus.CANCELLED));
        assertEquals(0, orders.listOrders(bob).size());
    }

    @Test
    public void listingOfAnotherPartIsRejected() {
        // The prototype lets addBuildPart take a listing that belongs to a different part. The Java service refuses.
        BuildView b = builds.createBuild(alice, BuildMode.FREE);
        UUID cpu = parts.get("p-cpu-ryzen-5-7400f").partId();
        UUID foreign = listings.get("l-psu-rm1000e-atx-3-1-bh").listingId();
        expect(404, "NOT_FOUND", () -> builds.addPart(alice, b.buildId(), cpu, foreign, null));
    }

    @Test
    public void checkoutEmptiesTheCartAndKeepsFrozenPrices() {
        BuildView b = builds.createBuild(alice, BuildMode.FREE);
        builds.addPart(alice, b.buildId(), parts.get("p-psu-rm1000e-atx-3-1").partId(), null, 2);
        carts.addBuild(alice, b.buildId());
        var order = orders.checkout(alice);
        assertEquals(0, carts.getCart(alice).items().size());
        assertEquals(1, orders.listOrders(alice).size());
        assertEquals(order.total(), orders.getOrder(alice, order.orderId()).total());
        expect(422, "EMPTY_CART", () -> orders.checkout(alice));
    }

    @Test
    public void unknownUserIsNotFound() {
        expect(404, "NOT_FOUND", () -> builds.createBuild(UUID.randomUUID(), null));
    }
}
