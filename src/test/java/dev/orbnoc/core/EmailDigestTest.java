package dev.orbnoc.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.Collections;
import org.junit.jupiter.api.Test;

class EmailDigestTest {

    private static final EmailDigest.Item ITEM =
            new EmailDigest.Item("offline", "Roteador\r\nBcc: x@y.z", "10.0.0.1", "caiu", Instant.EPOCH);

    @Test
    void assuntoNuncaTemQuebraDeLinha() {
        assertFalse(EmailDigest.subject(java.util.List.of(ITEM)).contains("\n"));
    }

    @Test
    void quedaEmMassaViraUmaMensagemResumida() {
        var items = Collections.nCopies(250, ITEM);
        assertEquals("OrbNOC: 250 alertas (250 offline)", EmailDigest.subject(items));
        assertTrue(EmailDigest.body(items).contains("e mais 150 alertas"));
    }
}
