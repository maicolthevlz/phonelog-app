package com.phonelog.core.expansion;

import com.phonelog.core.text.Format;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import com.phonelog.core.util.Streams;

/**
 * Compara cómo era algo antes de empezar un experimento y cómo fue mientras duró.
 *
 * <p>Trabaja con días y medianas, no con capturas y medias: el número de capturas al día depende
 * de WorkManager, y un solo día raro arrastraría una media de una semana. Y siempre explica en
 * qué se basa, porque una coincidencia en el tiempo no demuestra una causa.
 */
public final class Experiments {

    public enum Metric { USAGE, STORAGE }

    /** @param usageMillis uso en la ventana que cierra esta captura; {@code null} si no se midió */
    public record Point(Instant at, Long usageMillis, Long storageBytes) {}

    /** @param to {@code null} mientras la pausa siga abierta */
    public record Pause(Instant from, Instant to) {}

    /** @param finishedAt {@code null} mientras siga en marcha */
    public record Spec(Metric metric, Instant startedAt, Instant finishedAt, List<Pause> pauses) {
        public Spec {
            pauses = pauses == null ? List.of() : List.copyOf(pauses);
            if (finishedAt != null && finishedAt.isBefore(startedAt)) {
                throw new IllegalArgumentException("El experimento termina antes de empezar");
            }
        }
    }

    public enum Verdict { INSUFFICIENT, LOWER, HIGHER, NO_CLEAR_CHANGE }

    /** @param change variación relativa de la mediana; {@code null} si no se puede calcular */
    public record Result(Verdict verdict, int daysBefore, int daysDuring, Long before, Long during,
                         Double change, String headline, List<String> explanation) {}

    static final int BASELINE_DAYS = 28;
    static final int MIN_DAYS = 3;
    /** Por debajo de esto una diferencia es ruido aunque los días se parezcan mucho entre sí. */
    private static final double MIN_CHANGE = 0.10;

    public Result evaluate(List<Point> points, Spec spec, ZoneId zone, Instant now) {
        LocalDate start = day(spec.startedAt(), zone);
        LocalDate end = day(spec.finishedAt() == null ? now : spec.finishedAt(), zone);
        LocalDate today = day(now, zone);
        boolean usage = spec.metric() == Metric.USAGE;

        TreeMap<LocalDate, Long> days = new TreeMap<>();
        for (Point point : points) {
            Long value = usage ? point.usageMillis() : point.storageBytes();
            if (value != null) {
                // El uso se suma —cada captura cubre su propia ventana—; el tamaño es el último.
                days.merge(day(point.at(), zone), value, usage ? Long::sum : (a, b) -> b);
            }
        }

        List<Long> before = new ArrayList<>();
        List<Long> during = new ArrayList<>();
        int paused = 0;
        for (var entry : days.entrySet()) {
            LocalDate date = entry.getKey();
            if (date.equals(start) || (usage && date.equals(today))) {
                continue; // días mezclados o a medias
            }
            if (date.isBefore(start)) {
                if (!date.isBefore(start.minusDays(BASELINE_DAYS))) {
                    before.add(entry.getValue());
                }
            } else if (!date.isAfter(end)) {
                if (isPaused(date, spec.pauses(), zone, now)) {
                    paused++;
                } else {
                    during.add(entry.getValue());
                }
            }
        }

        List<String> why = new ArrayList<>();
        why.add((usage ? "Se suma el uso observado de cada día" : "Se toma el último tamaño observado de cada día")
                + " y se comparan medianas: " + before.size() + " días antes (hasta " + BASELINE_DAYS
                + ") y " + during.size() + " durante.");
        why.add(usage
                ? "El día de inicio y el de hoy no cuentan: están a medias."
                : "El día de inicio no cuenta: mezcla las dos fases.");
        if (paused > 0) {
            why.add(paused + (paused == 1 ? " día en pausa, no contado." : " días en pausa, no contados."));
        }

        if (before.size() < MIN_DAYS || during.size() < MIN_DAYS) {
            why.add("Hacen falta al menos " + MIN_DAYS + " días observados en cada fase.");
            return new Result(Verdict.INSUFFICIENT, before.size(), during.size(), medianOrNull(before),
                    medianOrNull(during), null, "Todavía no hay datos suficientes", List.copyOf(why));
        }

        long a = median(before);
        long b = median(during);
        long noise = Math.max(spread(before, a), spread(during, b));
        long difference = b - a;
        Double change = a == 0 ? null : difference / (double) a;
        boolean clear = difference != 0
                && Math.abs(difference) > noise
                && (a == 0 || Math.abs(difference) >= a * MIN_CHANGE);
        Verdict verdict = !clear ? Verdict.NO_CLEAR_CHANGE : difference < 0 ? Verdict.LOWER : Verdict.HIGHER;
        why.add("Antes: " + label(a, usage) + ". Durante: " + label(b, usage)
                + ". Un día normal se aparta unos " + label(noise, usage) + " de su mediana.");
        why.add(clear
                ? "La diferencia es mayor que esa variación habitual. Coincide con el experimento; no prueba que lo causara."
                : "La diferencia cabe dentro de la variación habitual, así que no se puede atribuir a nada.");
        String headline = switch (verdict) {
            case LOWER -> (usage ? "Uso menor" : "Tamaño menor") + percent(change);
            case HIGHER -> (usage ? "Uso mayor" : "Tamaño mayor") + percent(change);
            default -> "Sin un cambio claro";
        };
        return new Result(verdict, before.size(), during.size(), a, b, change, headline, List.copyOf(why));
    }

    private static boolean isPaused(LocalDate date, List<Pause> pauses, ZoneId zone, Instant now) {
        for (Pause pause : pauses) {
            LocalDate from = day(pause.from(), zone);
            LocalDate to = day(pause.to() == null ? now : pause.to(), zone);
            if (!date.isBefore(from) && !date.isAfter(to)) {
                return true;
            }
        }
        return false;
    }

    private static LocalDate day(Instant at, ZoneId zone) {
        return at.atZone(zone).toLocalDate();
    }

    private static String percent(Double change) {
        return change == null ? "" : " · " + Format.percentDelta(change);
    }

    private static String label(long value, boolean usage) {
        return usage ? Format.duration(value) : Format.bytes(value);
    }

    private static Long medianOrNull(List<Long> values) {
        return values.isEmpty() ? null : median(values);
    }

    private static long median(List<Long> values) {
        long[] sorted = values.stream().mapToLong(Long::longValue).sorted().toArray();
        int middle = sorted.length / 2;
        return sorted.length % 2 == 1 ? sorted[middle] : (sorted[middle - 1] + sorted[middle]) / 2;
    }

    /** Distancia mediana a la mediana: cuánto se mueve un día corriente. */
    private static long spread(List<Long> values, long median) {
        return median(values.stream().map(value -> Math.abs(value - median)).collect(Streams.toList()));
    }
}
