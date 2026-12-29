package dev.orbnoc.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Sonda alvos em paralelo e entrega os resultados em lotes, conforme chegam: um host lento não
 * segura a gravação dos outros. Várias rodadas podem correr ao mesmo tempo; elas dividem o mesmo
 * limite de concorrência e um alvo nunca está em duas delas.
 */
public final class ProbePipeline<T> {

    private final Function<T, Long> idOf;
    private final Semaphore permits;
    private final int maxBatch;
    private final long maxWaitNanos;

    private final Set<Long> inFlight = new HashSet<>(); // protegido por claimLock
    private final ReentrantLock claimLock = new ReentrantLock();
    private final ReentrantLock flushLock = new ReentrantLock(); // uma conexão de banco por vez

    public ProbePipeline(int concurrency, int maxBatch, long maxWaitMillis, Function<T, Long> idOf) {
        this.permits = new Semaphore(concurrency, true);
        this.maxBatch = maxBatch;
        this.maxWaitNanos = TimeUnit.MILLISECONDS.toNanos(maxWaitMillis);
        this.idOf = idOf;
    }

    /**
     * Reserva os vencidos que ainda não estão em andamento. A consulta roda sob a mesma trava que
     * libera os alvos, para uma leitura antiga não reservar de novo um alvo recém-gravado. Todo
     * alvo reservado deve ser entregue a {@link #process}.
     */
    public List<T> claim(Supplier<List<T>> due) {
        claimLock.lock();
        try {
            return due.get().stream().filter(t -> inFlight.add(idOf.apply(t))).toList();
        } finally {
            claimLock.unlock();
        }
    }

    /** Há sondas esperando vaga: a concorrência não está dando conta. */
    public boolean saturated() {
        return permits.hasQueuedThreads();
    }

    /**
     * Sonda os alvos reservados e chama {@code flush} a cada lote. Um lote que falha não impede os
     * seguintes; a primeira falha é relançada no fim. Bloqueia até tudo terminar.
     */
    public <R> void process(List<T> claimed, Function<T, R> probe, BiConsumer<List<T>, Map<Long, R>> flush) {
        record Done<T, R>(T target, R result) {}
        Set<T> pending = new HashSet<>(claimed);
        RuntimeException failure = null;
        ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
        try {
            var completion = new ExecutorCompletionService<Done<T, R>>(executor);
            for (T target : claimed) {
                completion.submit(() -> {
                    permits.acquire();
                    try {
                        return new Done<>(target, probe.apply(target));
                    } finally {
                        permits.release();
                    }
                });
            }
            int remaining = claimed.size();
            while (remaining > 0) {
                List<Future<Done<T, R>>> ready = new ArrayList<>();
                ready.add(completion.take());
                long deadline = System.nanoTime() + maxWaitNanos;
                while (ready.size() < Math.min(maxBatch, remaining)) {
                    Future<Done<T, R>> next = completion.poll(deadline - System.nanoTime(), TimeUnit.NANOSECONDS);
                    if (next == null) break;
                    ready.add(next);
                }
                remaining -= ready.size();

                List<T> batch = new ArrayList<>();
                Map<Long, R> results = new HashMap<>();
                for (Future<Done<T, R>> future : ready) {
                    try {
                        Done<T, R> done = future.get();
                        batch.add(done.target());
                        results.put(idOf.apply(done.target()), done.result());
                    } catch (java.util.concurrent.ExecutionException e) {
                        failure = failure != null ? failure : new IllegalStateException(e.getCause());
                    }
                }
                if (batch.isEmpty()) continue;
                flushLock.lock();
                try {
                    flush.accept(batch, results);
                } catch (RuntimeException e) {
                    failure = failure != null ? failure : e;
                } finally {
                    flushLock.unlock();
                    release(batch);
                    pending.removeAll(batch);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); // desligando
        } finally {
            executor.shutdownNow();
            release(pending);
        }
        if (failure != null) throw failure;
    }

    private void release(Iterable<T> targets) {
        claimLock.lock();
        try {
            for (T target : targets) inFlight.remove(idOf.apply(target));
        } finally {
            claimLock.unlock();
        }
    }
}
