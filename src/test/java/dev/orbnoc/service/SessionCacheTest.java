package dev.orbnoc.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.orbnoc.domain.User;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class SessionCacheTest {

    private static final long SEGUNDO = 1_000_000_000L;

    private static User user(long id) {
        User u = new User();
        u.setId(id);
        u.setUsername("u" + id);
        u.setRole("user");
        return u;
    }

    @Test
    void guardaPorOTtlEDevolveCopias() {
        AtomicLong relogio = new AtomicLong(0);
        SessionCache cache = new SessionCache(5, relogio::get);
        assertNull(cache.get(1, 0, "sid"));

        cache.put(1, 0, "sid", user(1));
        User a = cache.get(1, 0, "sid");
        assertNotNull(a);
        a.setRole("admin"); // alterar a cópia não contamina o cache
        User b = cache.get(1, 0, "sid");
        assertEquals("user", b.getRole());
        assertNotSame(a, b);

        relogio.addAndGet(4 * SEGUNDO);
        assertNotNull(cache.get(1, 0, "sid"));
        relogio.addAndGet(2 * SEGUNDO);
        assertNull(cache.get(1, 0, "sid"), "venceu depois do TTL");
    }

    @Test
    void chaveInclui_versaoDoTokenESessao() {
        SessionCache cache = new SessionCache(5, new AtomicLong()::get);
        cache.put(1, 3, "sid", user(1));
        assertNull(cache.get(1, 4, "sid"), "token_version diferente: não vale");
        assertNull(cache.get(1, 3, "outra"), "outra sessão: não vale");
        assertNull(cache.get(2, 3, "sid"));
        assertNotNull(cache.get(1, 3, "sid"));
    }

    @Test
    void tokenAntigoSemSidTambemEhGuardado() {
        SessionCache cache = new SessionCache(5, new AtomicLong()::get);
        cache.put(1, 0, null, user(1));
        assertNotNull(cache.get(1, 0, null));
    }

    @Test
    void evictUserDescartaSoOsDoUsuario() {
        SessionCache cache = new SessionCache(5, new AtomicLong()::get);
        cache.put(1, 0, "a", user(1));
        cache.put(1, 0, "b", user(1));
        cache.put(2, 0, "c", user(2));
        cache.evictUser(1);
        assertNull(cache.get(1, 0, "a"));
        assertNull(cache.get(1, 0, "b"));
        assertNotNull(cache.get(2, 0, "c"));
    }

    @Test
    void ttlZeroDesligaOCache() {
        SessionCache cache = new SessionCache(0, new AtomicLong()::get);
        assertFalse(cache.enabled());
        cache.put(1, 0, "sid", user(1));
        assertNull(cache.get(1, 0, "sid"));
        cache.evictUser(1); // não falha
        assertTrue(true);
    }
}
