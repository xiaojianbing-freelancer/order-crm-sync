package com.example.crmsync.crm;

public class CrmException extends RuntimeException {

    private final boolean retryable;

    public CrmException(String message, boolean retryable, Throwable cause) {
        super(message, cause);
        this.retryable = retryable;
    }

    /** 5xx, 429 and network errors are worth retrying; other 4xx mean our request is wrong. */
    public boolean isRetryable() {
        return retryable;
    }
}
