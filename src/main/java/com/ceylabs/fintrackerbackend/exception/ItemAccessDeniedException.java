package com.ceylabs.fintrackerbackend.exception;

/** The requested item belongs to another user, or is shared and cannot be changed. Answered with 403. */
public class ItemAccessDeniedException extends RuntimeException {

    public ItemAccessDeniedException(String message) {
        super(message);
    }
}
