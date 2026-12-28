package com.takumi.domain;

import java.util.List;

/** Small helpers for looking at the parts of a build. */
public final class Parts {

    private Parts() {
    }

    /** The first part of the given class in the list, or null if the build has none. */
    public static <T extends Part> T first(List<Part> parts, Class<T> type) {
        for (Part part : parts) {
            if (type.isInstance(part)) {
                return type.cast(part);
            }
        }
        return null;
    }

    public static boolean has(List<Part> parts, PartType type) {
        for (Part part : parts) {
            if (part.type() == type) {
                return true;
            }
        }
        return false;
    }
}
