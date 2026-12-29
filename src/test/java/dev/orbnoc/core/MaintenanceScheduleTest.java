package dev.orbnoc.core;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class MaintenanceScheduleTest {

    private static final ZoneId SP = ZoneId.of("America/Sao_Paulo"); // UTC-3, sem horário de verão hoje
    private static final ZoneId NY = ZoneId.of("America/New_York");

    private static MaintenanceSchedule.Window window(DayOfWeek day, String start, int minutes, ZoneId zone) {
        return new MaintenanceSchedule.Window(Set.of(day), LocalTime.parse(start), Duration.ofMinutes(minutes), zone);
    }

    private static boolean covers(MaintenanceSchedule.Window w, String instant) {
        return w.covers(Instant.parse(instant));
    }

    @Test
    void inicioInclusivoFimExclusivo() {
        var w = window(DayOfWeek.TUESDAY, "02:00", 60, SP); // 29/12/2026 é terça
        assertFalse(covers(w, "2026-12-29T04:59:59Z"));
        assertTrue(covers(w, "2026-12-29T05:00:00Z"));
        assertTrue(covers(w, "2026-12-29T05:59:59Z"));
        assertFalse(covers(w, "2026-12-29T06:00:00Z"));
        assertFalse(covers(w, "2026-12-30T05:30:00Z"));
    }

    @Test
    void atravessaAMeiaNoiteContandoODiaDoInicio() {
        var w = window(DayOfWeek.MONDAY, "23:00", 120, SP);
        assertTrue(covers(w, "2026-12-29T03:30:00Z")); // terça 00:30 em SP
        assertFalse(covers(w, "2026-12-30T03:30:00Z"));
    }

    @Test
    void relogioAdiantaNoHorarioDeVerao() {
        // EUA, 08/03/2026: 02:00 não existe; 02:30 vira 03:30 (07:30Z)
        var w = window(DayOfWeek.SUNDAY, "02:30", 60, NY);
        assertFalse(covers(w, "2026-03-08T07:29:00Z"));
        assertTrue(covers(w, "2026-03-08T07:30:00Z"));
        assertFalse(covers(w, "2026-03-08T08:30:00Z"));
    }

    @Test
    void relogioAtrasaESoAPrimeiraOcorrenciaVale() {
        // EUA, 01/11/2026: 01:30 acontece duas vezes; a duração é tempo real
        var w = window(DayOfWeek.SUNDAY, "01:30", 30, NY);
        assertTrue(covers(w, "2026-11-01T05:40:00Z"));
        assertFalse(covers(w, "2026-11-01T06:40:00Z"));
    }

    @Test
    void somaOSilencioUnico() {
        Instant now = Instant.parse("2026-12-29T12:00:00Z");
        assertTrue(MaintenanceSchedule.inMaintenance(now.plusSeconds(60), List.of(), now));
        assertFalse(MaintenanceSchedule.inMaintenance(now, List.of(), now));
        assertTrue(MaintenanceSchedule.inMaintenance(null, List.of(window(DayOfWeek.TUESDAY, "09:00", 1, SP)), now));
    }
}
