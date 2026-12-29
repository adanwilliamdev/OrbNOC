package dev.orbnoc.core;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;

/**
 * Regra das janelas de manutenção semanais. A janela começa na hora local do fuso escolhido, nos dias
 * marcados, e dura um tempo <em>real</em> (decorrido): assim atravessa a meia-noite e as mudanças de
 * horário de verão sem encolher nem esticar. Se o horário inicial não existe (o relógio pulou), começa
 * adiantado pelo tamanho do salto; se ele acontece duas vezes, vale a primeira.
 */
public final class MaintenanceSchedule {

    public record Window(Set<DayOfWeek> days, LocalTime start, Duration duration, ZoneId zone) {

        public boolean covers(Instant at) {
            LocalDate today = at.atZone(zone).toLocalDate();
            // uma janela de até 24 h pode ter começado ontem (ou anteontem, com salto de relógio)
            for (int back = 0; back <= 2; back++) {
                LocalDate date = today.minusDays(back);
                if (!days.contains(date.getDayOfWeek())) continue;
                Instant from = ZonedDateTime.of(date, start, zone).toInstant();
                if (!at.isBefore(from) && at.isBefore(from.plus(duration))) return true;
            }
            return false;
        }
    }

    private MaintenanceSchedule() {}

    /** Silêncio único ({@code until}) ou alguma das janelas recorrentes do dispositivo. */
    public static boolean inMaintenance(Instant until, List<Window> windows, Instant at) {
        if (until != null && until.isAfter(at)) return true;
        return windows.stream().anyMatch(w -> w.covers(at));
    }
}
