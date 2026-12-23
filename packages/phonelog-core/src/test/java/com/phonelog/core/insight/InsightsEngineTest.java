package com.phonelog.core.insight;

import com.phonelog.core.model.Confidence;
import com.phonelog.core.model.Snapshot;
import com.phonelog.core.support.Fixtures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static com.phonelog.core.support.Fixtures.GB;
import static com.phonelog.core.support.Fixtures.MB;
import static com.phonelog.core.support.Fixtures.MINUTE;
import static com.phonelog.core.support.Fixtures.app;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * El motor de observaciones estadísticas.
 *
 * <p>Lo que más se prueba aquí es el <b>silencio</b>: que no hable cuando no tiene datos, cuando
 * la desviación es ruido, o cuando la cifra es irrelevante en términos absolutos.
 */
class InsightsEngineTest {

    private final InsightsEngine engine =
            new InsightsEngine(InsightThresholds.defaults(), ZoneOffset.UTC);

    /** Historial de capturas diarias con el almacenamiento indicado para una sola app. */
    private static List<Snapshot> storageHistory(String packageName, long... bytes) {
        List<Snapshot> history = new ArrayList<>();
        for (int index = 0; index < bytes.length; index++) {
            int daysAgo = bytes.length - 1 - index;
            history.add(Fixtures.snapshot(
                    "snp_" + index,
                    Fixtures.daysBefore(daysAgo),
                    true,
                    List.of(app(packageName, "Spotify").storage(bytes[index]).build()),
                    40 * GB));
        }
        return history;
    }

    private static List<Snapshot> usageHistory(String packageName, long... millis) {
        List<Snapshot> history = new ArrayList<>();
        for (int index = 0; index < millis.length; index++) {
            int daysAgo = millis.length - 1 - index;
            history.add(Fixtures.snapshot(
                    "snp_" + index,
                    Fixtures.daysBefore(daysAgo),
                    true,
                    List.of(app(packageName, "Spotify").storage(500 * MB).usage(millis[index]).build()),
                    40 * GB));
        }
        return history;
    }

    private static Optional<Insight> firstOf(List<Insight> insights, InsightKind kind) {
        return insights.stream().filter(insight -> insight.kind() == kind).findFirst();
    }

    @Test
    @DisplayName("Sin capturas no hay observaciones")
    void noHistoryNoInsights() {
        assertTrue(engine.analyze(List.of(), Fixtures.NOW).isEmpty());
        assertTrue(engine.analyze(null, Fixtures.NOW).isEmpty());
    }

    @Test
    @DisplayName("Con menos capturas que el mínimo exigido, el motor calla")
    void belowMinimumSamplesStaysSilent() {
        // Cuatro capturas: tres de línea base y la actual. El mínimo son cuatro de base.
        List<Snapshot> history =
                storageHistory("com.spotify.music", 500 * MB, 500 * MB, 500 * MB, 2 * GB);

        assertTrue(
                engine.analyze(history, Fixtures.NOW).isEmpty(),
                "con tres observaciones previas no hay «habitual»");
    }

    @Test
    @DisplayName("Spotify ocupa más almacenamiento que en sus observaciones habituales")
    void detectsStorageAboveUsual() {
        List<Snapshot> history = storageHistory(
                "com.spotify.music", 500 * MB, 510 * MB, 495 * MB, 505 * MB, 500 * MB, 2 * GB);

        List<Insight> insights = engine.analyze(history, Fixtures.NOW);
        Optional<Insight> found = firstOf(insights, InsightKind.APP_STORAGE_ABOVE_USUAL);

        assertTrue(found.isPresent(), "una subida de 500 MB a 2 GB es una desviación real");
        Insight insight = found.get();
        assertTrue(
                insight.title().contains("Spotify")
                        && insight.title().contains("más almacenamiento"),
                "el título nombra la app y la dirección: " + insight.title());
        assertTrue(insight.detail().contains("habitual"), "el detalle da el recorrido habitual");
        assertEquals("com.spotify.music", insight.packageName());
        assertEquals(5, insight.sampleCount());
        assertEquals(3, insight.magnitude(), "cuadruplicar lo habitual pesa 3");
    }

    @Test
    @DisplayName("Lo habitual son los últimos 90 días, no lo que ocupaba hace un año")
    void baselineForgetsOldHistory() {
        // Un año con 500 MB y los últimos tres meses con 2 GB: hoy 2 GB es lo normal.
        Snapshot sample = storageHistory("com.spotify.music", 500 * MB).get(0);
        List<Snapshot> history = new java.util.ArrayList<>();
        for (int daysAgo = 460; daysAgo >= 0; daysAgo--) {
            Snapshot shape = storageHistory("com.spotify.music", daysAgo > 95 ? 500 * MB : 2 * GB).get(0);
            history.add(new Snapshot(sample.schemaVersion(), "d" + daysAgo,
                    Fixtures.NOW.minus(java.time.Duration.ofDays(daysAgo)),
                    shape.device(), shape.capabilities(), shape.apps(), shape.observations()));
        }

        assertTrue(firstOf(engine.analyze(history, Fixtures.NOW), InsightKind.APP_STORAGE_ABOVE_USUAL).isEmpty());
    }

    @Test
    @DisplayName("También se detecta una bajada, sin afirmar que fue una limpieza")
    void detectsStorageBelowUsual() {
        List<Snapshot> history = storageHistory(
                "com.spotify.music", 2 * GB, 2 * GB, 1900 * MB, 2 * GB, 2 * GB, 400 * MB);

        Optional<Insight> found =
                firstOf(engine.analyze(history, Fixtures.NOW), InsightKind.APP_STORAGE_BELOW_USUAL);

        assertTrue(found.isPresent());
        assertTrue(found.get().title().contains("menos almacenamiento"));
        assertFalse(
                found.get().detail().toLowerCase(java.util.Locale.ROOT).contains("porque"),
                "no se atribuye causa");
    }

    @Test
    @DisplayName("Una desviación relativa grande sobre cifras pequeñas no es noticia")
    void ignoresRelativelyLargeButAbsolutelyTinyDeviation() {
        // De 2 MB a 8 MB: +300 %, pero son 6 MB. Por debajo del mínimo absoluto.
        List<Snapshot> history =
                storageHistory("com.pequena.app", 2 * MB, 2 * MB, 2 * MB, 2 * MB, 2 * MB, 8 * MB);

        assertTrue(engine.analyze(history, Fixtures.NOW).isEmpty());
    }

    @Test
    @DisplayName("Una desviación absoluta grande sobre una app enorme tampoco, si es relativamente ruido")
    void ignoresAbsolutelyLargeButRelativelyTinyDeviation() {
        // De 20 GB a 20,06 GB: 60 MB de diferencia (supera el mínimo absoluto) pero es un 0,3 %.
        long base = 20 * GB;
        List<Snapshot> history =
                storageHistory("com.grande.app", base, base, base, base, base, base + 60 * MB);

        assertTrue(engine.analyze(history, Fixtures.NOW).isEmpty());
    }

    @Test
    @DisplayName("Oscilación normal: no hay nada que contar")
    void normalOscillationIsSilent() {
        List<Snapshot> history = storageHistory(
                "com.spotify.music", 500 * MB, 505 * MB, 498 * MB, 502 * MB, 500 * MB, 503 * MB);

        assertTrue(engine.analyze(history, Fixtures.NOW).isEmpty());
    }

    @Test
    @DisplayName("Uso muy por encima de la mediana")
    void detectsUsageAboveUsual() {
        List<Snapshot> history = usageHistory(
                "com.spotify.music",
                30 * MINUTE,
                32 * MINUTE,
                28 * MINUTE,
                31 * MINUTE,
                30 * MINUTE,
                180 * MINUTE);

        Optional<Insight> found =
                firstOf(engine.analyze(history, Fixtures.NOW), InsightKind.APP_USAGE_ABOVE_USUAL);

        assertTrue(found.isPresent());
        assertTrue(found.get().title().contains("se ha usado más"));
        assertEquals(3, found.get().magnitude());
    }

    @Test
    @DisplayName("Un uso por debajo del mínimo analizable no genera observación")
    void ignoresTinyUsage() {
        // Oscilación entre 1 y 4 minutos: relativamente enorme, informativamente nada.
        List<Snapshot> history = usageHistory(
                "com.spotify.music", MINUTE, MINUTE, MINUTE, MINUTE, MINUTE, 4 * MINUTE);

        assertTrue(
                firstOf(engine.analyze(history, Fixtures.NOW), InsightKind.APP_USAGE_ABOVE_USUAL)
                        .isEmpty());
    }

    @Test
    @DisplayName("Caer a cero desde un uso alto sí es noticia")
    void detectsUsageCollapse() {
        List<Snapshot> history = usageHistory(
                "com.spotify.music",
                120 * MINUTE,
                118 * MINUTE,
                125 * MINUTE,
                119 * MINUTE,
                120 * MINUTE,
                0L);

        Optional<Insight> found =
                firstOf(engine.analyze(history, Fixtures.NOW), InsightKind.APP_USAGE_BELOW_USUAL);

        assertTrue(found.isPresent(), "pasar de 2 h a 0 es una desviación relevante");
        assertTrue(found.get().title().contains("se ha usado menos"));
    }

    @Test
    @DisplayName("Sin Acceso de uso no hay serie de uso y por tanto no hay conclusiones de uso")
    void withoutUsageAccessNoUsageInsights() {
        List<Snapshot> history = new ArrayList<>();
        for (int index = 0; index < 6; index++) {
            history.add(Fixtures.snapshot(
                    "snp_" + index,
                    Fixtures.daysBefore(5 - index),
                    false,
                    List.of(app("com.spotify.music", "Spotify").withoutStorage().withoutUsage().build()),
                    40 * GB));
        }

        List<Insight> insights = engine.analyze(history, Fixtures.NOW);

        assertTrue(
                insights.stream().noneMatch(insight -> insight.kind().name().startsWith("APP_")),
                "sin datos observados no se concluye nada sobre las apps");
    }

    @Test
    @DisplayName("La confianza la fija el tamaño de la muestra, no el de la desviación")
    void confidenceComesFromSampleSize() {
        List<Snapshot> small = storageHistory(
                "com.spotify.music", 500 * MB, 500 * MB, 500 * MB, 500 * MB, 500 * MB, 4 * GB);
        Insight fromSmall =
                firstOf(engine.analyze(small, Fixtures.NOW), InsightKind.APP_STORAGE_ABOVE_USUAL)
                        .orElseThrow();
        assertEquals(Confidence.MEDIA, fromSmall.confidence(), "5 muestras: confianza media");

        long[] many = new long[13];
        for (int index = 0; index < 12; index++) {
            many[index] = 500 * MB;
        }
        many[12] = 4 * GB;
        Insight fromMany =
                firstOf(engine.analyze(storageHistory("com.spotify.music", many), Fixtures.NOW),
                                InsightKind.APP_STORAGE_ABOVE_USUAL)
                        .orElseThrow();
        assertEquals(Confidence.ALTA, fromMany.confidence(), "12 muestras: confianza alta");
    }

    @Test
    @DisplayName("Menos espacio libre que de costumbre")
    void detectsFreeSpaceBelowUsual() {
        List<Snapshot> history = new ArrayList<>();
        long[] free = {40 * GB, 41 * GB, 39 * GB, 40 * GB, 40 * GB, 8 * GB};
        for (int index = 0; index < free.length; index++) {
            history.add(Fixtures.snapshot(
                    "snp_" + index,
                    Fixtures.daysBefore(free.length - 1 - index),
                    true,
                    List.of(app("com.a", "A").storage(100 * MB).build()),
                    free[index]));
        }

        assertTrue(
                firstOf(engine.analyze(history, Fixtures.NOW), InsightKind.DEVICE_FREE_SPACE_BELOW_USUAL)
                        .isPresent());
    }

    @Test
    @DisplayName("Que haya aparecido espacio libre no se avisa: no es un problema")
    void moreFreeSpaceIsNotReported() {
        List<Snapshot> history = new ArrayList<>();
        long[] free = {8 * GB, 8 * GB, 9 * GB, 8 * GB, 8 * GB, 60 * GB};
        for (int index = 0; index < free.length; index++) {
            history.add(Fixtures.snapshot(
                    "snp_" + index,
                    Fixtures.daysBefore(free.length - 1 - index),
                    true,
                    List.of(app("com.a", "A").storage(100 * MB).build()),
                    free[index]));
        }

        assertTrue(
                firstOf(engine.analyze(history, Fixtures.NOW), InsightKind.DEVICE_FREE_SPACE_BELOW_USUAL)
                        .isEmpty());
    }

    @Test
    @DisplayName("Un hueco en la observación se declara, con su tramo")
    void declaresObservationGap() {
        // Capturas cada hora y, en medio, un silencio de cinco días.
        List<Snapshot> history = new ArrayList<>();
        Instant start = Fixtures.NOW.minusSeconds(10 * 86400L);
        for (int index = 0; index < 4; index++) {
            history.add(snapshotAt("a" + index, start.plusSeconds(index * 3600L)));
        }
        Instant afterGap = start.plusSeconds(5 * 86400L);
        for (int index = 0; index < 4; index++) {
            history.add(snapshotAt("b" + index, afterGap.plusSeconds(index * 3600L)));
        }

        Optional<Insight> gap =
                firstOf(engine.analyze(history, Fixtures.NOW), InsightKind.OBSERVATION_GAP);

        assertTrue(gap.isPresent());
        assertTrue(gap.get().detail().contains("no cuando ocurrieron"),
                "el hueco explica que la fecha de detección no es la del hecho");
        assertEquals(Confidence.ALTA, gap.get().confidence(), "el hueco es un hecho del historial");
    }

    @Test
    @DisplayName("Capturas regulares y espaciadas no son un hueco")
    void regularSparseCapturesAreNotGaps() {
        // Una captura semanal: el intervalo es grande pero es el ritmo normal de este historial.
        List<Snapshot> history = new ArrayList<>();
        for (int index = 0; index < 8; index++) {
            history.add(snapshotAt("w" + index, Fixtures.NOW.minusSeconds((8L - index) * 7 * 86400L)));
        }

        assertTrue(
                firstOf(engine.analyze(history, Fixtures.NOW), InsightKind.OBSERVATION_GAP).isEmpty(),
                "el ritmo habitual de este historial es semanal");
    }

    @Test
    @DisplayName("Los identificadores son reproducibles: recalcular no duplica observaciones")
    void idsAreReproducible() {
        List<Snapshot> history = storageHistory(
                "com.spotify.music", 500 * MB, 500 * MB, 500 * MB, 500 * MB, 500 * MB, 4 * GB);

        List<String> once = engine.analyze(history, Fixtures.NOW).stream().map(Insight::id).toList();
        List<String> twice = engine.analyze(history, Fixtures.NOW).stream().map(Insight::id).toList();

        assertEquals(once, twice);
        assertEquals(once.size(), once.stream().distinct().count(), "sin ids repetidos");
    }

    @Test
    @DisplayName("El historial se ordena solo: el almacén no garantiza el orden")
    void sortsHistoryItself() {
        List<Snapshot> ordered = storageHistory(
                "com.spotify.music", 500 * MB, 500 * MB, 500 * MB, 500 * MB, 500 * MB, 4 * GB);
        List<Snapshot> shuffled = new ArrayList<>(ordered);
        java.util.Collections.reverse(shuffled);

        assertEquals(
                engine.analyze(ordered, Fixtures.NOW).stream().map(Insight::id).toList(),
                engine.analyze(shuffled, Fixtures.NOW).stream().map(Insight::id).toList());
    }

    @Test
    @DisplayName("Un mínimo de muestras por debajo de 2 es un error de programación")
    void rejectsImpossibleMinSamples() {
        org.junit.jupiter.api.Assertions.assertThrows(
                IllegalArgumentException.class,
                () -> new InsightThresholds(1, 10, 0.25, 50 * MB, 0.4, 15 * MINUTE, 0.15, GB, 0.5, 1.0, 3.0, 36));
    }

    private static Snapshot snapshotAt(String id, Instant at) {
        return Fixtures.snapshot(
                id, at, true, List.of(app("com.a", "A").storage(100 * MB).usage(20 * MINUTE).build()), 40 * GB);
    }
}
