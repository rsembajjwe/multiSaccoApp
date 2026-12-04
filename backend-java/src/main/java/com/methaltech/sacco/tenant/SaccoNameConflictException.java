package com.methaltech.sacco.tenant;

import com.methaltech.sacco.api.ApiErrorResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

class SaccoNameConflictException extends RuntimeException {}

@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
class SaccoNameConflictAdvice {
    @ExceptionHandler(SaccoNameConflictException.class)
    ResponseEntity<ApiErrorResponse> nameConflict() {
        return ResponseEntity.status(409).body(ApiErrorResponse.of(409, "SACCO_NAME_TOO_SIMILAR",
                "This name is already registered or too similar to an existing SACCO. Choose a more distinctive name."));
    }
}
