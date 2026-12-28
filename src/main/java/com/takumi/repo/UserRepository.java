package com.takumi.repo;

import com.takumi.domain.User;

import java.util.Optional;
import java.util.UUID;

public interface UserRepository {

    Optional<User> find(UUID userId);

    /** Finds an account by email, ignoring case. Guests have no email and are never found. */
    Optional<User> findByEmail(String email);

    void save(User user);

    /** Deletes the user and everything that belongs to them: settings, builds (with their posts), cart and orders. */
    void delete(UUID userId);
}
