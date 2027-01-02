package com.ceylabs.fintrackerbackend.exception;

/** The requested item does not exist. Answered with 404. */
public class ItemNotFoundException extends RuntimeException {

    public ItemNotFoundException(String message) {
        super(message);
    }
}
