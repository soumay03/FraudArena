package com.fraudarena.transaction;

public class IdempotencyConflictException extends RuntimeException {

    public IdempotencyConflictException() {
        super("This idempotency key was already used by the sender for a different transfer.");
    }
}
