package com.takumi.web;

import com.takumi.account.AccountService;
import com.takumi.account.PasswordHasher;
import com.takumi.build.BuildService;
import com.takumi.cart.CartService;
import com.takumi.catalog.Catalog;
import com.takumi.catalog.CatalogService;
import com.takumi.catalog.SearchService;
import com.takumi.domain.User;
import com.takumi.engine.OptimizationEngine;
import com.takumi.flow.GuidedFlow;
import com.takumi.order.OrderService;
import com.takumi.pricing.PriceSyncService;
import com.takumi.pricing.SimulatedMarketFeed;
import com.takumi.repo.BuildRepository;
import com.takumi.repo.CartRepository;
import com.takumi.repo.CatalogRepository;
import com.takumi.repo.OrderRepository;
import com.takumi.repo.PostRepository;
import com.takumi.repo.Transactions;
import com.takumi.repo.UserRepository;
import com.takumi.repo.jdbc.DriverManagerDataSource;
import com.takumi.repo.jdbc.JdbcBuildRepository;
import com.takumi.repo.jdbc.JdbcCartRepository;
import com.takumi.repo.jdbc.JdbcCatalogRepository;
import com.takumi.repo.jdbc.JdbcOrderRepository;
import com.takumi.repo.jdbc.JdbcPostRepository;
import com.takumi.repo.jdbc.JdbcSession;
import com.takumi.repo.jdbc.JdbcTransactions;
import com.takumi.repo.jdbc.JdbcUserRepository;
import com.takumi.repo.memory.CatalogJson;
import com.takumi.repo.memory.InMemoryRepositories;
import com.takumi.showcase.ShowcaseSeed;
import com.takumi.showcase.ShowcaseService;

import java.time.Clock;
import java.util.UUID;

/** Everything the web layer calls, wired together. Two ways to build it: in memory, or on PostgreSQL. */
public record Services(Catalog catalog, UserRepository users, AccountService accounts, BuildService builds,
                       CartService carts, OrderService orders, ShowcaseService showcase, CatalogService catalogs,
                       SearchService search, PriceSyncService pricing) {

    public static final String DEMO_EMAIL = "demo@takumi.test";

    /** The demo account's password. V3__seed_demo_user.sql stores a hash of the same text. */
    public static final String DEMO_PASSWORD = "takumi-demo";

    /** The same id V3__seed_demo_user.sql uses, so both modes have the same demo account. */
    public static final UUID DEMO_USER_ID = UUID.fromString("5a2f6e0c-3b1d-4c7e-9a10-7d3e5f1b9c42");

    /** Runs without a database. Data lives until the process stops. Has one demo account ({@value #DEMO_EMAIL}). */
    public static Services inMemory(Clock clock) {
        CatalogJson.Loaded data = CatalogJson.load();
        InMemoryRepositories db = new InMemoryRepositories(data.categories(), data.parts(), data.listings(),
                data.prebuilts());
        db.users.save(new User(DEMO_USER_ID, DEMO_EMAIL, "Takumi Builder", null, "Hardware Enthusiast & PC Builder",
                PasswordHasher.hash(DEMO_PASSWORD), User.Settings.BLANK.withExperienceLevel("EXPERIENCED")));
        return wire(db.catalog, db.users, db.builds, db.carts, db.orders, db.posts, db.transactions, clock);
    }

    /** Runs on PostgreSQL. The database must already have the V1 to V4 migrations applied. Adds the sample showcase posts if they are missing. */
    public static Services jdbc(String url, Clock clock) {
        JdbcSession session = new JdbcSession(new DriverManagerDataSource(url));
        return wire(new JdbcCatalogRepository(session), new JdbcUserRepository(session),
                new JdbcBuildRepository(session), new JdbcCartRepository(session), new JdbcOrderRepository(session),
                new JdbcPostRepository(session), new JdbcTransactions(session), clock);
    }

    public static Services wire(CatalogRepository catalogRepo, UserRepository users, BuildRepository builds,
                                CartRepository carts, OrderRepository orders, PostRepository posts,
                                Transactions transactions, Clock clock) {
        Catalog catalog = new Catalog(catalogRepo);
        OptimizationEngine engine = new OptimizationEngine();
        BuildService buildService = new BuildService(catalog, builds, users, engine, new GuidedFlow(), clock);
        CartService cartService = new CartService(catalog, carts, buildService, engine, clock);
        OrderService orderService = new OrderService(catalog, cartService, orders, users, transactions, clock);
        AccountService accountService = new AccountService(users, builds, cartService, transactions);
        ShowcaseService showcase = new ShowcaseService(posts, users, buildService, cartService, clock);
        CatalogService catalogService = new CatalogService(catalog, engine, clock, catalogRepo);
        // The sync job starts on the simulated feed. Main switches it to a real feed when TAKUMI_PRICE_FEED is set.
        PriceSyncService pricing = new PriceSyncService(catalog, catalogRepo, transactions, clock, new SimulatedMarketFeed(4325));
        SearchService search = new SearchService(catalog, catalogService, showcase);
        ShowcaseSeed.apply(users, buildService, showcase, clock.instant());
        return new Services(catalog, users, accountService, buildService, cartService, orderService, showcase,
                catalogService, search, pricing);
    }
}
