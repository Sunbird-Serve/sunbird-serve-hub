package org.sunbird.serve.hub.verification;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.sunbird.serve.hub.support.AbstractIntegrationTest;
import org.sunbird.serve.hub.verification.api.ConsumerVerifications;
import org.sunbird.serve.hub.verification.api.SubjectRef;
import org.sunbird.serve.hub.verification.api.VerificationCapability;
import org.sunbird.serve.hub.verification.api.VerificationId;
import org.sunbird.serve.hub.verification.api.VerificationRequest;
import org.sunbird.serve.hub.verification.api.VerificationType;
import org.sunbird.serve.hub.verification.testadapters.TestAdaptersConfig;
import org.sunbird.serve.hub.verification.testadapters.TestAsyncAdapter;
import org.sunbird.serve.hub.verification.testadapters.TestChallengeAdapter;
import org.sunbird.serve.hub.verification.testadapters.TestLookupAdapter;
import org.sunbird.serve.hub.verification.testadapters.TestVerification;

/**
 * The real application and PostgreSQL, with test method adapters plugged in as beans. Tests use
 * the public capability only, exactly as a consuming module would, plus direct SQL to inspect what
 * is stored. Every test uses fresh subjects and idempotency keys, so tests sharing the database do
 * not interfere.
 */
@TestPropertySource(locations = "classpath:verification-test.properties")
@Import(TestAdaptersConfig.class)
public abstract class AbstractVerificationIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    protected VerificationCapability verification;
    @Autowired
    protected TestChallengeAdapter challenge;
    @Autowired
    protected TestLookupAdapter lookup;
    @Autowired
    protected TestAsyncAdapter async;
    @Autowired
    protected JdbcTemplate jdbc;

    protected ConsumerVerifications alpha;
    protected ConsumerVerifications beta;

    @BeforeEach
    void resetAdapters() {
        challenge.providerDown.set(false);
        challenge.delayMillis.set(0);
        challenge.fixedCode.set(null);
        challenge.beforeIssue.set(null);
        lookup.failWith.set(null);
        lookup.unavailable.set(false);
        async.providerDown.set(false);
        alpha = verification.forConsumer(TestVerification.ALPHA);
        beta = verification.forConsumer(TestVerification.BETA);
    }

    protected static String unique(String prefix) {
        return prefix + "-" + UUID.randomUUID();
    }

    protected static SubjectRef subject() {
        return new SubjectRef("registration", unique("reg"));
    }

    protected static VerificationRequest request(VerificationType type, String value) {
        return new VerificationRequest(subject(), type, value, unique("key"));
    }

    protected List<String> events(VerificationId id) {
        return jdbc.queryForList("SELECT event_type || ':' || coalesce(from_status, '-') || '>' || to_status "
                + "|| ':' || actor FROM verification.verification_event WHERE request_id = ? ORDER BY id",
                String.class, id.value());
    }

    protected String rowAsText(VerificationId id) {
        return String.join("|", jdbc.queryForList("SELECT to_jsonb(r)::text FROM verification.verification_request r "
                + "WHERE id = ?", String.class, id.value()));
    }
}
