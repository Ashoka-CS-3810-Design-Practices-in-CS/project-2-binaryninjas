package edu.ashoka.library.common;

import org.springframework.http.HttpStatus;

/** Typed domain exception mapped to the uniform error format (A4 ER1-ER8). */
public class ApiException extends RuntimeException {
    private final HttpStatus status;
    private final String code;
    private final String field;

    public ApiException(HttpStatus status, String code, String message) { this(status, code, message, null); }

    public ApiException(HttpStatus status, String code, String message, String field) {
        super(message);
        this.status = status; this.code = code; this.field = field;
    }

    public HttpStatus status() { return status; }
    public String code() { return code; }
    public String field() { return field; }

    public static ApiException notFound(String what) { return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", what + " not found"); }
    public static ApiException badRequest(String msg, String field) { return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION", msg, field); }
    public static ApiException conflict(String code, String msg) { return new ApiException(HttpStatus.CONFLICT, code, msg); }
    public static ApiException forbidden(String msg) { return new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", msg); }
}
