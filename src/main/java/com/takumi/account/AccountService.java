package com.takumi.account;

import com.takumi.cart.Cart;
import com.takumi.cart.CartService;
import com.takumi.domain.User;
import com.takumi.repo.BuildRepository;
import com.takumi.repo.Transactions;
import com.takumi.repo.UserRepository;
import com.takumi.service.ServiceException;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Sign up, sign in, profile, password and settings. A visitor starts as a guest user. Registering turns
 * that guest into an account in place. Signing in to an existing account moves the guest's builds and
 * cart into it and removes the guest.
 *
 * <p>Sessions are not handled here: the web layer decides which user a browser is. Methods that sign
 * someone in return the user to use from then on.
 */
public final class AccountService {

    private static final Pattern EMAIL = Pattern.compile("^\\S+@\\S+\\.\\S+$");
    private static final Set<String> LEVELS = Set.of("BEGINNER", "EXPERIENCED");
    private static final Set<String> TEXT_SIZES = Set.of("NORMAL", "LARGE", "EXTRA_LARGE");

    private final UserRepository users;
    private final BuildRepository builds;
    private final CartService carts;
    private final Transactions transactions;

    public AccountService(UserRepository users, BuildRepository builds, CartService carts, Transactions transactions) {
        this.users = users;
        this.builds = builds;
        this.carts = carts;
        this.transactions = transactions;
    }

    public User me(UUID userId) {
        return require(userId);
    }

    /** Turns the current guest into an account. Their builds and cart stay. */
    public User register(UUID userId, String email, String password, String displayName) {
        User current = require(userId);
        String normal = normalise(email);
        if (!EMAIL.matcher(normal).matches()) {
            throw new ServiceException(422, "BAD_EMAIL", "Enter a valid email address.");
        }
        if (password == null || password.length() < 8) {
            throw new ServiceException(422, "WEAK_PASSWORD", "Use at least 8 characters for your password.");
        }
        if (displayName == null || displayName.isBlank()) {
            throw new ServiceException(422, "NAME_REQUIRED", "Enter a display name.");
        }
        if (users.findByEmail(normal).isPresent()) {
            throw new ServiceException(409, "EMAIL_TAKEN", "An account already uses that email.");
        }
        if (!current.isGuest()) {
            throw new ServiceException(409, "ALREADY_SIGNED_IN", "You already have an account. Sign out to make another.");
        }
        User account = current.withProfile(normal, displayName.trim(), current.bio(), current.avatarUrl())
                .withPasswordHash(PasswordHasher.hash(password));
        users.save(account);
        return account;
    }

    /**
     * Checks the password and returns the account to sign in as. If the browser is currently a guest, the
     * guest's builds and cart move to the account and the guest is deleted.
     *
     * @param currentUserId the browser's current user (a guest, or null)
     */
    public User login(UUID currentUserId, String email, String password) {
        User target = users.findByEmail(normalise(email))
                .orElseThrow(() -> new ServiceException(401, "BAD_CREDENTIALS", "No account found with that email."));
        if (!PasswordHasher.matches(password, target.passwordHash())) {
            throw new ServiceException(401, "BAD_CREDENTIALS", "Incorrect password.");
        }
        User current = currentUserId == null ? null : users.find(currentUserId).orElse(null);
        if (current == null || !current.isGuest() || current.userId().equals(target.userId())) {
            return target;
        }
        return transactions.run(() -> adopt(current, target));
    }

    /** Only the fields present in the patch change: email, displayName, bio, avatarUrl. */
    public User updateProfile(UUID userId, Map<String, Object> patch) {
        User u = requireAccount(userId);
        String email = u.email(), name = u.displayName(), bio = u.bio(), avatar = u.avatarUrl();
        if (patch.containsKey("email")) {
            String next = normalise(patch.get("email") == null ? null : patch.get("email").toString());
            if (!EMAIL.matcher(next).matches()) {
                throw new ServiceException(422, "BAD_EMAIL", "Enter a valid email address.");
            }
            if (users.findByEmail(next).filter(x -> !x.userId().equals(u.userId())).isPresent()) {
                throw new ServiceException(409, "EMAIL_TAKEN", "An account already uses that email.");
            }
            email = next;
        }
        if (patch.containsKey("displayName")) {
            Object v = patch.get("displayName");
            if (v == null || v.toString().isBlank()) {
                throw new ServiceException(422, "NAME_REQUIRED", "Enter a display name.");
            }
            name = v.toString().trim();
        }
        if (patch.containsKey("bio")) {
            bio = patch.get("bio") == null ? "" : patch.get("bio").toString();
        }
        if (patch.containsKey("avatarUrl")) {
            avatar = patch.get("avatarUrl") == null ? null : patch.get("avatarUrl").toString();
        }
        User saved = u.withProfile(email, name, bio, avatar);
        users.save(saved);
        return saved;
    }

    public void changePassword(UUID userId, String currentPassword, String newPassword) {
        User u = requireAccount(userId);
        if (currentPassword == null || currentPassword.isEmpty()) {
            throw new ServiceException(422, "PASSWORD_REQUIRED", "Enter your current password.");
        }
        if (newPassword == null || newPassword.length() < 8) {
            throw new ServiceException(422, "WEAK_PASSWORD", "Use at least 8 characters for your new password.");
        }
        if (!PasswordHasher.matches(currentPassword, u.passwordHash())) {
            throw new ServiceException(401, "BAD_CREDENTIALS", "Incorrect password.");
        }
        users.save(u.withPasswordHash(PasswordHasher.hash(newPassword)));
    }

    /** Deletes the account with its builds, posts, cart and orders. The caller then starts a new guest. */
    public void deleteAccount(UUID userId) {
        requireAccount(userId);
        users.delete(userId);
    }

    /**
     * Changes the settings named in the patch: experienceLevel, darkMode, textSize, highContrast,
     * reduceMotion. Other keys are ignored. Works for guests too.
     */
    public User updateSettings(UUID userId, Map<String, Object> patch) {
        User u = require(userId);
        User.Settings s = u.settings();
        String level = s.experienceLevel(), size = s.textSize();
        Boolean dark = s.darkMode();
        boolean contrast = s.highContrast(), motion = s.reduceMotion();
        if (patch.containsKey("experienceLevel")) {
            Object v = patch.get("experienceLevel");
            if (v != null && !LEVELS.contains(v.toString())) {
                throw new ServiceException(422, "BAD_SETTING", "Unknown experience level.");
            }
            level = v == null ? null : v.toString();
        }
        if (patch.containsKey("darkMode")) {
            Object v = patch.get("darkMode");
            if (v != null && !(v instanceof Boolean)) {
                throw new ServiceException(422, "BAD_SETTING", "darkMode must be true, false or null.");
            }
            dark = (Boolean) v;
        }
        if (patch.containsKey("textSize")) {
            Object v = patch.get("textSize");
            if (v == null || !TEXT_SIZES.contains(v.toString())) {
                throw new ServiceException(422, "BAD_SETTING", "Unknown text size.");
            }
            size = v.toString();
        }
        if (patch.containsKey("highContrast")) {
            contrast = bool(patch.get("highContrast"));
        }
        if (patch.containsKey("reduceMotion")) {
            motion = bool(patch.get("reduceMotion"));
        }
        User saved = u.withSettings(new User.Settings(level, dark, size, contrast, motion));
        users.save(saved);
        return saved;
    }

    // ----- Internals -----

    /** Moves the guest's builds and cart into the account, fills any settings the account has not chosen, deletes the guest. */
    private User adopt(User guest, User target) {
        builds.reassign(guest.userId(), target.userId());

        Cart from = carts.cartFor(guest.userId());
        if (!from.items().isEmpty()) {
            Cart into = carts.cartFor(target.userId());
            from.items().forEach(i -> into.items().add(new Cart.Item(UUID.randomUUID(), i.listingId(), i.prebuiltId(), i.quantity())));
            carts.saveCart(into);
        }

        User.Settings t = target.settings(), g = guest.settings();
        User merged = target.withSettings(new User.Settings(
                t.experienceLevel() != null ? t.experienceLevel() : g.experienceLevel(),
                t.darkMode() != null ? t.darkMode() : g.darkMode(),
                t.textSize(), t.highContrast(), t.reduceMotion()));
        users.save(merged);
        users.delete(guest.userId());
        return merged;
    }

    private static boolean bool(Object v) {
        if (!(v instanceof Boolean b)) {
            throw new ServiceException(422, "BAD_SETTING", "That setting must be true or false.");
        }
        return b;
    }

    private static String normalise(String email) {
        return email == null ? "" : email.trim().toLowerCase();
    }

    private User require(UUID userId) {
        return users.find(userId).orElseThrow(() -> new ServiceException(401, "SIGN_IN_REQUIRED", "Sign in to do that."));
    }

    private User requireAccount(UUID userId) {
        User u = require(userId);
        if (u.isGuest()) {
            throw new ServiceException(401, "SIGN_IN_REQUIRED", "Sign in to do that.");
        }
        return u;
    }
}
