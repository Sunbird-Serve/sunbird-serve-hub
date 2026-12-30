package org.sunbird.serve.hub.registry;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Generic client for the Serve RC (Sunbird RC) REST API, following the conventions used by the
 * other SERVE services: {@code <base-url>/<Entity>}, {@code /<Entity>/<osid>} and
 * {@code /<Entity>/search}.
 *
 * <p>The client is independent of any Hub business logic. It moves JSON in and out and maps every
 * failure to a {@link RegistryException}. Request and response bodies are never logged.
 *
 * <p>Reads (get, search) are retried on timeouts and unavailability up to the configured number of
 * attempts. Writes (create, update) are sent exactly once, because a retry after an ambiguous
 * failure could create a duplicate canonical record.
 */
public class RegistryClient {

    private static final Logger log = LoggerFactory.getLogger(RegistryClient.class);
    private static final Pattern ENTITY = Pattern.compile("^[A-Za-z][A-Za-z0-9]{0,63}$");
    private static final Pattern ID = Pattern.compile("^[A-Za-z0-9._-]{1,128}$");

    private final RestClient restClient;
    private final int readAttempts;
    private final Duration retryDelay;

    public RegistryClient(RestClient restClient, int readAttempts, Duration retryDelay) {
        this.restClient = restClient;
        this.readAttempts = Math.max(1, readAttempts);
        this.retryDelay = retryDelay;
    }

    /** Reads one record by osid. Throws {@link RegistryException.Type#NOT_FOUND} if absent. */
    public JsonNode get(String entity, String osid) {
        requireEntity(entity);
        requireId(osid);
        return read("get", entity, () -> restClient.get()
                .uri("/{entity}/{id}", entity, osid)
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .body(JsonNode.class));
    }

    /** Searches an entity. Returns a JSON array, possibly empty. */
    public JsonNode search(String entity, RegistrySearch search) {
        requireEntity(entity);
        JsonNode result = read("search", entity, () -> restClient.post()
                .uri("/{entity}/search", entity)
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .body(search)
                .retrieve()
                .body(JsonNode.class));
        if (result == null || !result.isArray()) {
            throw new RegistryException(RegistryException.Type.INVALID_RESPONSE, 200,
                    "Registry search did not return a list", null);
        }
        return result;
    }

    /** Creates a record and returns its osid. Never retried. */
    public String create(String entity, Object body) {
        requireEntity(entity);
        JsonNode response = write("create", entity, () -> restClient.post()
                .uri("/{entity}", entity)
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(JsonNode.class));
        requireSuccessful(response);
        JsonNode osid = response.path("result").path(entity).path("osid");
        if (!osid.isTextual() || osid.asText().isBlank()) {
            throw new RegistryException(RegistryException.Type.INVALID_RESPONSE, 200,
                    "Registry create response did not contain an osid", null);
        }
        return osid.asText();
    }

    /** Updates a record. Never retried. */
    public void update(String entity, String osid, Object body) {
        requireEntity(entity);
        requireId(osid);
        JsonNode response = write("update", entity, () -> restClient.put()
                .uri("/{entity}/{id}", entity, osid)
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(JsonNode.class));
        requireSuccessful(response);
    }

    private <T> T read(String operation, String entity, Supplier<T> call) {
        RegistryException last = null;
        for (int attempt = 1; attempt <= readAttempts; attempt++) {
            try {
                return execute(operation, entity, attempt, call);
            } catch (RegistryException e) {
                last = e;
                if (!e.isRetryableRead() || attempt == readAttempts) {
                    throw e;
                }
                pause();
            }
        }
        throw last;
    }

    private <T> T write(String operation, String entity, Supplier<T> call) {
        return execute(operation, entity, 1, call);
    }

    private <T> T execute(String operation, String entity, int attempt, Supplier<T> call) {
        long start = System.nanoTime();
        try {
            T result = call.get();
            log.debug("Registry {} {} ok ({} ms)", operation, entity, elapsedMs(start));
            return result;
        } catch (RegistryException e) {
            logFailure(operation, entity, attempt, e, start);
            throw e;
        } catch (ResourceAccessException e) {
            RegistryException mapped = fromIoFailure(e);
            logFailure(operation, entity, attempt, mapped, start);
            throw mapped;
        } catch (RestClientException e) {
            RegistryException mapped = new RegistryException(RegistryException.Type.INVALID_RESPONSE, 0,
                    "Registry response could not be read", e);
            logFailure(operation, entity, attempt, mapped, start);
            throw mapped;
        }
    }

    /** Called by the RestClient status handler. Does not read the response body. */
    static RegistryException fromStatus(HttpStatusCode status) {
        int code = status.value();
        RegistryException.Type type;
        if (code == 401) {
            type = RegistryException.Type.UNAUTHORIZED;
        } else if (code == 403) {
            type = RegistryException.Type.FORBIDDEN;
        } else if (code == 404) {
            type = RegistryException.Type.NOT_FOUND;
        } else if (code == 409) {
            type = RegistryException.Type.CONFLICT;
        } else if (code == 400 || code == 422) {
            type = RegistryException.Type.REJECTED;
        } else if (code == 408 || code == 504) {
            type = RegistryException.Type.TIMEOUT;
        } else if (code == 429 || code == 502 || code == 503) {
            type = RegistryException.Type.UNAVAILABLE;
        } else {
            type = RegistryException.Type.UPSTREAM_ERROR;
        }
        return new RegistryException(type, code, "Registry returned HTTP " + code, null);
    }

    private static RegistryException fromIoFailure(ResourceAccessException e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof HttpTimeoutException || t instanceof SocketTimeoutException) {
                return new RegistryException(RegistryException.Type.TIMEOUT, 0,
                        "Registry request timed out", e);
            }
        }
        return new RegistryException(RegistryException.Type.UNAVAILABLE, 0, "Registry is unreachable", e);
    }

    private static void requireSuccessful(JsonNode response) {
        if (response == null || !response.isObject()) {
            throw new RegistryException(RegistryException.Type.INVALID_RESPONSE, 200,
                    "Registry returned an empty or invalid response", null);
        }
        String status = response.path("params").path("status").asText("");
        if (!status.isEmpty() && !"SUCCESSFUL".equalsIgnoreCase(status)) {
            throw new RegistryException(RegistryException.Type.UPSTREAM_ERROR, 200,
                    "Registry reported an unsuccessful operation", null);
        }
    }

    private void logFailure(String operation, String entity, int attempt, RegistryException e, long start) {
        log.warn("Registry {} {} failed: type={} upstreamStatus={} attempt={} ({} ms)",
                operation, entity, e.getType(), e.getUpstreamStatus(), attempt, elapsedMs(start));
    }

    private void pause() {
        if (retryDelay.isZero()) {
            return;
        }
        try {
            Thread.sleep(retryDelay.toMillis());
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            throw new RegistryException(RegistryException.Type.UNAVAILABLE, 0, "Interrupted", ie);
        }
    }

    private static long elapsedMs(long start) {
        return (System.nanoTime() - start) / 1_000_000;
    }

    private static void requireEntity(String entity) {
        if (entity == null || !ENTITY.matcher(entity).matches()) {
            throw new IllegalArgumentException("Invalid Registry entity name");
        }
    }

    private static void requireId(String id) {
        if (id == null || !ID.matcher(id).matches()) {
            throw new IllegalArgumentException("Invalid Registry record id");
        }
    }
}
