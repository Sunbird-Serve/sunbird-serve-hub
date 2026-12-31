package org.sunbird.serve.hub.common;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.sunbird.serve.hub.registry.RegistryException;

/**
 * Maps every exception to {@link ApiError}. Messages are fixed strings; exception messages,
 * request payloads and rejected values are never copied into responses.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(RegistryException.class)
    ResponseEntity<ApiError> handleRegistry(RegistryException ex, HttpServletRequest request) {
        HttpStatus status = ex.getType().apiStatus();
        String message = switch (ex.getType()) {
            case NOT_FOUND -> "The requested record was not found in the registry.";
            case CONFLICT -> "The registry reported a conflict.";
            case TIMEOUT -> "The registry did not respond in time.";
            case UNAVAILABLE -> "The registry is currently unavailable.";
            default -> "The registry could not complete the request.";
        };
        return respond(status, "REGISTRY_" + ex.getType().name(), message, request.getRequestURI());
    }

    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<ApiError> handleAccessDenied(AccessDeniedException ex, HttpServletRequest request) {
        return respond(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Access is denied.", request.getRequestURI());
    }

    @ExceptionHandler(AuthenticationException.class)
    ResponseEntity<ApiError> handleAuthentication(AuthenticationException ex, HttpServletRequest request) {
        return respond(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Authentication is required.",
                request.getRequestURI());
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiError> handleUnexpected(Exception ex, HttpServletRequest request) {
        log.error("Unhandled exception on {} {}", request.getMethod(), request.getRequestURI(), ex);
        return respond(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR",
                "An unexpected error occurred.", request.getRequestURI());
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<ApiError.Violation> violations = ex.getBindingResult().getFieldErrors().stream()
                .map(e -> new ApiError.Violation(e.getField(), e.getDefaultMessage()))
                .toList();
        ApiError body = ApiError.of(status, "VALIDATION_FAILED", "The request failed validation.",
                path(request), violations);
        return new ResponseEntity<>(body, headers, status);
    }

    /** All remaining Spring MVC exceptions (404, 405, 415, malformed body and so on). */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
            HttpStatusCode statusCode, WebRequest request) {
        HttpStatus status = HttpStatus.resolve(statusCode.value());
        String reason = status != null ? status.getReasonPhrase() : "Error";
        String code = status != null ? status.name() : "ERROR";
        if (statusCode.is5xxServerError()) {
            log.error("Server error on {}", path(request), ex);
        }
        return new ResponseEntity<>(ApiError.of(statusCode, code, reason + ".", path(request)), headers, statusCode);
    }

    private static ResponseEntity<ApiError> respond(HttpStatus status, String code, String message, String path) {
        return ResponseEntity.status(status).body(ApiError.of(status, code, message, path));
    }

    private static String path(WebRequest request) {
        return request instanceof ServletWebRequest swr ? swr.getRequest().getRequestURI() : "";
    }
}
