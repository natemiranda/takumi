package com.takumi.repo.memory;

import com.takumi.build.Build;
import com.takumi.cart.Cart;
import com.takumi.domain.Category;
import com.takumi.domain.Part;
import com.takumi.domain.PartListing;
import com.takumi.domain.PartType;
import com.takumi.domain.Prebuilt;
import com.takumi.domain.PricePoint;
import com.takumi.domain.User;
import com.takumi.order.Order;
import com.takumi.repo.BuildRepository;
import com.takumi.repo.CartRepository;
import com.takumi.repo.CatalogRepository;
import com.takumi.repo.OrderRepository;
import com.takumi.repo.PostRepository;
import com.takumi.showcase.Post;
import com.takumi.repo.Transactions;
import com.takumi.repo.UserRepository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Repositories that keep everything in memory. They hand out copies, like a database would, so a service
 * that changes an object must save it. Used by tests and for running the services without PostgreSQL.
 */
public final class InMemoryRepositories {

    public final Catalog catalog;
    public final Users users = new Users(this);
    public final Posts posts = new Posts();
    public final Builds builds = new Builds(posts);
    public final Carts carts = new Carts();
    public final Orders orders = new Orders();
    public final Transactions transactions = new Transactions() {
        @Override
        public <T> T run(Supplier<T> work) {
            return work.get();
        }
    };

    /** Categories are made from the part types, with the slot label as the name and no blurb. */
    public InMemoryRepositories(List<Part> parts, List<PartListing> listings) {
        this(defaultCategories(), parts, listings);
    }

    public InMemoryRepositories(List<Category> categories, List<Part> parts, List<PartListing> listings) {
        this(categories, parts, listings, List.of());
    }

    public InMemoryRepositories(List<Category> categories, List<Part> parts, List<PartListing> listings,
                                List<Prebuilt> prebuilts) {
        this.catalog = new Catalog(categories, parts, listings, prebuilts);
    }

    private static List<Category> defaultCategories() {
        return java.util.Arrays.stream(PartType.values()).map(t -> new Category(t, t.slotLabel(), "")).toList();
    }

    public static final class Catalog implements CatalogRepository {
        private final List<Category> categories;
        private final List<Part> parts;
        private final List<PartListing> listings;
        private final Map<UUID, List<PricePoint>> history = new HashMap<>();

        private final List<Prebuilt> prebuilts;

        Catalog(List<Category> categories, List<Part> parts, List<PartListing> listings, List<Prebuilt> prebuilts) {
            this.categories = List.copyOf(categories);
            this.parts = List.copyOf(parts);
            this.listings = new ArrayList<>(listings);
            this.prebuilts = List.copyOf(prebuilts);
        }

        @Override
        public List<Prebuilt> findAllPrebuilts() {
            return prebuilts;
        }

        @Override
        public List<Category> findAllCategories() {
            return categories;
        }

        @Override
        public List<Part> findAllParts() {
            return parts;
        }

        @Override
        public List<PartListing> findAllListings() {
            return List.copyOf(listings);
        }

        @Override
        public void updateListing(UUID listingId, BigDecimal price, boolean inStock, Instant checkedAt) {
            for (int i = 0; i < listings.size(); i++) {
                PartListing l = listings.get(i);
                if (l.listingId().equals(listingId)) {
                    listings.set(i, new PartListing(l.listingId(), l.partId(), l.retailer(), price, inStock,
                            l.productUrl(), checkedAt));
                    return;
                }
            }
        }

        @Override
        public void addPricePoint(PricePoint point) {
            history.computeIfAbsent(point.listingId(), k -> new ArrayList<>()).add(point);
        }

        @Override
        public List<PricePoint> findPriceHistory(UUID listingId) {
            return history.getOrDefault(listingId, List.of()).stream()
                    .sorted(java.util.Comparator.comparing(PricePoint::recordedAt)).toList();
        }
    }

    public static final class Users implements UserRepository {
        private final Map<UUID, User> rows = new LinkedHashMap<>();
        private final InMemoryRepositories all;

        Users(InMemoryRepositories all) {
            this.all = all;
        }

        /** Like ON DELETE CASCADE in the database: the user's builds, cart and orders go with them. */
        @Override
        public void delete(UUID userId) {
            all.builds.rows.values().stream().filter(b -> b.userId().equals(userId)).map(Build::buildId).toList()
                    .forEach(all.builds::delete);
            all.carts.rows.remove(userId);
            all.orders.rows.values().removeIf(o -> o.userId().equals(userId));
            rows.remove(userId);
        }

        @Override
        public Optional<User> find(UUID userId) {
            return Optional.ofNullable(rows.get(userId));
        }

        @Override
        public Optional<User> findByEmail(String email) {
            if (email == null) {
                return Optional.empty();
            }
            String wanted = email.trim();
            return rows.values().stream().filter(u -> u.email() != null && u.email().equalsIgnoreCase(wanted)).findFirst();
        }

        @Override
        public void save(User user) {
            rows.put(user.userId(), user);
        }
    }

    public static final class Builds implements BuildRepository {
        private final Map<UUID, Build> rows = new LinkedHashMap<>();
        private final Posts posts;

        Builds(Posts posts) {
            this.posts = posts;
        }

        @Override
        public Optional<Build> find(UUID buildId) {
            return Optional.ofNullable(rows.get(buildId)).map(Build::copy);
        }

        @Override
        public List<Build> findByUser(UUID userId) {
            List<Build> out = new ArrayList<>();
            rows.values().stream().filter(b -> b.userId().equals(userId)).forEach(b -> out.add(b.copy()));
            return out;
        }

        @Override
        public void save(Build build) {
            rows.put(build.buildId(), build.copy());
        }

        @Override
        public void reassign(UUID from, UUID to) {
            List<Build> mine = rows.values().stream().filter(b -> b.userId().equals(from)).toList();
            for (Build b : mine) {
                Build moved = b.copy(to);
                rows.put(moved.buildId(), moved);
            }
        }

        /** Also removes the build's showcase post, like the database cascade. */
        @Override
        public void delete(UUID buildId) {
            posts.rows.values().removeIf(p -> p.buildId().equals(buildId));
            rows.remove(buildId);
        }
    }

    public static final class Carts implements CartRepository {
        private final Map<UUID, Cart> rows = new LinkedHashMap<>();

        @Override
        public Optional<Cart> findByUser(UUID userId) {
            return Optional.ofNullable(rows.get(userId)).map(Cart::copy);
        }

        @Override
        public void save(Cart cart) {
            rows.put(cart.userId(), cart.copy());
        }
    }

    public static final class Orders implements OrderRepository {
        private final Map<UUID, Order> rows = new LinkedHashMap<>();

        @Override
        public Optional<Order> find(UUID orderId) {
            return Optional.ofNullable(rows.get(orderId)).map(Order::copy);
        }

        @Override
        public List<Order> findByUser(UUID userId) {
            List<Order> out = new ArrayList<>();
            rows.values().stream().filter(o -> o.userId().equals(userId)).forEach(o -> out.add(o.copy()));
            out.sort((a, b) -> b.placedAt().compareTo(a.placedAt()));
            return out;
        }

        @Override
        public void save(Order order) {
            rows.put(order.orderId(), order.copy());
        }
    }

    public static final class Posts implements PostRepository {
        private final Map<UUID, Post> rows = new LinkedHashMap<>();

        @Override
        public Optional<Post> find(UUID postId) {
            return Optional.ofNullable(rows.get(postId));
        }

        @Override
        public Optional<Post> findByBuild(UUID buildId) {
            return rows.values().stream().filter(p -> p.buildId().equals(buildId)).findFirst();
        }

        /** Newest first. The sort is stable, so posts with the same time stay in the order they were saved. */
        @Override
        public List<Post> findAll() {
            return rows.values().stream().sorted(java.util.Comparator.comparing(Post::createdAt).reversed()).toList();
        }

        @Override
        public void save(Post post) {
            rows.put(post.postId(), post);
        }
    }
}
