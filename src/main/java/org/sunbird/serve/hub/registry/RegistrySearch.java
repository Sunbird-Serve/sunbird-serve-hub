package org.sunbird.serve.hub.registry;

import java.util.Map;

/**
 * Serve RC search request: {@code {"offset":0,"limit":10,"filters":{"field":{"eq":"value"}}}}.
 */
public record RegistrySearch(int offset, int limit, Map<String, Map<String, Object>> filters) {

    public RegistrySearch {
        if (offset < 0 || limit < 1) {
            throw new IllegalArgumentException("offset must be >= 0 and limit >= 1");
        }
        filters = filters == null ? Map.of() : Map.copyOf(filters);
    }

    public static RegistrySearch whereEquals(String field, Object value, int limit) {
        return new RegistrySearch(0, limit, Map.of(field, Map.of("eq", value)));
    }
}
