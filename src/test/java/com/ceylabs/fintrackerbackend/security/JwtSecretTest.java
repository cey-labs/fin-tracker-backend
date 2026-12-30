package com.ceylabs.fintrackerbackend.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JwtSecretTest {

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {
            "",
            "   ",
            "too-short",
            "YourSuperSecretKeyForJWTTokenGenerationMustBeAtLeast256BitsLongToWorkWithHS256Algorithm"
    })
    void rejectsMissingWeakOrPublishedSecret(String secret) {
        assertThrows(IllegalStateException.class, () -> initWith(secret));
    }

    @Test
    void acceptsStrongSecret() {
        assertDoesNotThrow(() -> initWith("a-sufficiently-long-secret-for-this-test"));
    }

    private void initWith(String secret) {
        JwtUtil jwtUtil = new JwtUtil();
        ReflectionTestUtils.setField(jwtUtil, "secret", secret);
        jwtUtil.init();
    }
}
