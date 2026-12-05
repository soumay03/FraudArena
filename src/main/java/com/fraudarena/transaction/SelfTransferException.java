package com.fraudarena.transaction;

public class SelfTransferException extends RuntimeException {

    public SelfTransferException() {
        super("Sender and receiver must be different accounts.");
    }
}
