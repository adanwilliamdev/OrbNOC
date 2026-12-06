package dev.orbnoc.core;

import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/** Janelas fixas em memória: zeram a cada restart e valem só para esta instância. Útil em testes e em instância única. */
public final class InMemoryRateLimitStore implements RateLimitStore {

    private record Window(int count, long expiresAt) {}

    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();
    private final LongSupplier clock;

    public InMemoryRateLimitStore() {
        this(System::currentTimeMillis);
    }

    public InMemoryRateLimitStore(LongSupplier clock) {
        this.clock = clock;
    }

    @Override
    public int hit(String key, int windowSeconds) {
        long now = clock.getAsLong();
        if (windows.size() > 10_000) purgeExpired();
        return windows.compute(key, (k, w) -> w == null || w.expiresAt() <= now
                        ? new Window(1, now + windowSeconds * 1000L)
                        : new Window(w.count() + 1, w.expiresAt()))
                .count();
    }

    @Override
    public int count(String key) {
        Window w = windows.get(key);
        return w != null && w.expiresAt() > clock.getAsLong() ? w.count() : 0;
    }

    @Override
    public void clear(String key) {
        windows.remove(key);
    }

    @Override
    public void clearAll() {
        windows.clear();
    }

    @Override
    public void purgeExpired() {
        long now = clock.getAsLong();
        windows.values().removeIf(w -> w.expiresAt() <= now);
    }
}
