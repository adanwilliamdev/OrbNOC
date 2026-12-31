package dev.orbnoc.web.ui;

import dev.orbnoc.service.DeviceService.Sample;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Gráficos de latência e perda de um dispositivo, em intervalos de tempo de mesmo tamanho. */
public record DeviceHistory(Charts.Line latency, Charts.Line loss) {

    static DeviceHistory build(List<Sample> samples, Instant now, Duration window, Duration bucket) {
        Instant start = now.minus(window);
        int size = (int) Math.max(1, window.getSeconds() / bucket.getSeconds());
        long[] total = new long[size];
        long[] ok = new long[size];
        long[] measured = new long[size];
        double[] sum = new double[size];
        for (Sample s : samples) {
            long offset = Math.max(0, Duration.between(start, s.at()).getSeconds());
            int i = (int) Math.min(size - 1, offset / bucket.getSeconds());
            total[i] += s.total();
            ok[i] += s.ok();
            if (s.latency() != null && s.ok() > 0) {
                measured[i] += s.ok();
                sum[i] += s.latency() * s.ok();
            }
        }
        List<String> labels = new ArrayList<>(size);
        List<Double> latencies = new ArrayList<>(size);
        List<Double> losses = new ArrayList<>(size);
        double max = 0;
        for (int i = 0; i < size; i++) {
            labels.add(start.plus(bucket.multipliedBy(i)).toString());
            Double average = measured[i] == 0 ? null : sum[i] / measured[i];
            if (average != null) max = Math.max(max, average);
            latencies.add(average);
            losses.add(total[i] == 0 ? null : 100.0 * (total[i] - ok[i]) / total[i]);
        }
        return new DeviceHistory(
                Charts.line(labels, latencies, 0, Math.max(10, Math.ceil(max * 1.15)),
                        v -> String.format(Locale.ROOT, "%.0f", v), true),
                Charts.line(labels, losses, 0, 100, v -> String.format(Locale.ROOT, "%.0f%%", v), true));
    }
}
