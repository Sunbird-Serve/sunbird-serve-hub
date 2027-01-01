package org.sunbird.serve.hub.verification.testadapters;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/** Plugs the test adapters in as ordinary Spring beans, exactly as a real provider adapter would be. */
@TestConfiguration(proxyBeanMethods = false)
public class TestAdaptersConfig {

    @Bean
    TestChallengeAdapter testChallengeAdapter() {
        return new TestChallengeAdapter();
    }

    @Bean
    TestLookupAdapter testLookupAdapter() {
        return new TestLookupAdapter();
    }

    @Bean
    TestAsyncAdapter testAsyncAdapter() {
        return new TestAsyncAdapter();
    }
}
