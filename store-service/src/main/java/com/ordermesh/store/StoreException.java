package com.ordermesh.store;

public class StoreException extends RuntimeException {
    public final int status;
    public StoreException(int status, String message) { super(message); this.status = status; }
}
