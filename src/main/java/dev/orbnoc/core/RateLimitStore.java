package dev.orbnoc.core;

/** Armazenamento das janelas fixas do {@link RateLimiter} (em memória ou compartilhado entre réplicas). */
public interface RateLimitStore {

    /** Conta uma ocorrência na janela da chave (abrindo uma nova se a anterior venceu) e devolve o total. */
    int hit(String key, int windowSeconds);

    /** Ocorrências na janela ainda vigente da chave; 0 se não houver janela ou se ela venceu. */
    int count(String key);

    void clear(String key);

    void clearAll();

    /** Remove janelas vencidas; implementações que não acumulam lixo podem ignorar. */
    default void purgeExpired() {}
}
