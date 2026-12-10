package com.methaltech.sacco.notification;

final class InsufficientSmsBalanceException extends IllegalStateException {

    InsufficientSmsBalanceException(String message) {
        super(message);
    }
}
