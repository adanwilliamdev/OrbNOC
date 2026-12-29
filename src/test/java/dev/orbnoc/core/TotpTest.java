package dev.orbnoc.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class TotpTest {

    private static final byte[] KEY = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);
    private static final String SECRET = Totp.encode(KEY);

    @Test
    void vetoresDaRfc6238() {
        assertEquals("287082", Totp.code(KEY, 59 / 30));
        assertEquals("081804", Totp.code(KEY, 1111111109L / 30));
        assertEquals("005924", Totp.code(KEY, 1234567890L / 30));
        assertEquals("279037", Totp.code(KEY, 2000000000L / 30));
    }

    @Test
    void base32IdaEVolta() {
        assertEquals("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ", SECRET);
        assertArrayEquals(KEY, Totp.decode(SECRET));
    }

    @Test
    void aceitaPassoVizinhoERecusaReuso() {
        Instant at = Instant.ofEpochSecond(59);
        assertEquals(1, Totp.verify(SECRET, "287082", at, null).getAsLong());
        assertEquals(1, Totp.verify(SECRET, "287082", at.plusSeconds(30), null).getAsLong());
        assertFalse(Totp.verify(SECRET, "287082", at.plusSeconds(90), null).isPresent());
        assertFalse(Totp.verify(SECRET, "287082", at, 1L).isPresent());
        assertFalse(Totp.verify(SECRET, "28708", at, null).isPresent());
        assertFalse(Totp.verify(SECRET, null, at, null).isPresent());
    }
}
