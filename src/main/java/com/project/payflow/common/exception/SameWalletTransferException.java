package com.project.payflow.common.exception;

public class SameWalletIdException extends RuntimeException {
    public SameWalletIdException(String message) {
        super(message);
    }
}
