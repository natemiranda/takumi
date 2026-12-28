package com.takumi.repo;

import com.takumi.showcase.Post;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Showcase posts. A post disappears with its build or its author, as the database cascades. */
public interface PostRepository {

    Optional<Post> find(UUID postId);

    Optional<Post> findByBuild(UUID buildId);

    /** All posts, newest first. Posts with the same time keep the order they were saved in. */
    List<Post> findAll();

    /** Inserts the post and its photos. */
    void save(Post post);
}
