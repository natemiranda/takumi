# Takumi: Developer Notes

This file explains how the code works, for anyone reading or changing it. To install and run Takumi, see `README.md` in the folder above this one.

## 1. What this project is

The group first built Takumi as a single HTML page (the prototype), with a mock back end written in JavaScript inside the page. This project is the real back end: the same behaviour ported to Java, with the data in PostgreSQL. The website (`site/index.html`) is the prototype's page with its mock back end swapped for calls to this Java server.

The port was kept faithful on purpose, so the website behaves exactly as the group designed and presented it. Automated tests compare the Java results to the prototype's (section 3).

**Technology:** Java 21, Maven, plain JDBC with PostgreSQL 16, Jackson for JSON, JUnit 4. The web server is the one built into the JDK (`com.sun.net.httpserver.HttpServer`). No framework such as Spring is used, so every part of the request path is ordinary, readable Java.

## 2. How the code is organized

The code is in layers. Each layer only calls the one below it.

| Layer | Package | What it does |
| --- | --- | --- |
| Web | `web/` | `Main` starts everything. `WebApp` is the HTTP server, `Routes` maps the 45 URLs to service calls, `Dto` turns results into JSON, `Sessions` tracks who is signed in |
| Services | `build/`, `cart/`, `order/`, `account/`, `showcase/`, `catalog/`, `pricing/` | The application logic behind each screen: building a PC, the cart, checkout, accounts, the showcase, search, and live pricing |
| Rules | `engine/`, `flow/` | `OptimizationEngine` runs the seven compatibility rules and rates a build's tier. `GuidedFlow` decides the order of steps in a guided build |
| Domain | `domain/` | The problem-domain classes: `Part` and its ten subclasses (CPU, GPU and so on), `PartListing` (one store's price for a part), `Retailer`, `Prebuilt`, `User`, `PricePoint` |
| Storage | `repo/` | Interfaces for saving and loading data, with two versions of each: `repo/jdbc/` for PostgreSQL and `repo/memory/` for running without a database. `Sql.java` holds every SQL statement in one place |

**The seven compatibility rules** (`engine/`): CPU and motherboard socket, memory type, graphics card length against the case, cooler height against the case, power supply wattage, motherboard form factor against the case, and CPU and graphics card balance (bottleneck). Each issue is INFO, WARNING or BLOCKING. A BLOCKING issue stops checkout.

**Prices at checkout** are frozen: each order item stores the unit price at the moment of purchase, so later price changes do not change past orders.

**Threading:** the server handles one request at a time on a single thread. This keeps the in-memory storage safe without locks, and is enough for a class project.

## 3. How we know the Java matches the prototype

The prototype's JavaScript was run in a real browser (with Playwright), and its results were recorded as JSON files in `src/test/resources/`:

- 500 random builds and the issues the engine found for each;
- 140 user sessions through the build, cart and order steps, including every error;
- 37 more sessions for accounts, the showcase and the extra features.

The Java tests replay every recorded case and require the same issues, in the same order, with the same messages and error codes. `HttpParityTest` replays the 140 sessions over real HTTP and compares every JSON field. To check the tests themselves, bugs were deliberately inserted into the Java services, and the tests caught them.

`tools/verify_site.py` does the same for the website: it runs 95 actions through the prototype and through `site/index.html` against this server, and compares the results and the text of 20 screens.

**Test files** (76 tests in total):

| Test | What it covers |
| --- | --- |
| `RulesTest`, `TierAndFlowTest` | Each rule, tier ratings, guided steps |
| `ParityTest` | The 500 recorded builds |
| `ServiceParityTest`, `ServiceBehaviourTest` | The 140 recorded sessions, plus cases the recordings do not reach |
| `HttpParityTest`, `WebAppTest` | The same sessions over HTTP; sign-in, sessions and errors |
| `AccountParityTest`, `ShowcaseParityTest`, `ExtrasParityTest`, `AccountBehaviourTest`, `ShowcaseBehaviourTest`, `DescriptionsTest` | Accounts, showcase, prebuilts, search, part and prebuilt descriptions |
| `PriceSyncTest`, `JdbcPriceSyncTest` | Live pricing |
| `JdbcServiceParityTest` | The 140 sessions against PostgreSQL |

Without a database, the two `Jdbc...` tests are skipped. With `TAKUMI_DB_URL` set, every test runs against PostgreSQL instead of memory.

## 4. Live pricing (added after the final presentation)

Package `pricing/`. Part I of the report covers the reasoning; this is the technical summary.

- **`PriceFeed`** is an interface: "give me fresh prices for the catalog". Two implementations:
  - `RemoteFeed` reads a price list from a web address or a file. CSV with the columns `part`, `retailer`, `price` and optionally `in_stock`, or JSON keyed `"Part|Retailer"`. Part names match with or without the brand, ignoring case.
  - `SimulatedMarketFeed` moves about a quarter of the prices by up to 4 percent on each sync. It is seeded, so tests are repeatable. It is the default, for demos.
- **`PriceSyncService`** reads the feed, then in one transaction updates each listing's price, stock and `last_checked_at`, and adds a `price_history` row for every price change (plus the old price the first time a listing changes). Then it reloads the catalog cache, so every screen uses the new prices at once.
- **Scheduling** (`Main`): a timer thread reads the feed every `TAKUMI_PRICE_SYNC_MINUTES` (default 10). The save step is handed to the request thread with `WebApp.runOnRequestThread`, so it never overlaps a request.
- **Price history** (`CatalogService.priceHistory`): once a part's best listing has two or more recorded prices, those are returned with `recorded: true`. Before that, an estimated series is returned with `recorded: false`.
- **Routes:** `POST /api/price-sync` runs a sync now; `GET /api/price-sync` shows the feed and the last result. The website's Help page (`/#/help`) has a button for it.
- `tools/sample-price-feed.csv` lists every listing at the seed prices, so a sync against it changes nothing until someone edits a price.

## 5. API routes

All routes are under `/api` and return JSON. Errors look like `{"error": {"code": "...", "message": "..."}}`, with status 400 (bad input), 401 (sign-in needed), 403, 404, 405, 409 or 422 (rejected by a service), or 500.

| Area | Routes |
| --- | --- |
| Session | `GET /api/session`; `POST /api/session/register`, `/login`, `/logout`. Visitors start as guests; signing in moves the guest's builds and cart into the account |
| Account | `PATCH /api/me`, `PUT /api/me/password`, `PATCH /api/me/settings`, `DELETE /api/me` |
| Catalog | `GET /api/categories`, `/api/categories/{slug}/parts`, `/api/parts/{id}`, `/api/parts/{id}/price-history`, `/api/search?q=` |
| Prebuilt PCs | `GET /api/prebuilts`, `/api/prebuilts/{id}`; `POST /api/prebuilts/compare`; `POST /api/cart/prebuilts/{id}` |
| Builds | `GET`, `POST /api/builds`; `GET`, `PATCH`, `DELETE /api/builds/{id}`; `PUT /api/builds/{id}/step`; `POST /api/builds/{id}/save`; `GET /api/builds/{id}/options/{slug}`, `/cheaper/{partId}`; `POST /api/builds/{id}/parts`; `PUT`, `DELETE /api/builds/{id}/parts/{bpId}...` |
| Cart | `GET /api/cart`; `POST /api/cart/items`, `/api/cart/builds/{id}`; `PUT`, `DELETE /api/cart/items/{id}` |
| Orders | `POST`, `GET /api/orders`; `GET /api/orders/{id}`; `POST .../items/{id}/redirect`; `PUT .../status`. Checkout needs an account |
| Showcase | `GET /api/posts`, `/api/posts/{id}`; `POST /api/posts/{id}/copy-to-cart`, `/api/builds/{id}/publish` |
| Live pricing | `POST`, `GET /api/price-sync` |

The session is a cookie, `takumi_session`. Sessions are kept in memory, so restarting the server signs everyone out.

## 6. Database

The schema and data are in `src/main/resources/db/migration/`, loaded in order by `setup-db.sh` / `setup-db.bat`:

| File | Contents |
| --- | --- |
| `V1__create_schema.sql` | The 27 tables, keys and constraints |
| `V2__seed_catalog.sql` | 124 parts, 4 stores, 372 store listings |
| `V3__seed_demo_user.sql` | The demo account (password stored as a PBKDF2 hash) |
| `V4__seed_prebuilts.sql` | 8 prebuilt PCs |
| `V5__descriptions.sql` | A description for every part and prebuilt |

`tools/verify_schema.sql` (run at the end of setup) checks the data and confirms that 14 constraints reject bad data.

Primary keys are UUIDs, money is `numeric(10,2)` (Java `BigDecimal`), and times are `timestamptz`.

**Changes from the database diagram in the back-end design deck** (marked `ADDED` in V1, shown in green on the updated diagram):

- `users.email` and `password_hash` can be empty, for guests.
- `position` columns on `build_parts`, `build_issues`, `cart_items` and `order_items` keep rows in the order they were added.
- `order_items.redirected_at` records when the buyer followed the store link.
- `parts.blurb`, `prebuilt_pcs.summary` and `prebuilt_pcs.how_it_works` (V5) hold the descriptions.
- Fans and monitors have no spec table. There are ten part types and seven rules (the deck showed eight and six).

Since the live pricing change, `part_listings` and `price_history` are written while the server runs.

**Prices in the seed:** 242 of the 372 listings come from a vendor price check the group did in November. The rest are sample prices from the prototype.

## 7. Deliberate differences from the prototype

- Signing in requires the password. The prototype signed in by email alone.
- Adding a part with a store listing that belongs to a different part is refused (404). The prototype accepted it and showed the wrong price.
- An unknown prebuilt id returns 404. The prototype corrupted its cart.
- The duplicate-part note in the cart has its own issue type (`DUPLICATE_PART`); the prototype labelled it INFO.
- In the database, parts are listed by type and then name; the prototype used its own order.
- Price history is recorded by the price sync (section 4); the prototype made up a series.

Not ported: avatar and photo uploads (URLs only), and a separate class for free-build mode.

## 8. Regenerating data (only needed if the prototype changes)

These Python scripts rebuild the seed and test data from the prototype. They need Python 3 and Playwright with Chrome. `build/takumi-priced.html` is the prototype with the vendor prices applied; every script reads it.

```
python3 -I tools/export_parity_data.py build/takumi-priced.html src/test/resources src/main/resources
python3 -I tools/export_feature_data.py build/takumi-priced.html src/test/resources src/main/resources
python3 -I tools/generate_seed.py src/main/resources/catalog.json src/main/resources/db/migration/V2__seed_catalog.sql
python3 -I tools/generate_prebuilt_seed.py src/main/resources/catalog.json src/main/resources/db/migration/V4__seed_prebuilts.sql
python3 -I tools/generate_descriptions.py tools/descriptions.json src/main/resources/catalog.json src/main/resources/db/migration/V5__descriptions.sql
python3 tools/build_site.py build/takumi-priced.html site/index.html
```

If `AccountParityTest` or `ShowcaseParityTest` fails right after exporting, run `export_feature_data.py` again: two actions in the same millisecond can be recorded in either order.

To check the website against the prototype, start the server on port 8099 and run `python3 -I tools/verify_site.py build/takumi-priced.html http://localhost:8099/`.

## 9. The quick-start jar

`03-quick-start/takumi.jar` (in the submission zip) is a single runnable file: the compiled classes, everything in `src/main/resources`, and the Jackson and PostgreSQL driver libraries, with `com.takumi.web.Main` as its main class. It was built with `javac --release 21` and `jar`, not Maven.

The launchers set `TAKUMI_OPEN_BROWSER=1` (so `Main` opens the browser) and `TAKUMI_STATIC=site`.

To build the equivalent with Maven, run `mvn package dependency:copy-dependencies`, then start it with `java -cp "target/classes:target/dependency/*" com.takumi.web.Main` (on Windows, use `;` instead of `:`).
