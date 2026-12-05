package edu.ashoka.library.common;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Uniform JSON error format: {"error":{"code","message","field","correlationId"}} (A4 ER5, ER8). */
@RestControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private ResponseEntity<Map<String, Object>> body(HttpStatus s, String code, String msg, String field) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("code", code); e.put("message", msg); e.put("field", field);
        e.put("correlationId", UUID.randomUUID().toString().substring(0, 8));
        return ResponseEntity.status(s).body(Map.of("error", e));
    }

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<Map<String, Object>> api(ApiException ex) { return body(ex.status(), ex.code(), ex.getMessage(), ex.field()); }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> validation(MethodArgumentNotValidException ex) {
        var fe = ex.getBindingResult().getFieldErrors().stream().findFirst().orElse(null);
        return body(HttpStatus.BAD_REQUEST, "VALIDATION", fe == null ? "Invalid request" : fe.getField() + " " + fe.getDefaultMessage(), fe == null ? null : fe.getField());
    }

    @ExceptionHandler(DuplicateKeyException.class)
    public ResponseEntity<Map<String, Object>> dup(DuplicateKeyException ex) {
        log.warn("Unique constraint rejected a write: {}", ex.getMostSpecificCause().getMessage());
        return body(HttpStatus.CONFLICT, "CONFLICT", "This change conflicts with an existing record (it may already exist or the copy is no longer available).", null);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Map<String, Object>> denied(AccessDeniedException ex) { return body(HttpStatus.FORBIDDEN, "FORBIDDEN", "You do not have permission for this action.", null); }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Map<String, Object>> tooBig(MaxUploadSizeExceededException ex) { return body(HttpStatus.PAYLOAD_TOO_LARGE, "FILE_TOO_LARGE", "Cover images must be 2 MB or smaller.", "file"); }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Map<String, Object>> noRes(NoResourceFoundException ex) { return body(HttpStatus.NOT_FOUND, "NOT_FOUND", "Endpoint not found", null); }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> other(Exception ex) {
        ResponseEntity<Map<String, Object>> r = body(HttpStatus.INTERNAL_SERVER_ERROR, "SERVER_ERROR", "Something went wrong. Please try again.", null);
        @SuppressWarnings("unchecked") var err = (Map<String, Object>) r.getBody().get("error");
        log.error("Unhandled error [{}]", err.get("correlationId"), ex);
        return r;
    }
}
