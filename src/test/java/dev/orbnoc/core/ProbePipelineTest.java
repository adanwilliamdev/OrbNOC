package dev.orbnoc.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class ProbePipelineTest {

    private final ProbePipeline<Long> pipeline = new ProbePipeline<>(4, 100, 20, id -> id);

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(5, TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void gravaOsRapidosSemEsperarOLentoENaoOReservaDeNovo() throws Exception {
        var slow = new CountDownLatch(1);
        var fastSaved = new CountDownLatch(1);
        List<Long> saved = new CopyOnWriteArrayList<>();
        var claimed = pipeline.claim(() -> List.of(1L, 2L));
        Thread round = Thread.ofVirtual().start(() -> pipeline.process(claimed, id -> {
            if (id == 1L) await(slow);
            return "ok";
        }, (batch, results) -> {
            saved.addAll(batch);
            if (batch.contains(2L)) fastSaved.countDown();
        }));

        await(fastSaved);
        assertEquals(List.of(2L), saved);
        // a liberação acontece logo depois do flush
        List<Long> again = List.of();
        for (int i = 0; i < 500 && again.isEmpty(); i++) {
            Thread.sleep(2);
            again = pipeline.claim(() -> List.of(1L, 2L));
        }
        assertEquals(List.of(2L), again, "o lento segue em andamento");
        slow.countDown();
        round.join(5000);
        assertEquals(List.of(2L, 1L), saved);
        assertEquals(List.of(1L), pipeline.claim(() -> List.of(1L)), "liberado depois de gravado");
    }

    @Test
    void falhaAoGravarNaoPrendeOsAlvos() {
        var claimed = pipeline.claim(() -> List.of(1L, 2L, 3L));
        assertThrows(IllegalStateException.class, () -> pipeline.process(claimed, id -> "ok", (b, r) -> {
            throw new IllegalStateException("banco fora");
        }));
        assertEquals(3, pipeline.claim(() -> List.of(1L, 2L, 3L)).size());
    }

    @Test
    void falhaNaSondaLiberaOAlvo() {
        var claimed = pipeline.claim(() -> List.of(1L));
        assertThrows(IllegalStateException.class, () -> pipeline.process(claimed, id -> {
            throw new IllegalArgumentException();
        }, (b, r) -> {}));
        assertEquals(1, pipeline.claim(() -> List.of(1L)).size());
    }
}
