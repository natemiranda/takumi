package com.takumi.engine;

import com.takumi.domain.Part;

import java.util.UUID;

/** A light reference to a part, carried on an issue so the front end can highlight the right slot. */
public record PartRef(UUID partId, String name, String categorySlug, String slotLabel) {

    public static PartRef of(Part part) {
        return new PartRef(part.partId(), part.name(), part.type().slug(), part.type().slotLabel());
    }
}
