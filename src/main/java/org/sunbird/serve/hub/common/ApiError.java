package org.sunbird.serve.hub.common;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;
import org.slf4j.MDC;
import org.springframework.http.HttpStatusCode;

/** The single error body returned by every Serve Hub API error, including security errors. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ApiError(
        Instant timestamp,
        int status,
        String code,
        String message,
        String path,
        String correlationId,
        List<Violation> violations) {

    public record Violation(String field, String message) {
    }

    public static ApiError of(HttpStatusCode status, String code, String message, String path) {
        return of(status, code, message, path, null);
    }

    public static ApiError of(HttpStatusCode status, String code, String message, String path,
            List<Violation> violations) {
        return new ApiError(Instant.now(), status.value(), code, message, path,
                MDC.get(CorrelationIdFilter.MDC_KEY), violations);
    }
}
