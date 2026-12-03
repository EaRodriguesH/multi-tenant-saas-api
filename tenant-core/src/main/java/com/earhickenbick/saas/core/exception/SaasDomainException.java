package com.earhickenbick.saas.core.exception;

public class SaasDomainException extends RuntimeException {
    private final String errorCode;

    public SaasDomainException(String errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public String errorCode() {
        return errorCode;
    }
}
