package ru.fisher.ToolsMarket.supplierimport.http;

import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

class PoliteHttpClientTest {

    @Test
    void secondRequestToSameHostWaitsForDelay() {
        PoliteHttpClient client = new PoliteHttpClient(300);

        client.throttle("example.ru");
        long start = System.nanoTime();
        client.throttle("example.ru");
        long waitedMs = (System.nanoTime() - start) / 1_000_000;

        assertThat(waitedMs).isGreaterThanOrEqualTo(250);
    }

    @Test
    void requestToAnotherHostDoesNotWait() {
        PoliteHttpClient client = new PoliteHttpClient(2_000);

        client.throttle("a.example.ru");
        long start = System.nanoTime();
        client.throttle("b.example.ru");
        long waitedMs = (System.nanoTime() - start) / 1_000_000;

        assertThat(waitedMs).isLessThan(500);
    }

    @Test
    void blockedAndClientErrorsAreNotRetried() {
        assertThat(new SupplierHttpException(403, true, "blocked").retryable()).isFalse();
        assertThat(new SupplierHttpException(429, true, "limit").retryable()).isFalse();
        assertThat(new SupplierHttpException(404, false, "not found").retryable()).isFalse();
    }

    @Test
    void redirectLoopIsRecognized() {
        assertThat(PoliteHttpClient.isRedirectLoop(
                new IOException("Too many redirects occurred trying to load URL"))).isTrue();
        assertThat(PoliteHttpClient.isRedirectLoop(new IOException("timeout"))).isFalse();
    }

    @Test
    void serverErrorsAreRetried() {
        assertThat(new SupplierHttpException(502, false, "bad gateway").retryable()).isTrue();
    }
}
