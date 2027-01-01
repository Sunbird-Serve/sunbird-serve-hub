-- Verification foundation (Hub #22): requests, their audit history and evidence references.
-- Owned by the Verification module. Runs with search_path set to the module schema, so objects
-- are created unqualified in that schema. No references to any other schema.
--
-- Privacy: no plaintext assertion values (contact details, identifiers), challenge secrets or raw
-- provider payloads are stored. assertion_digest, challenge_digest and request_fingerprint are
-- keyed HMAC-SHA256 values (lower-case hex) computed by the application.

CREATE TABLE verification_request (
    id                  uuid         PRIMARY KEY,
    consumer_id         varchar(64)  NOT NULL,
    idempotency_key     varchar(128) NOT NULL,
    request_fingerprint char(64)     NOT NULL,
    subject_namespace   varchar(64)  NOT NULL,
    subject_id          varchar(128) NOT NULL,
    verification_type   varchar(64)  NOT NULL,
    assertion_digest    char(64)     NOT NULL,
    digest_key_id       varchar(32)  NOT NULL,
    method              varchar(64)  NOT NULL,
    status              varchar(16)  NOT NULL,
    outcome             varchar(16),
    outcome_reason      varchar(64),
    challenge_digest    char(64),
    failed_attempts     integer      NOT NULL DEFAULT 0,
    max_attempts        integer,
    provider_reference  varchar(128),
    -- Initiation claim: whoever holds an unexpired lease is the only caller that may invoke the
    -- method adapter for this request. Prevents duplicate adapter calls (for example two OTPs).
    initiation_token    uuid,
    initiation_lease_until timestamptz,
    correlation_id      varchar(64),
    version             bigint       NOT NULL DEFAULT 0,
    created_at          timestamptz  NOT NULL,
    updated_at          timestamptz  NOT NULL,
    initiated_at        timestamptz,
    completed_at        timestamptz,
    ended_at            timestamptz,
    expires_at          timestamptz  NOT NULL,

    -- Idempotency is scoped to the requesting consumer.
    CONSTRAINT uq_verification_request_idempotency UNIQUE (consumer_id, idempotency_key),

    CONSTRAINT ck_verification_request_status
        CHECK (status IN ('REQUESTED', 'IN_PROGRESS', 'COMPLETED', 'EXPIRED', 'CANCELLED')),
    CONSTRAINT ck_verification_request_outcome
        CHECK (outcome IS NULL OR outcome IN ('VERIFIED', 'NOT_VERIFIED', 'INCONCLUSIVE')),
    -- Lifecycle status and outcome are separate, but an outcome exists exactly when completed.
    CONSTRAINT ck_verification_request_outcome_iff_completed
        CHECK ((status = 'COMPLETED') = (outcome IS NOT NULL)),
    CONSTRAINT ck_verification_request_reason_needs_outcome
        CHECK (outcome_reason IS NULL OR outcome IS NOT NULL),
    CONSTRAINT ck_verification_request_completed_at
        CHECK ((status = 'COMPLETED') = (completed_at IS NOT NULL)),
    CONSTRAINT ck_verification_request_ended_at
        CHECK ((status IN ('COMPLETED', 'EXPIRED', 'CANCELLED')) = (ended_at IS NOT NULL)),
    CONSTRAINT ck_verification_request_initiated
        CHECK (status <> 'IN_PROGRESS' OR initiated_at IS NOT NULL),
    -- A request in progress waits for exactly one thing: a challenge response or a provider.
    CONSTRAINT ck_verification_request_waits_for_one
        CHECK (NOT (challenge_digest IS NOT NULL AND provider_reference IS NOT NULL)),
    CONSTRAINT ck_verification_request_attempts
        CHECK (failed_attempts >= 0
               AND (max_attempts IS NULL OR (max_attempts > 0 AND failed_attempts <= max_attempts))),
    CONSTRAINT ck_verification_request_challenge_has_limit
        CHECK (challenge_digest IS NULL OR max_attempts IS NOT NULL),
    CONSTRAINT ck_verification_request_expiry
        CHECK (expires_at > created_at),
    CONSTRAINT ck_verification_request_digests
        CHECK (assertion_digest ~ '^[0-9a-f]{64}$'
               AND request_fingerprint ~ '^[0-9a-f]{64}$'
               AND (challenge_digest IS NULL OR challenge_digest ~ '^[0-9a-f]{64}$')),
    CONSTRAINT ck_verification_request_version
        CHECK (version >= 0),
    -- The challenge digest exists only while a response is awaited; it is removed at every end.
    CONSTRAINT ck_verification_request_challenge_only_in_progress
        CHECK (challenge_digest IS NULL OR status = 'IN_PROGRESS'),
    CONSTRAINT ck_verification_request_claim_pair
        CHECK ((initiation_token IS NULL) = (initiation_lease_until IS NULL)),
    CONSTRAINT ck_verification_request_claim_only_requested
        CHECK (initiation_token IS NULL OR status = 'REQUESTED'),
    -- Opaque identifiers only: no spaces, no '@' or '+', so no free text, email or E.164 value.
    CONSTRAINT ck_verification_request_provider_reference
        CHECK (provider_reference IS NULL OR provider_reference ~ '^[A-Za-z0-9._:-]{1,128}$'),
    CONSTRAINT ck_verification_request_reason_code
        CHECK (outcome_reason IS NULL OR outcome_reason ~ '^[A-Z][A-Z0-9_]{0,63}$')
);

-- Append-only audit of every state change and significant attempt. Carries no sensitive values.
CREATE TABLE verification_event (
    id           bigint       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    request_id   uuid         NOT NULL REFERENCES verification_request (id),
    event_type   varchar(32)  NOT NULL,
    from_status  varchar(16),
    to_status    varchar(16)  NOT NULL,
    outcome      varchar(16),
    reason_code  varchar(64),
    actor        varchar(80)  NOT NULL,
    occurred_at  timestamptz  NOT NULL,
    CONSTRAINT ck_verification_event_type CHECK (event_type IN (
        'CREATED', 'INITIATED', 'INITIATION_FAILED', 'RESPONSE_REJECTED',
        'PROVIDER_UNAVAILABLE', 'COMPLETED', 'EXPIRED', 'CANCELLED')),
    CONSTRAINT ck_verification_event_to_status
        CHECK (to_status IN ('REQUESTED', 'IN_PROGRESS', 'COMPLETED', 'EXPIRED', 'CANCELLED')),
    CONSTRAINT ck_verification_event_from_status
        CHECK (from_status IS NULL OR from_status IN ('REQUESTED', 'IN_PROGRESS', 'COMPLETED', 'EXPIRED', 'CANCELLED')),
    CONSTRAINT ck_verification_event_outcome
        CHECK (outcome IS NULL OR outcome IN ('VERIFIED', 'NOT_VERIFIED', 'INCONCLUSIVE'))
);

CREATE INDEX ix_verification_event_request ON verification_event (request_id, id);

-- References to supporting evidence held elsewhere (for example a provider transaction ID).
-- Never raw provider responses, documents or secrets.
CREATE TABLE verification_evidence (
    id           bigint       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    request_id   uuid         NOT NULL REFERENCES verification_request (id),
    kind         varchar(64)  NOT NULL,
    reference    varchar(128) NOT NULL,
    recorded_at  timestamptz  NOT NULL,
    CONSTRAINT uq_verification_evidence UNIQUE (request_id, kind, reference),
    CONSTRAINT ck_verification_evidence_kind CHECK (kind ~ '^[A-Z][A-Z0-9_]{0,63}$'),
    -- Opaque identifier only: no spaces, '@' or '+', so no free text, email or E.164 value.
    CONSTRAINT ck_verification_evidence_reference CHECK (reference ~ '^[A-Za-z0-9._:-]{1,128}$')
);

-- Database-enforced lifecycle rules. The application enforces the same rules; these guard against
-- bugs and manual updates:
--   * terminal requests (COMPLETED, EXPIRED, CANCELLED) can never change, so outcomes cannot be
--     overwritten;
--   * IN_PROGRESS never goes back to REQUESTED;
--   * identifying columns are immutable;
--   * every update increments version by exactly one (optimistic concurrency);
--   * the challenge digest and initiation claim are removed when the request leaves the status
--     they belong to (CHECK constraints above);
--   * rows are never deleted (retention is an open decision; see the Verification ADR).
CREATE FUNCTION verification_request_guard() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'verification requests cannot be deleted' USING ERRCODE = 'restrict_violation';
    END IF;
    IF OLD.status IN ('COMPLETED', 'EXPIRED', 'CANCELLED') THEN
        RAISE EXCEPTION 'verification request % is % and cannot be changed', OLD.id, OLD.status
            USING ERRCODE = 'check_violation';
    END IF;
    IF OLD.status = 'IN_PROGRESS' AND NEW.status = 'REQUESTED' THEN
        RAISE EXCEPTION 'verification request % cannot return to REQUESTED', OLD.id
            USING ERRCODE = 'check_violation';
    END IF;
    IF NEW.id <> OLD.id
        OR NEW.consumer_id <> OLD.consumer_id
        OR NEW.idempotency_key <> OLD.idempotency_key
        OR NEW.request_fingerprint <> OLD.request_fingerprint
        OR NEW.subject_namespace <> OLD.subject_namespace
        OR NEW.subject_id <> OLD.subject_id
        OR NEW.verification_type <> OLD.verification_type
        OR NEW.assertion_digest <> OLD.assertion_digest
        OR NEW.digest_key_id <> OLD.digest_key_id
        OR NEW.method <> OLD.method
        OR NEW.created_at <> OLD.created_at THEN
        RAISE EXCEPTION 'identifying columns of verification request % are immutable', OLD.id
            USING ERRCODE = 'check_violation';
    END IF;
    IF NEW.version <> OLD.version + 1 THEN
        RAISE EXCEPTION 'verification request % update must increment version', OLD.id
            USING ERRCODE = 'check_violation';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_verification_request_guard
    BEFORE UPDATE OR DELETE ON verification_request
    FOR EACH ROW EXECUTE FUNCTION verification_request_guard();

CREATE FUNCTION verification_append_only() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION '% rows are append-only', TG_TABLE_NAME USING ERRCODE = 'restrict_violation';
END;
$$;

CREATE TRIGGER trg_verification_event_append_only
    BEFORE UPDATE OR DELETE ON verification_event
    FOR EACH ROW EXECUTE FUNCTION verification_append_only();

CREATE TRIGGER trg_verification_evidence_append_only
    BEFORE UPDATE OR DELETE ON verification_evidence
    FOR EACH ROW EXECUTE FUNCTION verification_append_only();

-- One row per digest key ID: an HMAC of a fixed label under that key, never the key itself.
-- Every instance checks its configured key against this row at startup, so all instances and
-- restarts must use the same key for the same key ID. Immutable; key rotation is not defined yet.
CREATE TABLE verification_digest_key (
    key_id        varchar(32)  PRIMARY KEY,
    key_check     char(64)     NOT NULL,
    registered_at timestamptz  NOT NULL,
    CONSTRAINT ck_verification_digest_key_check CHECK (key_check ~ '^[0-9a-f]{64}$')
);

CREATE TRIGGER trg_verification_digest_key_immutable
    BEFORE UPDATE OR DELETE ON verification_digest_key
    FOR EACH ROW EXECUTE FUNCTION verification_append_only();
