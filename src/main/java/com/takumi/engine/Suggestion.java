package com.takumi.engine;

import java.util.UUID;

/** A one-click fix attached to an issue: switch a build part to another retailer, or swap to another part. */
public record Suggestion(Kind kind, UUID buildPartId, UUID listingId, UUID partId, String label) {

    public enum Kind {
        USE_LISTING,
        SWAP_PART
    }

    public static Suggestion useListing(UUID buildPartId, UUID listingId, String label) {
        return new Suggestion(Kind.USE_LISTING, buildPartId, listingId, null, label);
    }

    public static Suggestion swapPart(UUID partId, String label) {
        return new Suggestion(Kind.SWAP_PART, null, null, partId, label);
    }
}
