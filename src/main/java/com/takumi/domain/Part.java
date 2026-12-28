package com.takumi.domain;

import java.util.UUID;

/**
 * Abstract base for every catalog part (class diagram, "Parts - Inheritance"). Subclasses add the
 * specs that the compatibility rules compare. Prices are not on Part: they live on PartListing,
 * because one part is sold by several retailers.
 */
public abstract class Part {

    private final UUID partId;
    private final String name;
    private final String brand;
    private final Integer performanceScore;
    private String blurb;

    protected Part(UUID partId, String name, String brand, Integer performanceScore) {
        this.partId = partId;
        this.name = name;
        this.brand = brand;
        this.performanceScore = performanceScore;
    }

    public abstract PartType type();

    public UUID partId() {
        return partId;
    }

    public String name() {
        return name;
    }

    public String brand() {
        return brand;
    }

    /** 0 to 100 score used by the tier and bottleneck checks. Null for parts that are not scored. */
    public Integer performanceScore() {
        return performanceScore;
    }

    /** One plain-language line saying what this part is. Comes from the database. Null until loaded. */
    public String blurb() {
        return blurb;
    }

    /** Called once by the repository that loads the part. */
    public void describe(String blurb) {
        this.blurb = blurb;
    }

    @Override
    public String toString() {
        return type() + ":" + name;
    }
}
