package org.sunbird.serve.hub.verification.internal;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.sunbird.serve.hub.verification.api.EvidenceReference;
import org.sunbird.serve.hub.verification.api.VerificationOutcome;
import org.sunbird.serve.hub.verification.api.VerificationStatus;

/**
 * Persistence of verification requests, events, evidence and the digest key check in the module's
 * own schema. Plain JDBC: the schema name is configurable, conditional updates express the
 * lifecycle precisely, and no JPA entity leaves the module. Must be called inside a transaction.
 */
@Repository
class VerificationRepository {

    private static final String COLUMNS = "id, consumer_id, idempotency_key, request_fingerprint, subject_namespace, "
            + "subject_id, verification_type, assertion_digest, digest_key_id, method, status, outcome, outcome_reason, "
            + "challenge_digest, failed_attempts, max_attempts, provider_reference, initiation_token, "
            + "initiation_lease_until, correlation_id, version, created_at, updated_at, initiated_at, completed_at, "
            + "ended_at, expires_at";

    private final JdbcClient jdbc;
    private final String requests;
    private final String events;
    private final String evidence;
    private final String keys;

    VerificationRepository(JdbcClient jdbc, VerificationProperties properties) {
        this.jdbc = jdbc;
        // The schema name is validated by VerificationProperties (lower-case identifier), so it is
        // safe to place in SQL.
        String schema = properties.schema();
        this.requests = schema + ".verification_request";
        this.events = schema + ".verification_event";
        this.evidence = schema + ".verification_evidence";
        this.keys = schema + ".verification_digest_key";
    }

    void insert(RequestRecord r) {
        jdbc.sql("INSERT INTO " + requests + " (id, consumer_id, idempotency_key, request_fingerprint, subject_namespace, "
                        + "subject_id, verification_type, assertion_digest, digest_key_id, method, status, failed_attempts, "
                        + "initiation_token, initiation_lease_until, correlation_id, version, created_at, updated_at, "
                        + "expires_at) VALUES (:id, :consumer, :key, :fingerprint, :ns, :subject, :type, :assertion, "
                        + ":keyId, :method, :status, 0, :token, :lease, :correlation, 0, :created, :updated, :expires)")
                .param("id", r.id())
                .param("consumer", r.consumerId())
                .param("key", r.idempotencyKey())
                .param("fingerprint", r.fingerprint())
                .param("ns", r.subjectNamespace())
                .param("subject", r.subjectId())
                .param("type", r.type())
                .param("assertion", r.assertionDigest())
                .param("keyId", r.digestKeyId())
                .param("method", r.method())
                .param("status", r.status().name())
                .param("token", r.initiationToken())
                .param("lease", ts(r.initiationLeaseUntil()))
                .param("correlation", r.correlationId())
                .param("created", ts(r.createdAt()))
                .param("updated", ts(r.updatedAt()))
                .param("expires", ts(r.expiresAt()))
                .update();
    }

    /**
     * Writes the mutable columns if the row still has the expected version, and returns the stored
     * record with the new version. Callers hold the row lock, so a mismatch indicates a bug.
     */
    RequestRecord update(RequestRecord r) {
        int rows = jdbc.sql("UPDATE " + requests + " SET status = :status, outcome = :outcome, outcome_reason = :reason, "
                        + "challenge_digest = :challenge, failed_attempts = :failed, max_attempts = :max, "
                        + "provider_reference = :reference, initiation_token = :token, initiation_lease_until = :lease, "
                        + "updated_at = :updated, initiated_at = :initiated, completed_at = :completed, ended_at = :ended, "
                        + "version = version + 1 WHERE id = :id AND version = :version")
                .param("status", r.status().name())
                .param("outcome", r.outcome() == null ? null : r.outcome().name())
                .param("reason", r.outcomeReason())
                .param("challenge", r.challengeDigest())
                .param("failed", r.failedAttempts())
                .param("max", r.maxAttempts())
                .param("reference", r.providerReference())
                .param("token", r.initiationToken())
                .param("lease", ts(r.initiationLeaseUntil()))
                .param("updated", ts(r.updatedAt()))
                .param("initiated", ts(r.initiatedAt()))
                .param("completed", ts(r.completedAt()))
                .param("ended", ts(r.endedAt()))
                .param("id", r.id())
                .param("version", r.version())
                .update();
        if (rows != 1) {
            throw new IllegalStateException("Verification request " + r.id() + " was modified concurrently");
        }
        return new RequestRecord(r.id(), r.consumerId(), r.idempotencyKey(), r.fingerprint(), r.subjectNamespace(),
                r.subjectId(), r.type(), r.assertionDigest(), r.digestKeyId(), r.method(), r.status(), r.outcome(),
                r.outcomeReason(), r.challengeDigest(), r.failedAttempts(), r.maxAttempts(), r.providerReference(),
                r.initiationToken(), r.initiationLeaseUntil(), r.correlationId(), r.version() + 1, r.createdAt(),
                r.updatedAt(), r.initiatedAt(), r.completedAt(), r.endedAt(), r.expiresAt());
    }

    Optional<RequestRecord> find(UUID id, String consumer) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM " + requests + " WHERE id = :id AND consumer_id = :consumer")
                .param("id", id).param("consumer", consumer).query(ROW).optional();
    }

    /** Reads and locks the row for the rest of the transaction. */
    Optional<RequestRecord> lock(UUID id, String consumer) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM " + requests
                        + " WHERE id = :id AND consumer_id = :consumer FOR UPDATE")
                .param("id", id).param("consumer", consumer).query(ROW).optional();
    }

    Optional<RequestRecord> findByIdempotencyKey(String consumer, String key) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM " + requests
                        + " WHERE consumer_id = :consumer AND idempotency_key = :key")
                .param("consumer", consumer).param("key", key).query(ROW).optional();
    }

    void event(UUID requestId, String type, VerificationStatus from, VerificationStatus to,
            VerificationOutcome outcome, String reason, String actor, Instant at) {
        jdbc.sql("INSERT INTO " + events + " (request_id, event_type, from_status, to_status, outcome, reason_code, "
                        + "actor, occurred_at) VALUES (:id, :type, :from, :to, :outcome, :reason, :actor, :at)")
                .param("id", requestId)
                .param("type", type)
                .param("from", from == null ? null : from.name())
                .param("to", to.name())
                .param("outcome", outcome == null ? null : outcome.name())
                .param("reason", reason)
                .param("actor", actor)
                .param("at", ts(at))
                .update();
    }

    void evidence(UUID requestId, EvidenceReference ref, Instant at) {
        jdbc.sql("INSERT INTO " + evidence + " (request_id, kind, reference, recorded_at) "
                        + "VALUES (:id, :kind, :reference, :at) ON CONFLICT DO NOTHING")
                .param("id", requestId).param("kind", ref.kind()).param("reference", ref.reference())
                .param("at", ts(at)).update();
    }

    List<EvidenceReference> evidenceOf(UUID requestId) {
        return jdbc.sql("SELECT kind, reference FROM " + evidence + " WHERE request_id = :id ORDER BY id")
                .param("id", requestId)
                .query((rs, n) -> new EvidenceReference(rs.getString("kind"), rs.getString("reference")))
                .list();
    }

    /**
     * Registers the check value for a key ID if it is new (safe when several instances start at
     * once) and returns the value stored for that ID.
     */
    String registerKeyCheck(String keyId, String check, Instant at) {
        jdbc.sql("INSERT INTO " + keys + " (key_id, key_check, registered_at) VALUES (:id, :check, :at) "
                        + "ON CONFLICT (key_id) DO NOTHING")
                .param("id", keyId).param("check", check).param("at", ts(at)).update();
        return jdbc.sql("SELECT key_check FROM " + keys + " WHERE key_id = :id")
                .param("id", keyId).query(String.class).single();
    }

    private static OffsetDateTime ts(Instant instant) {
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static final RowMapper<RequestRecord> ROW = (rs, n) -> new RequestRecord(
            rs.getObject("id", UUID.class),
            rs.getString("consumer_id"),
            rs.getString("idempotency_key"),
            rs.getString("request_fingerprint"),
            rs.getString("subject_namespace"),
            rs.getString("subject_id"),
            rs.getString("verification_type"),
            rs.getString("assertion_digest"),
            rs.getString("digest_key_id"),
            rs.getString("method"),
            VerificationStatus.valueOf(rs.getString("status")),
            rs.getString("outcome") == null ? null : VerificationOutcome.valueOf(rs.getString("outcome")),
            rs.getString("outcome_reason"),
            rs.getString("challenge_digest"),
            rs.getInt("failed_attempts"),
            (Integer) rs.getObject("max_attempts"),
            rs.getString("provider_reference"),
            rs.getObject("initiation_token", UUID.class),
            instant(rs, "initiation_lease_until"),
            rs.getString("correlation_id"),
            rs.getLong("version"),
            instant(rs, "created_at"),
            instant(rs, "updated_at"),
            instant(rs, "initiated_at"),
            instant(rs, "completed_at"),
            instant(rs, "ended_at"),
            instant(rs, "expires_at"));
}
