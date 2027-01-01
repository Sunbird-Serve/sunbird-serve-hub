package org.sunbird.serve.hub.verification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.sunbird.serve.hub.verification.testadapters.TestVerification.MOBILE;
import static org.sunbird.serve.hub.verification.testadapters.TestVerification.ORGANISATION;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessException;
import org.sunbird.serve.hub.verification.api.VerificationView;

/** What is stored, what is not, and what the database refuses regardless of application code. */
@ExtendWith(OutputCaptureExtension.class)
class PersistenceIntegrityTest extends AbstractVerificationIntegrationTest {

    @Test
    void noPlaintextAssertionSubjectIdOrChallengeCodeIsStoredOrLogged(CapturedOutput output) {
        String mobile = "+919811112222";
        var req = request(MOBILE, mobile);
        VerificationView started = alpha.request(req);
        String code = challenge.deliveredCode(started.id());
        alpha.respond(started.id(), "999999-wrong");
        alpha.respond(started.id(), code);

        String stored = rowAsText(started.id()) + String.join("|", jdbc.queryForList(
                "SELECT to_jsonb(e)::text FROM verification.verification_event e WHERE request_id = ?",
                String.class, started.id().value()));
        assertThat(stored).doesNotContain(mobile).doesNotContain("9811112222").doesNotContain(code)
                .doesNotContain("999999-wrong");
        assertThat(jdbc.queryForObject("SELECT challenge_digest FROM verification.verification_request WHERE id = ?",
                String.class, started.id().value())).as("challenge digest dropped on completion").isNull();
        assertThat(output.getAll()).doesNotContain(mobile).doesNotContain(code).doesNotContain(req.subject().id())
                .contains("Verification " + started.id() + " IN_PROGRESS -> COMPLETED");
    }

    @Test
    void challengeDigestsAreBoundToTheirOwnRequest() {
        challenge.fixedCode.set("424242");
        VerificationView a = alpha.request(request(MOBILE, "+919800000310"));
        VerificationView b = alpha.request(request(MOBILE, "+919800000311"));
        String digestA = jdbc.queryForObject("SELECT challenge_digest FROM verification.verification_request WHERE id = ?",
                String.class, a.id().value());
        String digestB = jdbc.queryForObject("SELECT challenge_digest FROM verification.verification_request WHERE id = ?",
                String.class, b.id().value());
        assertThat(digestA).as("same code, different requests").isNotEqualTo(digestB);

        // A digest copied onto another request is useless there: it is bound to request A's ID.
        jdbc.update("UPDATE verification.verification_request SET challenge_digest = ?, version = version + 1 "
                + "WHERE id = ?", digestA, b.id().value());
        assertThat(alpha.respond(b.id(), "424242").result()).isEqualTo(
                org.sunbird.serve.hub.verification.api.ResponseResult.Result.INCORRECT);
        assertThat(alpha.respond(a.id(), "424242").result()).isEqualTo(
                org.sunbird.serve.hub.verification.api.ResponseResult.Result.ACCEPTED);
    }

    @Test
    void terminalRequestsCannotBeChangedEvenDirectlyInTheDatabase() {
        VerificationView done = alpha.request(request(ORGANISATION, "NOPE-9"));

        assertThatThrownBy(() -> jdbc.update("UPDATE verification.verification_request SET outcome = 'VERIFIED', "
                + "version = version + 1 WHERE id = ?", done.id().value()))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("cannot be changed");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM verification.verification_request WHERE id = ?",
                done.id().value())).isInstanceOf(DataAccessException.class);
        assertThat(alpha.find(done.id()).orElseThrow().outcome()).contains(
                org.sunbird.serve.hub.verification.api.VerificationOutcome.NOT_VERIFIED);
    }

    @Test
    void databaseRejectsIllegalTransitionsAndIdentityChanges() {
        VerificationView open = alpha.request(request(MOBILE, "+919800000300"));
        String id = open.id().value().toString();

        assertThatThrownBy(() -> jdbc.update("UPDATE verification.verification_request SET status = 'REQUESTED', "
                + "challenge_digest = NULL, max_attempts = NULL, version = version + 1 WHERE id = ?::uuid", id))
                .as("IN_PROGRESS -> REQUESTED").isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE verification.verification_request SET consumer_id = 'beta', "
                + "version = version + 1 WHERE id = ?::uuid", id)).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE verification.verification_request SET subject_id = 'x', "
                + "version = version + 1 WHERE id = ?::uuid", id)).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE verification.verification_request SET updated_at = now() "
                + "WHERE id = ?::uuid", id)).as("version must increment").isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE verification.verification_request SET status = 'COMPLETED', "
                + "version = version + 1 WHERE id = ?::uuid", id)).as("outcome required").isInstanceOf(DataAccessException.class);
    }

    @Test
    void auditEventsAndEvidenceAreAppendOnly() {
        VerificationView done = alpha.request(request(ORGANISATION, "REG-77"));

        assertThatThrownBy(() -> jdbc.update("UPDATE verification.verification_event SET actor = 'x' WHERE request_id = ?",
                done.id().value())).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("DELETE FROM verification.verification_event WHERE request_id = ?",
                done.id().value())).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE verification.verification_evidence SET reference = 'x' "
                + "WHERE request_id = ?", done.id().value())).isInstanceOf(DataAccessException.class);
        assertThat(events(done.id())).hasSize(2);
    }

    @Test
    void everyEventRecordsActorAndTime() {
        VerificationView v = alpha.request(request(MOBILE, "+919800000301"));
        alpha.cancel(v.id());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM verification.verification_event WHERE request_id = ? "
                + "AND (actor IS NULL OR occurred_at IS NULL)", Integer.class, v.id().value())).isZero();
        assertThat(events(v.id())).containsExactly("CREATED:->REQUESTED:consumer:alpha",
                "INITIATED:REQUESTED>IN_PROGRESS:consumer:alpha", "CANCELLED:IN_PROGRESS>CANCELLED:consumer:alpha");
    }
}
