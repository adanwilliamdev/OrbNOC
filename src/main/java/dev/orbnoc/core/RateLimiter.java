package dev.orbnoc.core;

import java.util.function.LongSupplier;

/**
 * Rate limit por janela fixa e chave. Onde as janelas ficam é decisão do {@link RateLimitStore}:
 * em produção o bean usa o PostgreSQL, então o limite vale para todas as réplicas e sobrevive a
 * restart; o construtor sem argumentos usa memória (instância única, testes).
 */
public final class RateLimiter {

    private final RateLimitStore store;

    public RateLimiter() {
        this(new InMemoryRateLimitStore());
    }

    RateLimiter(LongSupplier clock) {
        this(new InMemoryRateLimitStore(clock));
    }

    public RateLimiter(RateLimitStore store) {
        this.store = store;
    }

    public boolean isBlocked(String key, int limit) {
        return store.count(key) >= limit;
    }

    /** Conta uma ocorrência na janela fixa e devolve o total. */
    public int hit(String key, int windowSeconds) {
        return store.hit(key, windowSeconds);
    }

    public void clear(String key) {
        store.clear(key);
    }

    /** Zera todas as janelas (usado pelos testes, que compartilham o mesmo bean entre classes). */
    public void clearAll() {
        store.clearAll();
    }

    /** Descarta janelas vencidas (chamado pela retenção periódica). */
    public void purgeExpired() {
        store.purgeExpired();
    }
}
