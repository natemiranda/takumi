package com.takumi.engine;

public enum IssueType {
    // Compatibility rules (OptimizationEngine).
    SOCKET_MISMATCH,
    MEMORY_MISMATCH,
    GPU_TOO_LONG,
    COOLER_TOO_TALL,
    POWER_SHORTFALL,
    BOTTLENECK,
    FORM_FACTOR_MISMATCH,
    // Price and stock advice (BuildService and CartService). PROPOSED in the prototype, not in the deck.
    OUT_OF_STOCK,
    BETTER_PRICE,
    BETTER_VALUE,
    /** The cart holds two of a single-slot part. The prototype labels this type INFO. */
    DUPLICATE_PART
}
