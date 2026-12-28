package com.takumi.web;

import com.takumi.pricing.PriceFeed;
import com.takumi.pricing.PriceSyncService;
import com.takumi.pricing.RemoteFeed;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Starts the server.
 *
 * <pre>
 * mvn exec:java                                   in-memory data, port 8080
 * TAKUMI_DB_URL=jdbc:postgresql://localhost/takumi?user=postgres mvn exec:java
 * </pre>
 *
 * Settings come from environment variables: TAKUMI_PORT (default 8080), TAKUMI_DB_URL (default: in memory),
 * TAKUMI_STATIC (a folder to serve, default: the "site" folder when it exists), and for live prices
 * TAKUMI_PRICE_FEED (a URL or file path of a price list, "simulated" (the default) or "off") and
 * TAKUMI_PRICE_SYNC_MINUTES (how often the sync runs, default 10).
 */
public final class Main {

    private Main() {
    }

    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(System.getenv().getOrDefault("TAKUMI_PORT", "8080"));
        String dbUrl = System.getenv("TAKUMI_DB_URL");
        String staticDir = System.getenv("TAKUMI_STATIC");

        Services services = dbUrl == null ? Services.inMemory(Clock.systemUTC()) : Services.jdbc(dbUrl, Clock.systemUTC());
        // With no TAKUMI_STATIC, serve the "site" folder next to the project if it exists.
        Path site = staticDir != null ? Path.of(staticDir) : (Files.isDirectory(Path.of("site")) ? Path.of("site") : null);
        WebApp app;
        try {
            app = new WebApp(services, site, port);
        } catch (java.net.BindException e) {
            System.out.println("Port " + port + " is already in use. Is Takumi already running in another window?"
                    + " Close it, or set TAKUMI_PORT to another number.");
            System.exit(1);
            return;
        }
        app.start();
        String url = "http://localhost:" + app.port() + "/";
        System.out.println("Takumi server on " + url + " using "
                + (dbUrl == null ? "in-memory data (demo account " + Services.DEMO_EMAIL + ")" : "PostgreSQL"));
        schedulePriceSync(services.pricing(), app);
        if ("1".equals(System.getenv("TAKUMI_OPEN_BROWSER"))) {
            openBrowser(url);
        }
    }

    /** Used by the quick-start launchers: opens the site in the default browser. If that is not possible, says where to go. */
    private static void openBrowser(String url) {
        try {
            if (java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.BROWSE)) {
                java.awt.Desktop.getDesktop().browse(java.net.URI.create(url));
                return;
            }
        } catch (Exception | Error e) {
            // fall through to the message
        }
        System.out.println("Open " + url + " in your browser.");
    }

    /** Starts the price sync timer. The feed is read on the timer's thread; the results are saved on the request thread. */
    private static void schedulePriceSync(PriceSyncService pricing, WebApp app) {
        String feedSetting = System.getenv().getOrDefault("TAKUMI_PRICE_FEED", "simulated").trim();
        if (feedSetting.equalsIgnoreCase("off")) {
            System.out.println("Price sync: off (the Help page button still runs it on the simulated feed).");
            return;
        }
        if (!feedSetting.equalsIgnoreCase("simulated")) {
            pricing.useFeed(new RemoteFeed(feedSetting));
        }
        long minutes = Math.max(1, Long.parseLong(System.getenv().getOrDefault("TAKUMI_PRICE_SYNC_MINUTES", "10")));
        System.out.println("Price sync: every " + minutes + " min from " + pricing.feed().name());
        ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "price-sync");
            t.setDaemon(true);
            return t;
        });
        timer.scheduleWithFixedDelay(() -> {
            PriceFeed feed = pricing.feed();
            try {
                PriceFeed.Result quotes = feed.fetch(pricing.catalog());
                app.runOnRequestThread(() -> {
                    PriceSyncService.Result r = pricing.apply(feed, quotes);
                    System.out.println("Price sync: " + r.checked() + " checked, " + r.changed() + " changed, "
                            + r.unmatched() + " unmatched");
                });
            } catch (Exception e) {
                System.out.println("Price sync failed: " + e.getMessage());
            }
        }, minutes, minutes, TimeUnit.MINUTES);
    }
}
