package com.takumi.engine;

/** How serious an issue is. A BLOCKING issue stops the build from advancing and disables checkout. */
public enum Severity {
    INFO,
    WARNING,
    BLOCKING
}
