package org.sunbird.serve.hub.verification.internal;

import java.time.Duration;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.sunbird.serve.hub.verification.api.ConsumerId;
import org.sunbird.serve.hub.verification.api.VerificationException;
import org.sunbird.serve.hub.verification.api.VerificationException.Reason;
import org.sunbird.serve.hub.verification.api.VerificationMethod;
import org.sunbird.serve.hub.verification.api.VerificationType;
import org.sunbird.serve.hub.verification.spi.VerificationMethodAdapter;

/**
 * Resolved, validated verification configuration, and deterministic method selection.
 *
 * <p>Any inconsistency fails startup, so that a misconfiguration never turns into a weaker or
 * missing verification at runtime.
 */
@Component
class VerificationSettings {

    private static final Logger log = LoggerFactory.getLogger(VerificationSettings.class);
    private static final Duration MAX_TTL = Duration.ofDays(30);

    record MethodSettings(VerificationMethod method, Duration ttl, int maxAttempts, VerificationMethodAdapter adapter) {
    }

    private static final Duration MIN_LEASE = Duration.ofSeconds(5);
    private static final Duration MAX_LEASE = Duration.ofMinutes(30);

    private final Digests digests;
    private final Map<VerificationType, List<MethodSettings>> methodsByType;
    private final Map<ConsumerId, Set<VerificationType>> consumers;
    private final Map<String, ConsumerId> consumersByService;
    private final Duration initiationLease;

    VerificationSettings(VerificationProperties props, ObjectProvider<VerificationMethodAdapter> adapterBeans) {
        if (props.initiationLease().compareTo(MIN_LEASE) < 0 || props.initiationLease().compareTo(MAX_LEASE) > 0) {
            throw fail("initiation-lease must be between " + MIN_LEASE + " and " + MAX_LEASE);
        }
        this.initiationLease = props.initiationLease();
        Map<VerificationMethod, VerificationMethodAdapter> adapters = new LinkedHashMap<>();
        adapterBeans.orderedStream().forEach(adapter -> {
            if (adapters.putIfAbsent(adapter.method(), adapter) != null) {
                throw fail("more than one adapter implements method " + adapter.method());
            }
        });

        Map<VerificationMethod, VerificationProperties.MethodConfig> methodConfigs = new LinkedHashMap<>();
        for (VerificationProperties.MethodConfig m : props.methods()) {
            VerificationMethod method = parse(() -> new VerificationMethod(m.method()), "method " + m.method());
            if (methodConfigs.putIfAbsent(method, m) != null) {
                throw fail("method " + method + " is configured more than once");
            }
            if (m.ttl().isNegative() || m.ttl().isZero() || m.ttl().compareTo(MAX_TTL) > 0) {
                throw fail("ttl of method " + method + " must be positive and at most " + MAX_TTL);
            }
        }

        Map<VerificationType, List<MethodSettings>> byType = new LinkedHashMap<>();
        for (VerificationProperties.TypeConfig t : props.types()) {
            VerificationType type = parse(() -> new VerificationType(t.type()), "type " + t.type());
            if (byType.containsKey(type)) {
                throw fail("type " + type + " is configured more than once");
            }
            List<MethodSettings> chain = t.methods().stream().map(code -> {
                VerificationMethod method = parse(() -> new VerificationMethod(code), "method " + code);
                VerificationProperties.MethodConfig cfg = methodConfigs.get(method);
                if (cfg == null) {
                    throw fail("type " + type + " uses method " + method + ", which has no entry in serve.hub.verification.methods");
                }
                VerificationMethodAdapter adapter = adapters.get(method);
                if (adapter == null) {
                    throw fail("type " + type + " uses method " + method + ", which has no adapter");
                }
                if (!adapter.supportedTypes().contains(type)) {
                    throw fail("the adapter for method " + method + " does not support type " + type);
                }
                return new MethodSettings(method, cfg.ttl(), cfg.maxAttempts(), adapter);
            }).toList();
            if (chain.stream().map(MethodSettings::method).distinct().count() != chain.size()) {
                throw fail("type " + type + " lists a method more than once");
            }
            byType.put(type, chain);
        }

        Map<ConsumerId, Set<VerificationType>> consumerTypes = new LinkedHashMap<>();
        Map<String, ConsumerId> byService = new LinkedHashMap<>();
        for (VerificationProperties.ConsumerConfig c : props.consumers()) {
            ConsumerId id = parse(() -> new ConsumerId(c.id()), "consumer " + c.id());
            if (c.serviceClientId() != null && !c.serviceClientId().isBlank()
                    && byService.putIfAbsent(c.serviceClientId(), id) != null) {
                throw fail("service client " + c.serviceClientId() + " is mapped to more than one consumer");
            }
            Set<VerificationType> types = c.types().stream()
                    .map(code -> parse(() -> new VerificationType(code), "type " + code))
                    .collect(Collectors.toUnmodifiableSet());
            for (VerificationType type : types) {
                if (!byType.containsKey(type)) {
                    throw fail("consumer " + id + " is permitted type " + type + ", which is not configured");
                }
            }
            if (consumerTypes.putIfAbsent(id, types) != null) {
                throw fail("consumer " + id + " is configured more than once");
            }
        }

        boolean anythingConfigured = !byType.isEmpty() || !consumerTypes.isEmpty();
        if (StringUtils.hasText(props.digestKey())) {
            byte[] key;
            try {
                key = Base64.getDecoder().decode(props.digestKey().trim());
            } catch (IllegalArgumentException e) {
                throw fail("serve.hub.verification.digest-key is not valid base64");
            }
            if (key.length < Digests.MIN_KEY_BYTES) {
                throw fail("serve.hub.verification.digest-key must decode to at least " + Digests.MIN_KEY_BYTES + " bytes");
            }
            this.digests = new Digests(key, props.digestKeyId());
        } else if (anythingConfigured) {
            throw fail("serve.hub.verification.digest-key is required when verification types or consumers are configured");
        } else {
            this.digests = null;
        }

        this.methodsByType = Collections.unmodifiableMap(byType);
        this.consumers = Collections.unmodifiableMap(consumerTypes);
        this.consumersByService = Collections.unmodifiableMap(byService);
        if (digests == null) {
            log.info("Verification module is inert: no digest key, types or consumers configured");
        } else {
            log.info("Verification module configured: types={}, consumers={}", byType.keySet(), consumerTypes.keySet());
        }
    }

    boolean isConfigured() {
        return digests != null;
    }

    Duration initiationLease() {
        return initiationLease;
    }

    /** The consumer a remote service is configured to act as, by its Keycloak client ID. */
    Optional<ConsumerId> consumerForService(String serviceClientId) {
        return Optional.ofNullable(consumersByService.get(serviceClientId));
    }

    Digests digests() {
        if (digests == null) {
            throw new VerificationException(Reason.NOT_CONFIGURED);
        }
        return digests;
    }

    void requireConsumer(ConsumerId consumer) {
        if (!consumers.containsKey(consumer)) {
            throw new VerificationException(Reason.CONSUMER_NOT_REGISTERED);
        }
    }

    /** Rejects types the deployment does not support, then types the consumer may not request. */
    void requirePermitted(ConsumerId consumer, VerificationType type) {
        if (!methodsByType.containsKey(type)) {
            throw new VerificationException(Reason.UNSUPPORTED_TYPE);
        }
        if (!consumers.getOrDefault(consumer, Set.of()).contains(type)) {
            throw new VerificationException(Reason.TYPE_NOT_PERMITTED);
        }
    }

    /**
     * Picks the first configured method for the type that the consumer accepts. Deterministic: the
     * same configuration and constraints always give the same method. There is no fallback to
     * another method when a provider is unavailable.
     */
    MethodSettings select(VerificationType type, Set<VerificationMethod> acceptable) {
        List<MethodSettings> chain = methodsByType.get(type);
        if (chain == null) {
            throw new VerificationException(Reason.UNSUPPORTED_TYPE);
        }
        return chain.stream()
                .filter(m -> acceptable.isEmpty() || acceptable.contains(m.method()))
                .findFirst()
                .orElseThrow(() -> new VerificationException(Reason.NO_ACCEPTABLE_METHOD));
    }

    /** The settings for a method stored on an existing request, if it is still configured for the type. */
    Optional<MethodSettings> method(VerificationType type, VerificationMethod method) {
        return methodsByType.getOrDefault(type, List.of()).stream().filter(m -> m.method().equals(method)).findFirst();
    }

    private static <T> T parse(java.util.function.Supplier<T> parser, String what) {
        try {
            return parser.get();
        } catch (IllegalArgumentException e) {
            throw fail("invalid " + what);
        }
    }

    private static IllegalStateException fail(String message) {
        return new IllegalStateException("Invalid verification configuration: " + message);
    }
}
