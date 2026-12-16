package ru.cus.server;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

final class ApiException extends ResponseStatusException {
    ApiException(HttpStatus status, String reason) { super(status, reason); }
    static ApiException bad(String reason) { return new ApiException(HttpStatus.BAD_REQUEST, reason); }
    static ApiException conflict(String reason) { return new ApiException(HttpStatus.CONFLICT, reason); }
}
