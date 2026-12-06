package dev.orbnoc.service;

import dev.orbnoc.config.OrbNocProperties;
import dev.orbnoc.domain.User;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Cache de poucos segundos do usuário dono de uma sessão válida, para não consultar {@code users} e
 * {@code user_sessions} a cada requisição (nem a cada handshake do WebSocket).
 *
 * <ul>
 *   <li>Só resultados <em>positivos</em> são guardados: token inválido, versão antiga ou sessão
 *       removida sempre vão ao banco.
 *   <li>A chave inclui versão do token e {@code sid}; um token revogado nesta réplica é descartado na
 *       hora por {@link #evictUser}. Em <em>outra</em> réplica a revogação só chega depois de, no
 *       máximo, o TTL ({@code AUTH_CACHE_SECONDS}).
 *   <li>Entrega sempre uma cópia do usuário; ninguém altera a instância guardada.
 * </ul>
 */
@Component
public class SessionCache {

    private static final int MAX_ENTRIES = 10_000;

    private record Key(long userId, int tokenVersion, String sid) {}

    private record Entry(User user, long expiresAtNanos) {}

    private final ConcurrentHashMap<Key, Entry> entries = new ConcurrentHashMap<>();
    private final long ttlNanos;
    private final LongSupplier nanoClock;

    @Autowired
    public SessionCache(OrbNocProperties props) {
        this(props.authCacheSeconds(), System::nanoTime);
    }

    SessionCache(int ttlSeconds, LongSupplier nanoClock) {
        this.ttlNanos = ttlSeconds * 1_000_000_000L;
        this.nanoClock = nanoClock;
    }

    public boolean enabled() {
        return ttlNanos > 0;
    }

    public User get(long userId, int tokenVersion, String sid) {
        if (!enabled()) return null;
        Key key = new Key(userId, tokenVersion, sid);
        Entry e = entries.get(key);
        if (e == null) return null;
        if (e.expiresAtNanos() - nanoClock.getAsLong() <= 0) {
            entries.remove(key, e);
            return null;
        }
        return e.user().copy();
    }

    public void put(long userId, int tokenVersion, String sid, User user) {
        if (!enabled()) return;
        if (entries.size() >= MAX_ENTRIES) {
            long now = nanoClock.getAsLong();
            entries.values().removeIf(e -> e.expiresAtNanos() - now <= 0);
            if (entries.size() >= MAX_ENTRIES) entries.clear();
        }
        entries.put(new Key(userId, tokenVersion, sid), new Entry(user.copy(), nanoClock.getAsLong() + ttlNanos));
    }

    /** Descarta tudo do usuário: troca de senha, 2FA, papel, desativação, logout, remoção. */
    public void evictUser(long userId) {
        if (!enabled()) return;
        entries.keySet().removeIf(k -> k.userId() == userId);
    }
}
