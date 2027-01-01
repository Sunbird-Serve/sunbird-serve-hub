package org.sunbird.serve.hub.verification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.sunbird.serve.hub.verification.testadapters.TestVerification.MOBILE;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.sunbird.serve.hub.verification.api.ResponseResult;
import org.sunbird.serve.hub.verification.api.ResponseResult.Result;
import org.sunbird.serve.hub.verification.api.VerificationOutcome;
import org.sunbird.serve.hub.verification.api.VerificationRequest;
import org.sunbird.serve.hub.verification.api.VerificationStatus;
import org.sunbird.serve.hub.verification.api.VerificationView;

/** Many threads, one request: released together by a latch to maximise contention. */
class ConcurrencyTest extends AbstractVerificationIntegrationTest {

    private static final int THREADS = 12;
    private final ExecutorService pool = Executors.newFixedThreadPool(THREADS);

    @AfterEach
    void stop() {
        pool.shutdownNow();
    }

    private <T> List<T> race(int count, Callable<T> task) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<Future<T>> futures = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            futures.add(pool.submit(() -> {
                start.await();
                return task.call();
            }));
        }
        start.countDown();
        List<T> results = new ArrayList<>();
        for (Future<T> f : futures) {
            results.add(f.get(60, TimeUnit.SECONDS));
        }
        return results;
    }

    private int completedEvents(VerificationView v) {
        return (int) events(v.id()).stream().filter(e -> e.startsWith("COMPLETED")).count();
    }

    @Test
    void concurrentCorrectResponsesCompleteExactlyOnce() throws Exception {
        VerificationView v = alpha.request(request(MOBILE, "+919800000400"));
        String code = challenge.deliveredCode(v.id());

        List<ResponseResult> results = race(THREADS, () -> alpha.respond(v.id(), code));

        assertThat(results).filteredOn(r -> r.result() == Result.ACCEPTED).hasSize(1);
        assertThat(results).filteredOn(r -> r.result() == Result.NOT_ACCEPTING_RESPONSES).hasSize(THREADS - 1);
        assertThat(completedEvents(v)).isEqualTo(1);
    }

    @Test
    void concurrentWrongResponsesNeverExceedTheAttemptLimit() throws Exception {
        VerificationView v = alpha.request(request(MOBILE, "+919800000401"));

        List<ResponseResult> results = race(THREADS, () -> alpha.respond(v.id(), "wrong"));

        assertThat(results).filteredOn(r -> r.result() == Result.INCORRECT).hasSize(2);
        assertThat(results).filteredOn(r -> r.result() == Result.ATTEMPTS_EXHAUSTED).hasSize(1);
        assertThat(results).filteredOn(r -> r.result() == Result.NOT_ACCEPTING_RESPONSES).hasSize(THREADS - 3);
        assertThat(jdbc.queryForObject("SELECT failed_attempts FROM verification.verification_request WHERE id = ?",
                Integer.class, v.id().value())).isEqualTo(3);
        assertThat(completedEvents(v)).isEqualTo(1);
    }

    @Test
    void concurrentDuplicateRequestsCreateOneRequest() throws Exception {
        VerificationRequest req = request(MOBILE, "+919800000402");
        int before = challenge.initiations.get();

        List<VerificationView> views = race(THREADS, () -> alpha.request(req));

        assertThat(views).extracting(VerificationView::id).containsOnly(views.get(0).id());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM verification.verification_request "
                + "WHERE consumer_id = 'alpha' AND idempotency_key = ?", Integer.class, req.idempotencyKey())).isOne();
        assertThat(challenge.initiations.get() - before).as("initiated once").isOne();
    }

    private VerificationView requestedAfterOutage(String mobile) {
        challenge.providerDown.set(true);
        VerificationView v = alpha.request(request(MOBILE, mobile));
        challenge.providerDown.set(false);
        assertThat(v.status()).isEqualTo(VerificationStatus.REQUESTED);
        return v;
    }

    @Test
    void simultaneousInitiationCallsTheAdapterOnce() throws Exception {
        VerificationView v = requestedAfterOutage("+919800000420");
        challenge.delayMillis.set(400);
        int before = challenge.initiations.get();

        List<VerificationView> views = race(THREADS, () -> alpha.initiate(v.id(), "+919800000420"));

        assertThat(challenge.initiations.get() - before).as("one adapter call, so one code delivered").isOne();
        assertThat(views).extracting(VerificationView::status)
                .containsOnly(VerificationStatus.REQUESTED, VerificationStatus.IN_PROGRESS);
        assertThat(alpha.find(v.id()).orElseThrow().status()).isEqualTo(VerificationStatus.IN_PROGRESS);
        assertThat(events(v.id())).filteredOn(e -> e.startsWith("INITIATED")).hasSize(1);
        // The single delivered code is the valid one.
        assertThat(alpha.respond(v.id(), challenge.deliveredCode(v.id())).result()).isEqualTo(Result.ACCEPTED);
    }

    @Test
    void initiationWhileAnotherCallerHoldsTheLeaseDoesNotCallTheAdapter() {
        VerificationView v = requestedAfterOutage("+919800000421");
        jdbc.update("UPDATE verification.verification_request SET initiation_token = gen_random_uuid(), "
                + "initiation_lease_until = now() + interval '1 hour', version = version + 1 WHERE id = ?", v.id().value());
        int before = challenge.initiations.get();

        VerificationView result = alpha.initiate(v.id(), "+919800000421");

        assertThat(result.status()).isEqualTo(VerificationStatus.REQUESTED);
        assertThat(challenge.initiations.get()).isEqualTo(before);
    }

    @Test
    void anExpiredLeaseFromACrashedCallerCanBeTakenOver() {
        VerificationView v = requestedAfterOutage("+919800000422");
        jdbc.update("UPDATE verification.verification_request SET initiation_token = gen_random_uuid(), "
                + "initiation_lease_until = now() - interval '1 second', version = version + 1 WHERE id = ?", v.id().value());

        VerificationView result = alpha.initiate(v.id(), "+919800000422");

        assertThat(result.status()).isEqualTo(VerificationStatus.IN_PROGRESS);
        assertThat(jdbc.queryForObject("SELECT initiation_token IS NULL FROM verification.verification_request "
                + "WHERE id = ?", Boolean.class, v.id().value())).as("claim released").isTrue();
    }

    @Test
    void initiateRacingTheCreatorDoesNotCallTheAdapterTwice() throws Exception {
        challenge.delayMillis.set(400);
        var req = request(MOBILE, "+919800000423");
        int before = challenge.initiations.get();
        java.util.concurrent.Future<VerificationView> creator = pool.submit(() -> alpha.request(req));
        Thread.sleep(150);
        VerificationView pending = alpha.request(req);  // idempotent replay returns the existing request

        VerificationView concurrent = alpha.initiate(pending.id(), "+919800000423");

        assertThat(concurrent.status()).as("creator still holds the claim").isEqualTo(VerificationStatus.REQUESTED);
        assertThat(creator.get(30, TimeUnit.SECONDS).status()).isEqualTo(VerificationStatus.IN_PROGRESS);
        assertThat(challenge.initiations.get() - before).isOne();
    }

    @Test
    void cancelRacingACorrectResponseEndsInExactlyOneTerminalState() throws Exception {
        for (int round = 0; round < 5; round++) {
            VerificationView v = alpha.request(request(MOBILE, "+91980000041" + round));
            String code = challenge.deliveredCode(v.id());

            List<Object> results = race(THREADS, () -> Math.random() < 0.5
                    ? alpha.cancel(v.id()) : alpha.respond(v.id(), code));

            VerificationView end = alpha.find(v.id()).orElseThrow();
            assertThat(end.status()).isIn(VerificationStatus.CANCELLED, VerificationStatus.COMPLETED);
            if (end.status() == VerificationStatus.COMPLETED) {
                assertThat(end.outcome()).contains(VerificationOutcome.VERIFIED);
            }
            long terminalEvents = events(v.id()).stream()
                    .filter(e -> e.startsWith("COMPLETED") || e.startsWith("CANCELLED")).count();
            assertThat(terminalEvents).isOne();
            assertThat(results).hasSize(THREADS);
        }
    }
}
