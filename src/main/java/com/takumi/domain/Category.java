package com.takumi.domain;

/** A catalog category, such as CPUs or Storage. The blurb is the plain-language explanation shown to beginners. */
public record Category(PartType type, String name, String beginnerBlurb) {

    public String slug() {
        return type.slug();
    }
}
