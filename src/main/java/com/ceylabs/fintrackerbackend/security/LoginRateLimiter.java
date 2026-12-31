package com.ceylabs.fintrackerbackend.security;

import com.ceylabs.fintrackerbackend.exception.TooManyLoginAttemptsException;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Limits failed logins within a fixed time window, in two ways:
 * per email and client address, which stops guessing one account's password without letting
 * strangers lock the owner out; and per client address, which stops trying many accounts.
 *
 * Counts are kept in memory, so each application instance has its own and a restart clears them.
 */
@Component
public class LoginRateLimiter {

    private static final Logger logger = LoggerFactory.getLogger(LoginRateLimiter.class);
    private static final int MAX_TRACKED_KEYS = 100_000;

    private final int maxPerAccount;
    private final int maxPerAddress;
    private final Duration window;
    private final Cache<String, Attempts> byAccount;
    private final Cache<String, Attempts> byAddress;

    public LoginRateLimiter(
            @Value("${app.login-limit.max-failures-per-account}") int maxPerAccount,
            @Value("${app.login-limit.max-failures-per-address}") int maxPerAddress,
            @Value("${app.login-limit.window}") Duration window) {
        this.maxPerAccount = maxPerAccount;
        this.maxPerAddress = maxPerAddress;
        this.window = window;
        this.byAccount = newCache();
        this.byAddress = newCache();
    }

    /**
     * Counts an attempt before the password is checked, so parallel requests can't slip past the limit.
     * Call {@link #succeeded} afterwards if the login worked.
     */
    public void attempt(String email, String clientAddress) {
        String address = normaliseAddress(clientAddress);
        count(byAddress, address, maxPerAddress, address);
        count(byAccount, accountKey(email, address), maxPerAccount, address);
    }

    public void succeeded(String email, String clientAddress) {
        String address = normaliseAddress(clientAddress);
        byAccount.invalidate(accountKey(email, address));
        Attempts attempts = byAddress.getIfPresent(address);
        if (attempts != null) {
            attempts.count.decrementAndGet();
        }
    }

    private void count(Cache<String, Attempts> cache, String key, int max, String address) {
        Attempts attempts = cache.get(key, k -> new Attempts(System.nanoTime()));
        int count = attempts.count.incrementAndGet();
        if (count > max) {
            if (count == max + 1) {
                logger.warn("Login limit reached for client address {}", address);
            }
            Duration elapsed = Duration.ofNanos(System.nanoTime() - attempts.startedAt);
            throw new TooManyLoginAttemptsException(Math.max(1, window.minus(elapsed).toSeconds()));
        }
    }

    private Cache<String, Attempts> newCache() {
        return Caffeine.newBuilder().expireAfterWrite(window).maximumSize(MAX_TRACKED_KEYS).build();
    }

    private static String accountKey(String email, String address) {
        return email.trim().toLowerCase(Locale.ROOT) + "|" + address;
    }

    /** One IPv6 client usually controls a whole /64 network, so those addresses count as one. */
    private static String normaliseAddress(String address) {
        if (!address.contains(":")) {
            return address;
        }
        try {
            InetAddress parsed = InetAddress.getByName(address);
            return parsed instanceof Inet6Address
                    ? HexFormat.of().formatHex(Arrays.copyOf(parsed.getAddress(), 8)) + "/64"
                    : parsed.getHostAddress();
        } catch (UnknownHostException e) {
            return address;
        }
    }

    private static final class Attempts {
        private final long startedAt;
        private final AtomicInteger count = new AtomicInteger();

        private Attempts(long startedAt) {
            this.startedAt = startedAt;
        }
    }
}
