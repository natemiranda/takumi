package com.takumi.repo.jdbc;

/** A database call failed. Wraps the checked SQLException so the services do not have to declare it. */
public class DataAccessException extends RuntimeException {

    public DataAccessException(String message, Throwable cause) {
        super(message, cause);
    }
}
