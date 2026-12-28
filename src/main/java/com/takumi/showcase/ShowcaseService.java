package com.takumi.showcase;

import com.takumi.build.Build;
import com.takumi.build.BuildPart;
import com.takumi.build.BuildService;
import com.takumi.build.BuildView;
import com.takumi.cart.CartService;
import com.takumi.cart.CartView;
import com.takumi.domain.User;
import com.takumi.repo.PostRepository;
import com.takumi.repo.UserRepository;
import com.takumi.service.ServiceException;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

/** Publishing builds to the showcase, reading posts, and copying a post's parts into your cart. */
public final class ShowcaseService {

    /** A post with its author and the current price and tier of its build. */
    public record PostView(Post post, User author, java.math.BigDecimal totalPrice,
                           com.takumi.engine.Tier tier, BuildView build) {
    }

    private final PostRepository posts;
    private final UserRepository users;
    private final BuildService buildService;
    private final CartService cartService;
    private final Clock clock;

    public ShowcaseService(PostRepository posts, UserRepository users, BuildService buildService,
                           CartService cartService, Clock clock) {
        this.posts = posts;
        this.users = users;
        this.buildService = buildService;
        this.cartService = cartService;
        this.clock = clock;
    }

    /** Publishes one of your builds. Needs an account. A build can be published once. */
    public PostView publish(UUID userId, UUID buildId, String title, String description, List<String> photos) {
        return publishAt(userId, buildId, title, description, photos, clock.instant());
    }

    /** Like {@link #publish} with a chosen post time. The sample data uses it to give its posts a fixed order. */
    public PostView publishAt(UUID userId, UUID buildId, String title, String description, List<String> photos,
                              java.time.Instant createdAt) {
        User user = users.find(userId)
                .orElseThrow(() -> new ServiceException(401, "SIGN_IN_REQUIRED", "Sign in to do that."));
        if (user.isGuest()) {
            throw new ServiceException(401, "SIGN_IN_REQUIRED", "Sign in to do that.");
        }
        Build build = buildService.requireOwned(userId, buildId);
        if (build.parts().isEmpty()) {
            throw new ServiceException(422, "EMPTY_BUILD", "Add at least one part before publishing.");
        }
        if (posts.findByBuild(buildId).isPresent()) {
            throw new ServiceException(409, "ALREADY_PUBLISHED", "This build is already in the showcase.");
        }
        if (title == null || title.isBlank()) {
            throw new ServiceException(422, "TITLE_REQUIRED", "Give your post a title.");
        }
        Post post = new Post(UUID.randomUUID(), userId, buildId, title.trim(),
                description == null ? "" : description.trim(), createdAt, photos == null ? List.of() : photos);
        posts.save(post);
        buildService.markPublished(userId, buildId);
        return view(post, true);
    }

    /** Every post, newest first. */
    public List<PostView> list() {
        return posts.findAll().stream().map(p -> view(p, false)).toList();
    }

    public PostView get(UUID postId) {
        return view(require(postId), true);
    }

    /** Adds every part of the post's build to the caller's cart, at each part's listing. Guests can do this. */
    public CartView copyToCart(UUID userId, UUID postId) {
        Post post = require(postId);
        Build build = buildService.requireOwned(post.userId(), post.buildId());
        com.takumi.cart.Cart cart = cartService.cartFor(userId);
        for (BuildPart bp : build.parts()) {
            cartService.pushListing(cart, buildService.listingFor(bp).listingId(), bp.quantity());
        }
        cartService.saveCart(cart);
        return cartService.view(cart);
    }

    private Post require(UUID postId) {
        return posts.find(postId).orElseThrow(() -> new ServiceException(404, "NOT_FOUND", "That post no longer exists."));
    }

    private PostView view(Post post, boolean withBuild) {
        Build build = buildService.requireOwned(post.userId(), post.buildId());
        BuildView bv = buildService.viewOf(build);
        User author = users.find(post.userId()).orElseThrow();
        return new PostView(post, author, bv.totalPrice(), bv.tier(), withBuild ? bv : null);
    }
}
