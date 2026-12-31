package com.ceylabs.fintrackerbackend.security;

import com.ceylabs.fintrackerbackend.exception.TooManyLoginAttemptsException;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LoginRateLimiterTest {

    private static final String EMAIL = "user@example.com";
    private static final String ADDRESS = "192.0.2.1";

    private final LoginRateLimiter limiter = new LoginRateLimiter(3, 10, Duration.ofMinutes(15));

    @Test
    void blocksAccountAfterLimitIgnoringEmailCase() {
        attempt(3, EMAIL, ADDRESS);

        var blocked = assertBlocked("USER@example.com", ADDRESS);
        assertTrue(blocked.getRetryAfterSeconds() > 0 && blocked.getRetryAfterSeconds() <= 900);
    }

    @Test
    void doesNotLockOwnerOutFromAnotherAddress() {
        attempt(3, EMAIL, ADDRESS);

        assertDoesNotThrow(() -> limiter.attempt(EMAIL, "192.0.2.2"));
    }

    @Test
    void successResetsTheAccountCount() {
        attempt(3, EMAIL, ADDRESS);
        limiter.succeeded(EMAIL, ADDRESS);

        assertDoesNotThrow(() -> attempt(3, EMAIL, ADDRESS));
    }

    @Test
    void blocksAddressTryingManyAccounts() {
        IntStream.range(0, 10).forEach(i -> limiter.attempt("user" + i + "@example.com", ADDRESS));

        assertBlocked("another@example.com", ADDRESS);
    }

    @Test
    void successfulLoginsDoNotUseUpTheAddressLimit() {
        assertDoesNotThrow(() -> IntStream.range(0, 50).forEach(i -> {
            limiter.attempt("user" + i + "@example.com", ADDRESS);
            limiter.succeeded("user" + i + "@example.com", ADDRESS);
        }));
    }

    @Test
    void treatsAnIpv6NetworkAsOneClient() {
        IntStream.range(1, 4).forEach(i -> limiter.attempt(EMAIL, "2001:db8:0:1::" + i));

        assertBlocked(EMAIL, "2001:db8:0:1::99");
        assertDoesNotThrow(() -> limiter.attempt(EMAIL, "2001:db8:0:2::1"));
    }

    @Test
    void parallelAttemptsCannotExceedTheLimit() {
        AtomicInteger allowed = new AtomicInteger();
        IntStream.range(0, 200).parallel().forEach(i -> {
            try {
                limiter.attempt(EMAIL, ADDRESS);
                allowed.incrementAndGet();
            } catch (TooManyLoginAttemptsException ignored) {
                // expected once the limit is reached
            }
        });

        assertEquals(3, allowed.get());
    }

    @Test
    void allowsAttemptsAgainAfterTheWindow() throws InterruptedException {
        LoginRateLimiter shortWindow = new LoginRateLimiter(1, 10, Duration.ofMillis(200));
        shortWindow.attempt(EMAIL, ADDRESS);
        assertThrows(TooManyLoginAttemptsException.class, () -> shortWindow.attempt(EMAIL, ADDRESS));

        Thread.sleep(300);

        assertDoesNotThrow(() -> shortWindow.attempt(EMAIL, ADDRESS));
    }

    private void attempt(int times, String email, String address) {
        for (int i = 0; i < times; i++) {
            limiter.attempt(email, address);
        }
    }

    private TooManyLoginAttemptsException assertBlocked(String email, String address) {
        return assertThrows(TooManyLoginAttemptsException.class, () -> limiter.attempt(email, address));
    }
}
