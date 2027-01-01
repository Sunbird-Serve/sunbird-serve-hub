package org.sunbird.serve.hub.verification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.sunbird.serve.hub.verification.testadapters.TestVerification.MOBILE;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.sunbird.serve.hub.verification.api.ResponseResult.Result;
import org.sunbird.serve.hub.verification.api.VerificationStatus;
import org.sunbird.serve.hub.verification.api.VerificationView;

/**
 * Hub #28: an adapter call that outlives its initiation lease. Another caller takes the claim over
 * and initiates again, and the first call's result then arrives late. The late result must be
 * discarded; only the current claim holder's result may be applied.
 *
 * <p>Deterministic, without sleeps: the test adapter blocks each call on a latch, and the lease
 * expiry is simulated by moving {@code initiation_lease_until} into the past while the first call
 * is blocked, exactly the state a real lease timeout produces.
 */
@ExtendWith(OutputCaptureExtension.class)
class LateAdapterResultTest extends AbstractVerificationIntegrationTest {

    private final ExecutorService pool = Executors.newFixedThreadPool(2);

    @AfterEach
    void stop() {
        pool.shutdownNow();
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(30, TimeUnit.SECONDS)) {
                throw new IllegalStateException("latch timed out");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private UUID claimToken(VerificationView v) {
        return jdbc.queryForObject("SELECT initiation_token FROM verification.verification_request WHERE id = ?",
                UUID.class, v.id().value());
    }

    @Test
    void staleResultAfterLeaseTakeoverCannotOverwriteTheCurrentHoldersResult(CapturedOutput output) throws Exception {
        String mobile = "+919800000500";
        challenge.providerDown.set(true);
        VerificationView v = alpha.request(request(MOBILE, mobile));
        challenge.providerDown.set(false);
        assertThat(v.status()).isEqualTo(VerificationStatus.REQUESTED);

        CountDownLatch firstInAdapter = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        CountDownLatch secondInAdapter = new CountDownLatch(1);
        CountDownLatch releaseSecond = new CountDownLatch(1);
        int base = challenge.initiations.get();
        challenge.beforeIssue.set(call -> {
            if (call == base + 1) {
                firstInAdapter.countDown();
                await(releaseFirst);
                return "111111";   // the stale caller's code
            }
            secondInAdapter.countDown();
            await(releaseSecond);
            return "222222";       // the current claim holder's code
        });

        // 1. First caller claims and enters the adapter, then hangs.
        Future<VerificationView> first = pool.submit(() -> alpha.initiate(v.id(), mobile));
        await(firstInAdapter);
        UUID firstToken = claimToken(v);
        assertThat(firstToken).isNotNull();

        // 2. Its lease runs out while the adapter call is still in progress.
        jdbc.update("UPDATE verification.verification_request SET initiation_lease_until = now() - interval '1 second', "
                + "version = version + 1 WHERE id = ?", v.id().value());

        // 3. A second caller takes the claim over and enters the adapter.
        Future<VerificationView> second = pool.submit(() -> alpha.initiate(v.id(), mobile));
        await(secondInAdapter);
        UUID secondToken = claimToken(v);
        assertThat(secondToken).isNotNull().isNotEqualTo(firstToken);

        // 4. The first, stale call returns now, while the second still holds the claim.
        releaseFirst.countDown();
        VerificationView late = first.get(30, TimeUnit.SECONDS);

        assertThat(late.status()).as("stale result not applied").isEqualTo(VerificationStatus.REQUESTED);
        assertThat(jdbc.queryForObject("SELECT challenge_digest FROM verification.verification_request WHERE id = ?",
                String.class, v.id().value())).as("no challenge stored from the stale call").isNull();
        assertThat(claimToken(v)).as("the current holder keeps the claim").isEqualTo(secondToken);
        assertThat(events(v.id())).noneMatch(e -> e.startsWith("INITIATED"));
        assertThat(output.getAll()).contains("initiation result discarded");

        // 5. The current holder's result is applied.
        releaseSecond.countDown();
        VerificationView applied = second.get(30, TimeUnit.SECONDS);
        assertThat(applied.status()).isEqualTo(VerificationStatus.IN_PROGRESS);
        assertThat(claimToken(v)).as("claim released on initiation").isNull();
        assertThat(events(v.id())).filteredOn(e -> e.startsWith("INITIATED")).hasSize(1);

        // 6. Only the current holder's code verifies; the stale call's code is not valid.
        assertThat(alpha.respond(v.id(), "111111").result()).isEqualTo(Result.INCORRECT);
        assertThat(alpha.respond(v.id(), "222222").result()).isEqualTo(Result.ACCEPTED);
        assertThat(challenge.deliveredCodes(v.id())).containsExactly("111111", "222222");
    }
}
