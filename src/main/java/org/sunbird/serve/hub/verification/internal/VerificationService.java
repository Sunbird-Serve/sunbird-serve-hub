package org.sunbird.serve.hub.verification.internal;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.sunbird.serve.hub.common.CorrelationIdFilter;
import org.sunbird.serve.hub.verification.api.Awaiting;
import org.sunbird.serve.hub.verification.api.ConsumerId;
import org.sunbird.serve.hub.verification.api.ConsumerVerifications;
import org.sunbird.serve.hub.verification.api.EvidenceReference;
import org.sunbird.serve.hub.verification.api.ResponseResult;
import org.sunbird.serve.hub.verification.api.SubjectRef;
import org.sunbird.serve.hub.verification.api.VerificationCapability;
import org.sunbird.serve.hub.verification.api.VerificationException;
import org.sunbird.serve.hub.verification.api.VerificationException.Reason;
import org.sunbird.serve.hub.verification.api.VerificationId;
import org.sunbird.serve.hub.verification.api.VerificationMethod;
import org.sunbird.serve.hub.verification.api.VerificationOutcome;
import org.sunbird.serve.hub.verification.api.VerificationRequest;
import org.sunbird.serve.hub.verification.api.VerificationStatus;
import org.sunbird.serve.hub.verification.api.VerificationType;
import org.sunbird.serve.hub.verification.api.VerificationView;
import org.sunbird.serve.hub.verification.spi.ChallengeIssued;
import org.sunbird.serve.hub.verification.spi.Completed;
import org.sunbird.serve.hub.verification.spi.InitiationContext;
import org.sunbird.serve.hub.verification.spi.InitiationResult;
import org.sunbird.serve.hub.verification.spi.Pending;
import org.sunbird.serve.hub.verification.spi.PollContext;
import org.sunbird.serve.hub.verification.spi.PollResult;
import org.sunbird.serve.hub.verification.spi.Unavailable;

/**
 * Default implementation of the Verification capability.
 *
 * <p>Concurrency: every state change happens in a transaction holding the row lock
 * ({@code SELECT ... FOR UPDATE}) and re-checks the status after locking, so concurrent or
 * duplicate calls cannot complete a request twice or overwrite an outcome. Adapter calls, which may
 * do I/O, are made outside transactions; their result is applied only if the request is still in
 * the state the call was made for.
 *
 * <p>Logs contain request IDs, consumer, type, method, status and outcome only: never assertion
 * values, subject IDs, responses or challenge secrets.
 */
@Service
class VerificationService implements VerificationCapability {

    private static final Logger log = LoggerFactory.getLogger(VerificationService.class);
    private static final String SYSTEM = "system";

    private final VerificationSettings settings;
    private final VerificationRepository repository;
    private final TransactionTemplate tx;
    private final Clock clock = Clock.systemUTC();

    VerificationService(VerificationSettings settings, VerificationRepository repository, TransactionTemplate tx) {
        this.settings = settings;
        this.repository = repository;
        this.tx = tx;
    }

    @Override
    public ConsumerVerifications forConsumer(ConsumerId consumer) {
        Objects.requireNonNull(consumer, "consumer");
        if (!settings.isConfigured()) {
            throw new VerificationException(Reason.NOT_CONFIGURED);
        }
        settings.requireConsumer(consumer);
        return new Scoped(consumer);
    }

    private Instant now() {
        // PostgreSQL stores microseconds; truncating keeps stored and in-memory values equal.
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private <T> T inTransaction(Supplier<T> work) {
        return tx.execute(status -> work.get());
    }

    /** Operations bound to one consumer. Every lookup is by request ID and consumer. */
    private final class Scoped implements ConsumerVerifications {

        private final ConsumerId consumer;
        private final String actor;

        Scoped(ConsumerId consumer) {
            this.consumer = consumer;
            this.actor = "consumer:" + consumer.value();
        }

        @Override
        public VerificationView request(VerificationRequest request) {
            Objects.requireNonNull(request, "request");
            settings.requirePermitted(consumer, request.type());
            VerificationSettings.MethodSettings method = settings.select(request.type(), request.acceptableMethods());
            Digests digests = settings.digests();

            String type = request.type().code();
            String assertionDigest = digests.assertion(type, request.assertionValue());
            String fingerprint = digests.fingerprint(type, request.subject().namespace(), request.subject().id(),
                    assertionDigest, String.join(",", request.acceptableMethods().stream()
                            .map(VerificationMethod::code).sorted().toList()));

            Optional<RequestRecord> existing = inTransaction(
                    () -> repository.findByIdempotencyKey(consumer.value(), request.idempotencyKey()));
            if (existing.isPresent()) {
                return replay(existing.get(), fingerprint);
            }

            Instant now = now();
            RequestRecord created = RequestRecord.created(UUID.randomUUID(), consumer.value(), request.idempotencyKey(),
                    fingerprint, request.subject().namespace(), request.subject().id(), type, assertionDigest,
                    digests.keyId(), method.method().code(), correlationId(), now, now.plus(method.ttl()));
            try {
                inTransaction(() -> {
                    repository.insert(created);
                    repository.event(created.id(), "CREATED", null, VerificationStatus.REQUESTED, null, null, actor, now);
                    return null;
                });
            } catch (DuplicateKeyException concurrentDuplicate) {
                // Another call with the same idempotency key won the race.
                return replay(inTransaction(() -> repository.findByIdempotencyKey(consumer.value(),
                        request.idempotencyKey())).orElseThrow(), fingerprint);
            }
            log.info("Verification {} created (consumer={}, type={}, method={})", created.id(), consumer, type,
                    created.method());
            return initiateNow(created, request.assertionValue());
        }

        @Override
        public VerificationView initiate(VerificationId id, String assertionValue) {
            Objects.requireNonNull(assertionValue, "assertionValue");
            RequestRecord current = currentOrThrow(id);
            String digest = settings.digests().assertion(current.type(), assertionValue);
            if (!current.digestKeyId().equals(settings.digests().keyId())
                    || !Digests.same(digest, current.assertionDigest())) {
                throw new VerificationException(Reason.ASSERTION_MISMATCH);
            }
            if (current.status() != VerificationStatus.REQUESTED) {
                return inTransaction(() -> view(current));
            }
            return initiateNow(current, assertionValue);
        }

        @Override
        public ResponseResult respond(VerificationId id, String response) {
            Objects.requireNonNull(response, "response");
            return inTransaction(() -> {
                RequestRecord current = lockOrThrow(id);
                Instant now = now();
                if (current.isExpiredAt(now)) {
                    return new ResponseResult(ResponseResult.Result.NOT_ACCEPTING_RESPONSES, view(expire(current, now)));
                }
                if (!current.awaitsResponse()) {
                    return new ResponseResult(ResponseResult.Result.NOT_ACCEPTING_RESPONSES, view(current));
                }
                boolean correct = response.length() <= ChallengeIssued.MAX_SECRET_LENGTH
                        && Digests.same(settings.digests().challenge(current.id(), response), current.challengeDigest());
                if (correct) {
                    RequestRecord done = save(current, current.completed(VerificationOutcome.VERIFIED,
                            "CHALLENGE_PASSED", now), "COMPLETED", "CHALLENGE_PASSED", actor, now);
                    return new ResponseResult(ResponseResult.Result.ACCEPTED, view(done));
                }
                RequestRecord failed = current.failedAttempt(now);
                if (failed.failedAttempts() >= failed.maxAttempts()) {
                    repository.event(current.id(), "RESPONSE_REJECTED", current.status(), current.status(), null,
                            "INCORRECT_RESPONSE", actor, now);
                    RequestRecord done = save(current, failed.completed(VerificationOutcome.NOT_VERIFIED,
                            "ATTEMPTS_EXHAUSTED", now), "COMPLETED", "ATTEMPTS_EXHAUSTED", actor, now);
                    return new ResponseResult(ResponseResult.Result.ATTEMPTS_EXHAUSTED, view(done));
                }
                RequestRecord saved = save(current, failed, "RESPONSE_REJECTED", "INCORRECT_RESPONSE", actor, now);
                return new ResponseResult(ResponseResult.Result.INCORRECT, view(saved));
            });
        }

        @Override
        public VerificationView refresh(VerificationId id) {
            RequestRecord before = currentOrThrow(id);
            if (!before.awaitsProvider()) {
                return inTransaction(() -> view(before));
            }
            Optional<VerificationSettings.MethodSettings> method = methodOf(before);
            PollResult result = method.isEmpty()
                    ? new Unavailable("METHOD_NOT_CONFIGURED")
                    : call(before, "poll", () -> method.get().adapter().poll(new PollContext(
                            new VerificationId(before.id()), new VerificationType(before.type()),
                            before.providerReference())));
            return inTransaction(() -> {
                RequestRecord current = lockOrThrow(new VerificationId(before.id()));
                Instant now = now();
                if (current.isExpiredAt(now)) {
                    return view(expire(current, now));
                }
                if (current.version() != before.version() || !current.awaitsProvider()) {
                    return view(current);
                }
                if (result instanceof Completed c) {
                    return view(complete(current, c, now));
                }
                if (result instanceof Unavailable u) {
                    return view(save(current, current.touched(now), "PROVIDER_UNAVAILABLE", u.reasonCode(),
                            methodActor(current), now));
                }
                return view(current);
            });
        }

        @Override
        public VerificationView cancel(VerificationId id) {
            return inTransaction(() -> {
                RequestRecord current = lockOrThrow(id);
                Instant now = now();
                if (current.isExpiredAt(now)) {
                    return view(expire(current, now));
                }
                if (current.status().isTerminal()) {
                    return view(current);
                }
                return view(save(current, current.cancelled(now), "CANCELLED", null, actor, now));
            });
        }

        @Override
        public Optional<VerificationView> find(VerificationId id) {
            Objects.requireNonNull(id, "id");
            return inTransaction(() -> current(id).map(VerificationService.this::view));
        }

        @Override
        public boolean isVerified(VerificationId id, String assertionValue) {
            Objects.requireNonNull(assertionValue, "assertionValue");
            Optional<RequestRecord> current = inTransaction(() -> current(id));
            if (current.isEmpty() || current.get().outcome() != VerificationOutcome.VERIFIED) {
                return false;
            }
            RequestRecord r = current.get();
            Digests digests = settings.digests();
            return r.digestKeyId().equals(digests.keyId())
                    && Digests.same(digests.assertion(r.type(), assertionValue), r.assertionDigest());
        }

        // ---- helpers ------------------------------------------------------------------------------

        /** Same idempotency key: return the stored request if the parameters match, without side effects. */
        private VerificationView replay(RequestRecord existing, String fingerprint) {
            if (!Digests.same(existing.fingerprint(), fingerprint)) {
                throw new VerificationException(Reason.IDEMPOTENCY_CONFLICT);
            }
            return inTransaction(() -> view(current(new VerificationId(existing.id())).orElseThrow()));
        }

        private VerificationView initiateNow(RequestRecord before, String assertionValue) {
            Optional<VerificationSettings.MethodSettings> method = methodOf(before);
            InitiationResult result = method.isEmpty()
                    ? new Unavailable("METHOD_NOT_CONFIGURED")
                    : call(before, "initiate", () -> method.get().adapter().initiate(new InitiationContext(
                            new VerificationId(before.id()), new VerificationType(before.type()), assertionValue)));
            return inTransaction(() -> {
                RequestRecord current = lockOrThrow(new VerificationId(before.id()));
                Instant now = now();
                if (current.isExpiredAt(now)) {
                    return view(expire(current, now));
                }
                if (current.status() != VerificationStatus.REQUESTED) {
                    // Initiated, completed or cancelled concurrently. Keep what is stored.
                    return view(current);
                }
                if (result instanceof Completed c) {
                    return view(complete(current, c, now));
                }
                if (result instanceof ChallengeIssued challenge) {
                    String digest = settings.digests().challenge(current.id(), challenge.secret());
                    return view(save(current, current.challengeIssued(digest, method.orElseThrow().maxAttempts(), now),
                            "INITIATED", null, actor, now));
                }
                if (result instanceof Pending pending) {
                    return view(save(current, current.pending(pending.providerReference(), now), "INITIATED", null,
                            actor, now));
                }
                Unavailable unavailable = (Unavailable) result;
                return view(save(current, current.touched(now), "INITIATION_FAILED", unavailable.reasonCode(),
                        methodActor(current), now));
            });
        }

        private RequestRecord complete(RequestRecord current, Completed result, Instant now) {
            RequestRecord done = save(current, current.completed(result.outcome(), result.reasonCode(), now),
                    "COMPLETED", result.reasonCode(), methodActor(current), now);
            for (EvidenceReference evidence : new LinkedHashSet<>(result.evidence())) {
                repository.evidence(current.id(), evidence, now);
            }
            return done;
        }

        /** Loads the request for this consumer, applying lazy expiry. Must run in a transaction. */
        private Optional<RequestRecord> current(VerificationId id) {
            Optional<RequestRecord> found = repository.find(id.value(), consumer.value());
            Instant now = now();
            if (found.isPresent() && found.get().isExpiredAt(now)) {
                RequestRecord locked = repository.lock(id.value(), consumer.value()).orElseThrow();
                return Optional.of(locked.isExpiredAt(now) ? expire(locked, now) : locked);
            }
            return found;
        }

        private RequestRecord currentOrThrow(VerificationId id) {
            Objects.requireNonNull(id, "id");
            return inTransaction(() -> current(id)).orElseThrow(() -> new VerificationException(Reason.NOT_FOUND));
        }

        private RequestRecord lockOrThrow(VerificationId id) {
            Objects.requireNonNull(id, "id");
            return repository.lock(id.value(), consumer.value())
                    .orElseThrow(() -> new VerificationException(Reason.NOT_FOUND));
        }
    }

    // ---- shared helpers -------------------------------------------------------------------------

    private RequestRecord expire(RequestRecord current, Instant now) {
        return save(current, current.expired(now), "EXPIRED", null, SYSTEM, now);
    }

    /** Persists a change and its audit event in the caller's transaction. */
    private RequestRecord save(RequestRecord before, RequestRecord after, String event, String reason, String actor,
            Instant now) {
        RequestRecord stored = repository.update(after);
        repository.event(before.id(), event, before.status(), after.status(), after.outcome(), reason, actor, now);
        if (before.status() != after.status()) {
            log.info("Verification {} {} -> {} (consumer={}, type={}, method={}, outcome={}, reason={})",
                    before.id(), before.status(), after.status(), before.consumerId(), before.type(), before.method(),
                    after.outcome(), reason);
        }
        return stored;
    }

    private Optional<VerificationSettings.MethodSettings> methodOf(RequestRecord r) {
        return settings.method(new VerificationType(r.type()), new VerificationMethod(r.method()));
    }

    private static String methodActor(RequestRecord r) {
        return "method:" + r.method();
    }

    /** Calls an adapter. Failures become Unavailable; only the exception class is logged. */
    private static <T> T call(RequestRecord r, String operation, Supplier<T> adapterCall) {
        try {
            T result = adapterCall.get();
            if (result == null) {
                log.warn("Verification {} method {} returned no result from {}", r.id(), r.method(), operation);
                @SuppressWarnings("unchecked")
                T unavailable = (T) new Unavailable("ADAPTER_RETURNED_NOTHING");
                return unavailable;
            }
            return result;
        } catch (RuntimeException e) {
            log.warn("Verification {} method {} failed in {}: {}", r.id(), r.method(), operation, e.getClass().getName());
            @SuppressWarnings("unchecked")
            T unavailable = (T) new Unavailable("ADAPTER_ERROR");
            return unavailable;
        }
    }

    private static String correlationId() {
        String id = MDC.get(CorrelationIdFilter.MDC_KEY);
        return id == null || id.length() > 64 ? null : id;
    }

    private VerificationView view(RequestRecord r) {
        Awaiting awaiting = switch (r.status()) {
            case REQUESTED -> Awaiting.INITIATION;
            case IN_PROGRESS -> r.challengeDigest() != null ? Awaiting.RESPONSE : Awaiting.PROVIDER;
            default -> Awaiting.NOTHING;
        };
        List<EvidenceReference> evidence = r.status() == VerificationStatus.COMPLETED
                ? repository.evidenceOf(r.id())
                : List.of();
        Optional<Integer> remaining = r.maxAttempts() != null && r.status() == VerificationStatus.IN_PROGRESS
                ? Optional.of(r.maxAttempts() - r.failedAttempts())
                : Optional.empty();
        return new VerificationView(new VerificationId(r.id()), new SubjectRef(r.subjectNamespace(), r.subjectId()),
                new VerificationType(r.type()), new VerificationMethod(r.method()), r.status(), awaiting,
                Optional.ofNullable(r.outcome()), Optional.ofNullable(r.outcomeReason()), evidence, remaining,
                r.createdAt(), r.updatedAt(), Optional.ofNullable(r.completedAt()), r.expiresAt());
    }
}
