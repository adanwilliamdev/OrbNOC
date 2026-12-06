package dev.orbnoc.repo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.orbnoc.core.RateLimiter;
import dev.orbnoc.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** O rate limit mora no PostgreSQL: duas "réplicas" (dois RateLimiter) enxergam as mesmas janelas. */
class RateLimitRepositoryIT extends IntegrationTestBase {

    @Autowired RateLimitRepository store;

    @Test
    void replicasDiferentesCompartilhamAsJanelas() {
        RateLimiter replicaA = new RateLimiter(store);
        RateLimiter replicaB = new RateLimiter(store);
        for (int i = 0; i < 3; i++) replicaA.hit("login:1.2.3.4:ana", 60);
        assertTrue(replicaB.isBlocked("login:1.2.3.4:ana", 3));
        assertFalse(replicaB.isBlocked("login:1.2.3.4:ana", 4));
        assertEquals(4, replicaB.hit("login:1.2.3.4:ana", 60));
        replicaB.clear("login:1.2.3.4:ana");
        assertFalse(replicaA.isBlocked("login:1.2.3.4:ana", 1));
    }

    @Test
    void janelaVencidaRecomecaDoUm() {
        assertEquals(1, store.hit("k", 60));
        assertEquals(2, store.hit("k", 60));
        jdbc.update("UPDATE rate_limits SET expires_at = now() - interval '1 second' WHERE key = 'k'");
        assertEquals(0, store.count("k"), "vencida não conta");
        assertEquals(1, store.hit("k", 60), "nova janela");
        assertEquals(1, store.count("k"));
    }

    @Test
    void purgeRemoveSoAsVencidas() {
        store.hit("velha", 60);
        store.hit("nova", 60);
        jdbc.update("UPDATE rate_limits SET expires_at = now() - interval '1 minute' WHERE key = 'velha'");
        store.purgeExpired();
        assertEquals(1L, jdbc.queryForObject("SELECT count(*) FROM rate_limits", Long.class));
        assertEquals(1, store.count("nova"));
    }

    @Test
    void chaveLongaDemaisNaoEstouraAColuna() {
        String longa = "login:203.0.113.9:" + "x".repeat(255);
        assertEquals(1, store.hit(longa, 60));
        assertEquals(2, store.hit(longa, 60));
        assertEquals(2, store.count(longa));
        assertEquals(1, store.hit(longa + "y", 60), "chaves diferentes não colidem");
    }
}
