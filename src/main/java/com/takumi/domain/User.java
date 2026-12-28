package com.takumi.domain;

import java.util.UUID;

/**
 * A person using Takumi. A guest is a user with no email: they can build and fill a cart, but saving a
 * build, checking out and publishing need an account.
 *
 * @param avatarUrl    may be null
 * @param passwordHash null for guests and for accounts made without a password (the showcase authors)
 */
public record User(UUID userId, String email, String displayName, String avatarUrl, String bio, String passwordHash,
                   Settings settings) {

    /**
     * Display and experience settings.
     *
     * @param experienceLevel BEGINNER, EXPERIENCED, or null when the user has not chosen
     * @param darkMode        null means follow the device
     * @param textSize        NORMAL, LARGE or EXTRA_LARGE
     */
    public record Settings(String experienceLevel, Boolean darkMode, String textSize, boolean highContrast,
                           boolean reduceMotion) {

        public static final Settings BLANK = new Settings(null, null, "NORMAL", false, false);

        public Settings withExperienceLevel(String level) {
            return new Settings(level, darkMode, textSize, highContrast, reduceMotion);
        }
    }

    /** A user with no avatar, no bio, no password and default settings except the experience level. */
    public User(UUID userId, String email, String displayName, String experienceLevel) {
        this(userId, email, displayName, null, "", null, Settings.BLANK.withExperienceLevel(experienceLevel));
    }

    public boolean isGuest() {
        return email == null;
    }

    public String experienceLevel() {
        return settings.experienceLevel();
    }

    public User withSettings(Settings next) {
        return new User(userId, email, displayName, avatarUrl, bio, passwordHash, next);
    }

    public User withProfile(String email, String displayName, String bio, String avatarUrl) {
        return new User(userId, email, displayName, avatarUrl, bio, passwordHash, settings);
    }

    public User withPasswordHash(String hash) {
        return new User(userId, email, displayName, avatarUrl, bio, hash, settings);
    }
}
