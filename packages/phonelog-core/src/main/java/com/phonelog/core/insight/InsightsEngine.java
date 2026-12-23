package com.phonelog.core.insight;

import com.phonelog.core.model.AppEntry;
import com.phonelog.core.model.Confidence;
import com.phonelog.core.model.Snapshot;
import com.phonelog.core.stats.LongSeries;
import com.phonelog.core.stats.Stats;
import com.phonelog.core.text.Format;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Detección local de lo que se aparta de lo habitual.
 *
 * <p>Compara la última captura contra la <b>mediana</b> de las anteriores. La mediana y no la
 * media: un día excepcional no debe mover la línea base y convertir en "normal" lo que fue una
 * excepción.
 *
 * <p>Tres reglas que gobiernan todo lo de aquí:
 *
 * <ol>
 *   <li><b>Sin datos suficientes no hay conclusión.</b> Por debajo de
 *       {@link InsightThresholds#minSamples()} capturas con valor observado, la app no genera
 *       ninguna observación. No se rellena con «sin datos suficientes» disfrazado de hallazgo.
 *   <li><b>Desviación relativa y absoluta.</b> Hay que superar las dos: un +300 % sobre 1 MB es
 *       matemáticamente cierto e informativamente ruido.
 *   <li><b>Ninguna causa.</b> Se describe la desviación; nunca por qué ocurrió. Correlación no
 *       es causa y el teléfono no nos cuenta sus motivos.
 * </ol>
 *
 * <p>Nada de esto es aprendizaje automático y no hace falta que lo sea: son medianas sobre series
 * cortas, calculadas en el dispositivo, sin red y sin modelo que mantener.
 */
public final class InsightsEngine {

    /**
     * «Habitual» es lo de los últimos tres meses: con años de historial, la mediana de todo
     * describiría el teléfono de entonces.
     */
    public static final int BASELINE_DAYS = 90;

    /** Quien captura poco sigue teniendo referencia, aunque venga de más atrás. */
    public static final int MIN_CAPTURES = 30;

    private final InsightThresholds thresholds;
    private final ZoneId zone;

    public InsightsEngine() {
        this(InsightThresholds.defaults(), ZoneId.systemDefault());
    }

    public InsightsEngine(InsightThresholds thresholds) {
        this(thresholds, ZoneId.systemDefault());
    }

    public InsightsEngine(InsightThresholds thresholds, ZoneId zone) {
        this.thresholds = Objects.requireNonNull(thresholds, "thresholds");
        this.zone = Objects.requireNonNull(zone, "zone");
    }

    public InsightThresholds thresholds() {
        return thresholds;
    }

    /**
     * Observaciones sobre el historial, de mayor a menor peso.
     *
     * <p>Con menos de {@code minSamples + 1} capturas devuelve una lista vacía: no hay con qué
     * comparar y decirlo con una lista vacía es más honesto que inventar una tarjeta.
     */
    public List<Insight> analyze(List<Snapshot> history, Instant reference) {
        Objects.requireNonNull(reference, "reference");
        List<Snapshot> ordered = recent(sorted(history));
        if (ordered.size() <= thresholds.minSamples()) {
            return List.of();
        }

        Snapshot latest = ordered.get(ordered.size() - 1);
        List<Snapshot> baseline = ordered.subList(0, ordered.size() - 1);

        List<Insight> insights = new ArrayList<>();
        insights.addAll(appInsights(latest, baseline));
        freeSpaceInsight(latest, baseline).ifPresent(insights::add);
        insights.addAll(observationGaps(ordered));

        insights.sort(
                Comparator.comparingInt(Insight::magnitude)
                        .reversed()
                        .thenComparing(
                                Comparator.comparingDouble(Insight::deviationRatio).reversed())
                        .thenComparing(Insight::id));
        return List.copyOf(insights);
    }

    /** Con la referencia por defecto (el instante de la última captura). */
    public List<Insight> analyze(List<Snapshot> history) {
        List<Snapshot> ordered = sorted(history);
        if (ordered.isEmpty()) {
            return List.of();
        }
        return analyze(ordered, ordered.get(ordered.size() - 1).capturedAt());
    }

    // ── Apps ──────────────────────────────────────────────────────────────────

    private List<Insight> appInsights(Snapshot latest, List<Snapshot> baseline) {
        Map<String, LongSeries> storageSeries = new HashMap<>();
        Map<String, LongSeries> usageSeries = new HashMap<>();
        for (Snapshot snapshot : baseline) {
            for (AppEntry app : snapshot.apps()) {
                if (app.storageBytes() != null) {
                    storageSeries
                            .computeIfAbsent(app.packageName(), key -> new LongSeries())
                            .add(app.storageBytes());
                }
                if (app.foregroundMillis() != null) {
                    usageSeries
                            .computeIfAbsent(app.packageName(), key -> new LongSeries())
                            .add(app.foregroundMillis());
                }
            }
        }

        List<Insight> insights = new ArrayList<>();
        for (AppEntry app : latest.apps()) {
            storageInsight(app, storageSeries.get(app.packageName()), latest.capturedAt())
                    .ifPresent(insights::add);
            usageInsight(app, usageSeries.get(app.packageName()), latest.capturedAt())
                    .ifPresent(insights::add);
        }
        return insights;
    }

    /**
     * «Spotify ocupa más de lo habitual». El recorrido habitual se expresa con el mínimo y el
     * máximo de la serie, no con la mediana sola: es lo que permite al usuario juzgar si la
     * desviación le parece mucha.
     */
    private Optional<Insight> storageInsight(AppEntry app, LongSeries series, Instant at) {
        if (app.storageBytes() == null || !hasEnough(series)) {
            return Optional.empty();
        }
        long current = app.storageBytes();
        double median = series.median();
        long difference = Math.round(current - median);
        if (Math.abs(difference) < thresholds.storageMinBytes()) {
            return Optional.empty();
        }
        double ratio = relativeTo(median, current);
        if (Math.abs(ratio) < thresholds.storageDeviationRatio()) {
            return Optional.empty();
        }

        boolean above = difference > 0;
        long min = series.min();
        long max = series.max();
        String title = above
                ? app.label() + " ocupa más almacenamiento que en sus observaciones habituales"
                : app.label() + " ocupa menos almacenamiento que en sus observaciones habituales";
        String detail = "habitual "
                + Format.bytes(min)
                + " – "
                + Format.bytes(max)
                + " · ahora "
                + Format.bytes(current)
                + " ("
                + Format.bytesDelta(difference)
                + ")";

        return Optional.of(new Insight(
                id(above ? InsightKind.APP_STORAGE_ABOVE_USUAL : InsightKind.APP_STORAGE_BELOW_USUAL,
                        app.packageName(),
                        at),
                above ? InsightKind.APP_STORAGE_ABOVE_USUAL : InsightKind.APP_STORAGE_BELOW_USUAL,
                at,
                title,
                detail,
                app.packageName(),
                Math.abs(ratio),
                series.size(),
                confidenceFor(series.size()),
                magnitudeFor(Math.abs(ratio))));
    }

    private Optional<Insight> usageInsight(AppEntry app, LongSeries series, Instant at) {
        if (app.foregroundMillis() == null || !hasEnough(series)) {
            return Optional.empty();
        }
        long current = app.foregroundMillis();
        double median = series.median();
        // El mínimo se aplica al mayor de los dos: una app que pasó de 2 min a 0 no es noticia,
        // pero una que pasó de 2 h a 1 min sí lo es.
        if (Math.max(current, Math.round(median)) < thresholds.usageMinMillis()) {
            return Optional.empty();
        }
        double ratio = relativeTo(median, current);
        if (Math.abs(ratio) < thresholds.usageDeviationRatio()) {
            return Optional.empty();
        }

        boolean above = ratio > 0;
        long min = series.min();
        long max = series.max();
        String title = above
                ? app.label() + " se ha usado más que en sus observaciones habituales"
                : app.label() + " se ha usado menos que en sus observaciones habituales";
        // El porcentaje solo se añade si informa: con una mediana de segundos, un paréntesis
        // con +65707 % no dice nada que no diga ya el «habitual … · ahora …».
        String delta = Format.deviationDelta(ratio);
        String detail = "habitual "
                + Format.rangeMinutes(min, max)
                + " · ahora "
                + Format.duration(current)
                + (delta.isEmpty() ? "" : " (" + delta + ")");

        return Optional.of(new Insight(
                id(above ? InsightKind.APP_USAGE_ABOVE_USUAL : InsightKind.APP_USAGE_BELOW_USUAL,
                        app.packageName(),
                        at),
                above ? InsightKind.APP_USAGE_ABOVE_USUAL : InsightKind.APP_USAGE_BELOW_USUAL,
                at,
                title,
                detail,
                app.packageName(),
                Math.abs(ratio),
                series.size(),
                confidenceFor(series.size()),
                magnitudeFor(Math.abs(ratio))));
    }

    // ── Dispositivo ───────────────────────────────────────────────────────────

    /** Solo a la baja: que haya aparecido espacio libre no es un problema que avisar. */
    private Optional<Insight> freeSpaceInsight(Snapshot latest, List<Snapshot> baseline) {
        Long current = latest.freeBytes();
        if (current == null) {
            return Optional.empty();
        }
        LongSeries series = new LongSeries();
        for (Snapshot snapshot : baseline) {
            Long free = snapshot.freeBytes();
            if (free != null) {
                series.add(free);
            }
        }
        if (!hasEnough(series)) {
            return Optional.empty();
        }
        double median = series.median();
        long difference = Math.round(current - median);
        if (difference >= 0 || Math.abs(difference) < thresholds.freeSpaceMinBytes()) {
            return Optional.empty();
        }
        double ratio = relativeTo(median, current);
        if (Math.abs(ratio) < thresholds.freeSpaceDeviationRatio()) {
            return Optional.empty();
        }

        return Optional.of(new Insight(
                id(InsightKind.DEVICE_FREE_SPACE_BELOW_USUAL, null, latest.capturedAt()),
                InsightKind.DEVICE_FREE_SPACE_BELOW_USUAL,
                latest.capturedAt(),
                "Queda menos espacio libre que en las observaciones habituales",
                "habitual " + Format.bytes(Math.round(median)) + " · ahora " + Format.bytes(current)
                        + " (" + Format.bytesDelta(difference) + ")",
                null,
                Math.abs(ratio),
                series.size(),
                confidenceFor(series.size()),
                magnitudeFor(Math.abs(ratio))));
    }

    /**
     * Huecos en la observación.
     *
     * <p>Un hueco no es un cambio del teléfono: es un tramo en el que PHONELOG no miraba. Se
     * declara porque la alternativa — presentar dos capturas distantes como si fueran
     * consecutivas — haría parecer instantáneo un cambio que tardó días.
     *
     * <p>El umbral es relativo al ritmo real de capturas de ese historial: quien captura cada hora
     * y deja de hacerlo un día tiene un hueco; quien captura una vez por semana, no.
     */
    private List<Insight> observationGaps(List<Snapshot> ordered) {
        if (ordered.size() < 3) {
            // Con dos capturas no hay "ritmo habitual" contra el que medir un silencio.
            return List.of();
        }
        List<Long> intervals = new ArrayList<>(ordered.size() - 1);
        for (int index = 1; index < ordered.size(); index++) {
            intervals.add(Duration.between(
                            ordered.get(index - 1).capturedAt(), ordered.get(index).capturedAt())
                    .toMillis());
        }
        double typical = Stats.median(intervals);
        if (typical <= 0) {
            return List.of();
        }
        long floor = thresholds.gapMinHours() * 3_600_000L;

        List<Insight> gaps = new ArrayList<>();
        for (int index = 0; index < intervals.size(); index++) {
            long interval = intervals.get(index);
            if (interval < floor || interval < typical * thresholds.gapFactor()) {
                continue;
            }
            Instant from = ordered.get(index).capturedAt();
            Instant to = ordered.get(index + 1).capturedAt();
            long hours = Duration.ofMillis(interval).toHours();
            gaps.add(new Insight(
                    id(InsightKind.OBSERVATION_GAP, null, to),
                    InsightKind.OBSERVATION_GAP,
                    to,
                    "Sin observaciones durante " + hours + " h",
                    "entre " + Format.observedAt(from, zone, true) + " y "
                            + Format.observedAt(to, zone, true)
                            + " · los cambios de ese tramo se detectaron al volver, no cuando ocurrieron",
                    null,
                    relativeTo(typical, interval),
                    intervals.size(),
                    Confidence.ALTA, // el hueco es un hecho del propio historial, no una estimación
                    magnitudeFor(relativeTo(typical, interval))));
        }
        return gaps;
    }

    // ── Apoyo ─────────────────────────────────────────────────────────────────

    /**
     * Historial en orden cronológico, sin nulos.
     *
     * <p>Se ordena aquí y no se confía en el orden de entrada: el almacén puede devolver las
     * capturas por nombre de fichero o por índice, y toda la estadística de abajo supone que la
     * última posición es la captura más reciente.
     */
    private static List<Snapshot> recent(List<Snapshot> ordered) {
        if (ordered.size() <= MIN_CAPTURES) {
            return ordered;
        }
        Instant from = ordered.get(ordered.size() - 1).capturedAt().minus(Duration.ofDays(BASELINE_DAYS));
        int start = ordered.size() - MIN_CAPTURES;
        while (start > 0 && !ordered.get(start - 1).capturedAt().isBefore(from)) {
            start--;
        }
        return ordered.subList(start, ordered.size());
    }

    private static List<Snapshot> sorted(List<Snapshot> history) {
        if (history == null || history.isEmpty()) {
            return List.of();
        }
        List<Snapshot> ordered = new ArrayList<>(history.size());
        for (Snapshot snapshot : history) {
            if (snapshot != null && snapshot.capturedAt() != null) {
                ordered.add(snapshot);
            }
        }
        ordered.sort(Comparator.comparing(Snapshot::capturedAt));
        return ordered;
    }

    private boolean hasEnough(LongSeries series) {
        return series != null && series.size() >= thresholds.minSamples();
    }

    /** Desviación relativa de {@code current} frente a {@code reference}. */
    private static double relativeTo(double reference, double current) {
        if (reference == 0.0) {
            return current == 0.0 ? 0.0 : 1.0;
        }
        return (current / reference) - 1.0;
    }

    private int magnitudeFor(double absoluteRatio) {
        if (absoluteRatio >= thresholds.magnitude3Ratio()) {
            return 3;
        }
        if (absoluteRatio >= thresholds.magnitude2Ratio()) {
            return 2;
        }
        return 1;
    }

    /**
     * La confianza la fija el tamaño de la muestra, no el tamaño de la desviación. Una desviación
     * enorme medida sobre cuatro capturas sigue siendo una conclusión frágil.
     */
    private Confidence confidenceFor(int samples) {
        return samples >= thresholds.highConfidenceSamples() ? Confidence.ALTA : Confidence.MEDIA;
    }

    /** Identificador reproducible: los mismos datos no generan una observación nueva al recalcular. */
    private static String id(InsightKind kind, String packageName, Instant at) {
        return "ins_" + kind.wire() + '_' + (packageName == null ? "device" : packageName) + '_'
                + at.toEpochMilli();
    }
}
