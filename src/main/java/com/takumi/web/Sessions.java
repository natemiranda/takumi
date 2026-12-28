package com.takumi.web;

import com.takumi.domain.User;
import com.takumi.repo.UserRepository;

import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Remembers which user each browser is. A session starts as a new guest and keeps that guest until the
 * browser signs in. Sessions live in memory, so restarting the server signs everyone out.
 */
final class Sessions {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final Map<String, Session> byToken = new ConcurrentHashMap<>();
    private final UserRepository users;

    Sessions(UserRepository users) {
        this.users = users;
    }

    /** The session for this cookie token, or a new guest session if the token is missing or unknown. */
    Session resolve(String token) {
        Session existing = token == null ? null : byToken.get(token);
        if (existing != null && users.find(existing.userId()).isPresent()) {
            return existing;
        }
        return create();
    }

    boolean isKnown(String token) {
        return token != null && byToken.containsKey(token);
    }

    private Session create() {
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        Session session = new Session(HexFormat.of().formatHex(bytes), newGuest().userId());
        byToken.put(session.token(), session);
        return session;
    }

    User newGuest() {
        User guest = new User(UUID.randomUUID(), null, "Guest", null);
        users.save(guest);
        return guest;
    }
}
