package com.methaltech.sacco.subscription;

class PesapalGatewayException extends RuntimeException {
    PesapalGatewayException(String message) {
        super(message);
    }

    PesapalGatewayException(String message, Throwable cause) {
        super(message, cause);
    }
}
