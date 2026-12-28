package com.takumi.repo;

import com.takumi.build.Build;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Stores builds together with their parts and issues. Returned builds are copies: change one, then save it. */
public interface BuildRepository {

    Optional<Build> find(UUID buildId);

    List<Build> findByUser(UUID userId);

    /** Inserts or updates the build and replaces its parts and issues. */
    void save(Build build);

    /** Gives every build owned by {@code from} to {@code to}. Used when a guest signs in. */
    void reassign(UUID from, UUID to);

    /** Deletes the build, its parts and its issues. */
    void delete(UUID buildId);
}
