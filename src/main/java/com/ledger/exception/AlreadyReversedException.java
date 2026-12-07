package com.ledger.exception;

public class AlreadyReversedException extends RuntimeException {

    public AlreadyReversedException(String message) {
        super(message);
    }
}
