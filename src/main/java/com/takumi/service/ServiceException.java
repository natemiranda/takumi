package com.takumi.service;

/**
 * A request the services refuse. {@code status} is the HTTP status the REST layer will use and
 * {@code code} is the stable machine-readable reason the front end switches on.
 */
public final class ServiceException extends RuntimeException {

    private final int status;
    private final String code;

    public ServiceException(int status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public int status() {
        return status;
    }

    public String code() {
        return code;
    }
}
