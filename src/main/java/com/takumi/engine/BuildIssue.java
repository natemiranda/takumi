package com.takumi.engine;

import com.takumi.domain.Part;

/**
 * One problem or piece of advice about a build or cart. {@code part} is the part to fix and
 * {@code conflictingPart} is the part it clashes with. Either can be null: an issue about the whole cart
 * has no part, and many issues have no second part. {@code suggestion} is an optional one-click fix.
 */
public record BuildIssue(IssueType type, Severity severity, PartRef part, PartRef conflictingPart, String message,
                         Suggestion suggestion) {

    public static BuildIssue of(IssueType type, Severity severity, Part part, Part conflictingPart, String message) {
        return of(type, severity, part, conflictingPart, message, null);
    }

    public static BuildIssue of(IssueType type, Severity severity, Part part, Part conflictingPart, String message,
                                Suggestion suggestion) {
        return new BuildIssue(type, severity, PartRef.of(part),
                conflictingPart == null ? null : PartRef.of(conflictingPart), message, suggestion);
    }

    /** An issue that is not about one particular part. */
    public static BuildIssue general(IssueType type, Severity severity, String message) {
        return new BuildIssue(type, severity, null, null, message, null);
    }
}
