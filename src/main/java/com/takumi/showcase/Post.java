package com.takumi.showcase;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** A build shared in the showcase. The post links to the build, so its parts and prices stay current. */
public record Post(UUID postId, UUID userId, UUID buildId, String title, String description, Instant createdAt,
                   List<String> photos) {
}
