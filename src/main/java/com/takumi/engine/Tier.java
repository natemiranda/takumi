package com.takumi.engine;

/** Performance tier of a build, from the weighted CPU and GPU score. */
public enum Tier {
    ENTRY_LEVEL(45),
    MID_RANGE(70),
    HIGH_END(85),
    ENTHUSIAST(Double.POSITIVE_INFINITY);

    private final double upperLimit;

    Tier(double upperLimit) {
        this.upperLimit = upperLimit;
    }

    /** The first tier whose limit is above the score. A score equal to a limit moves up to the next tier. */
    public static Tier forScore(double score) {
        for (Tier tier : values()) {
            if (score < tier.upperLimit) {
                return tier;
            }
        }
        return ENTHUSIAST;
    }
}
