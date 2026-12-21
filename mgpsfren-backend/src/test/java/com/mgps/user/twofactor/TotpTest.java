package com.mgps.user.twofactor;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class TotpTest {

    // RFC 6238 appendix B, SHA-1 seed "12345678901234567890" (last six digits of the 8-digit values).
    private static final String SEED = Totp.base32("12345678901234567890".getBytes(StandardCharsets.US_ASCII));

    @Test
    void matchesTheRfcVectors() {
        assertThat(SEED).isEqualTo("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ");
        assertThat(Totp.code(SEED, Totp.stepAt(59))).isEqualTo("287082");
        assertThat(Totp.code(SEED, Totp.stepAt(1111111109))).isEqualTo("081804");
        assertThat(Totp.code(SEED, Totp.stepAt(1234567890))).isEqualTo("005924");
        assertThat(Totp.code(SEED, Totp.stepAt(2000000000))).isEqualTo("279037");
    }

    @Test
    void allowsOneStepOfDriftAndRefusesReplay() {
        long now = 1_800_000_000L;
        long step = Totp.stepAt(now);
        String previous = Totp.code(SEED, step - 1);
        assertThat(Totp.match(SEED, previous, now, -1)).isEqualTo(step - 1);
        assertThat(Totp.match(SEED, previous, now, step - 1)).isEqualTo(-1);
        assertThat(Totp.match(SEED, Totp.code(SEED, step - 2), now, -1)).isEqualTo(-1);
        assertThat(Totp.match(SEED, "12345", now, -1)).isEqualTo(-1);
    }

    @Test
    void base32RoundTrips() {
        String secret = Totp.newSecret();
        assertThat(secret).hasSize(32).matches("[A-Z2-7]+");
        assertThat(Totp.base32(Totp.unbase32(secret))).isEqualTo(secret);
    }
}
