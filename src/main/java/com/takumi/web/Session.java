package com.takumi.web;

import java.util.UUID;

/** One browser's session. Starts as a guest user. Signing in or out changes which user it points at. */
final class Session {

    private final String token;
    private UUID userId;

    Session(String token, UUID userId) {
        this.token = token;
        this.userId = userId;
    }

    String token() {
        return token;
    }

    UUID userId() {
        return userId;
    }

    void setUserId(UUID userId) {
        this.userId = userId;
    }
}
