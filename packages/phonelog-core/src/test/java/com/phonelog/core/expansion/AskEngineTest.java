package com.phonelog.core.expansion;

import static org.junit.jupiter.api.Assertions.*;

import com.phonelog.core.diff.*;
import com.phonelog.core.expansion.HistoryAnalysis.Row;
import com.phonelog.core.model.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class AskEngineTest {
    private static final ZoneId ZONE = ZoneId.of("America/Bogota");
    /** Martes. */
    private static final Instant NOW = Instant.parse("2026-12-15T20:00:00Z");
    private static final Map<String, String> APPS =
        Map.of("com.maps", "Mapas", "com.photo", "Galería de Fotos", "com.x", "Uso");
    private final AskEngine engine = new AskEngine();

    private AskEngine.Question parse(String text) {
        return engine.parse(text, APPS, ZONE, NOW);
    }

    private String period(String text) {
        return String.join(" | ", parse(text).periods().stream()
            .map(x -> x.from() + ".." + x.to().minusDays(1)).toList());
    }

    @Test void understandsSpanishDates() {
        assertEquals("2026-12-15..2026-12-15", period("¿qué pasó hoy?"));
        assertEquals("2026-12-14..2026-12-14", period("uso de ayer"));
        assertEquals("2026-12-13..2026-12-13", period("uso de anteayer"));
        assertEquals("2026-12-14..2026-12-15", period("esta semana"));
        assertEquals("2026-12-07..2026-12-13", period("¿qué cambió la semana pasada?"));
        assertEquals("2026-11-01..2026-11-30", period("espacio del mes pasado"));
        assertEquals("2026-12-06..2026-12-15", period("los últimos 10 días"));
        assertEquals("2026-12-02..2026-12-15", period("las últimas dos semanas"));
        assertEquals("2026-12-12..2026-12-12", period("hace tres días"));
        assertEquals("2026-10-01..2026-10-31", period("qué creció en octubre"));
        assertEquals("2025-12-01..2025-12-31", period("en diciembre de 2025"));
        assertEquals("2026-11-05..2026-11-05", period("el 5 de noviembre"));
        assertEquals("2026-11-05..2026-11-05", period("el 2026-11-05"));
        assertEquals("2025-12-25..2025-12-25", period("el 25/12"), "sin año, la última que ya pasó");
        assertEquals("2026-11-03..2026-11-09", period("del 3 al 9 de noviembre"));
        assertEquals("2026-10-28..2026-11-02", period("entre el 28 de octubre y el 2 de noviembre"));
        assertEquals("2026-11-20..2026-12-15", period("desde el 20 de noviembre"));
        assertEquals("2026-10-01..2026-12-15", period("desde octubre"));
        assertEquals("2025-01-01..2025-12-31", period("el año pasado"));
        assertEquals("2026-11-01..2026-11-30 | 2026-10-01..2026-10-31", period("compara noviembre con octubre"));
    }

    @Test void understandsTopicsAppsAndComparisons() {
        var q = parse("¿Cuánto espacio y tiempo de uso tuvo la galeria de fotos la semana pasada frente a la anterior?");
        assertEquals("com.photo", q.packageName());
        assertEquals(Set.of(AskEngine.Topic.SPACE, AskEngine.Topic.USAGE), q.topics());
        assertTrue(q.compare());
        assertEquals(List.of(), q.ignored());
        // «Uso» también es el nombre de una app, pero nadie que escriba «uso» pregunta por ella.
        assertNull(parse("uso de ayer").packageName());
        assertEquals(Set.of(AskEngine.Topic.REMOVED), parse("¿qué desinstalé?").topics());
        assertEquals(List.of("tiktok"), parse("uso de TikTok ayer").ignored());
    }

    private static Snapshot snapshot(String at, long mapsBytes, Long mapsUsage, Long photoUsage) {
        return new Snapshot("1.0", at, Instant.parse(at),
            new DeviceState("Test", "A", "15", 35, null, new StorageInfo(64_000_000_000L, 9_000_000_000L),
                null, new BatteryInfo(60, false, 12)),
            new Capabilities(true, true, PackageVisibility.FILTERED),
            List.of(new AppEntry("com.maps", "Mapas", "1", 1L, null, null, mapsBytes, null, null, mapsUsage, null),
                new AppEntry("com.photo", "Galería de Fotos", "1", 1L, null, null, 50_000_000L, null, null, photoUsage, null)),
            List.of());
    }

    private static AskEngine.History history(List<Snapshot> all, List<ChangeEvent> changes) {
        return new AskEngine.History() {
            public List<Snapshot> between(Instant from, Instant to) {
                var start = all.stream().map(Snapshot::capturedAt).filter(a -> !a.isAfter(from))
                    .max(Comparator.naturalOrder()).orElse(from);
                return all.stream().filter(s -> !s.capturedAt().isBefore(start) && !s.capturedAt().isAfter(to)).toList();
            }
            public List<ChangeEvent> changes(Instant from, Instant to) {
                return changes.stream().filter(e -> !e.at().isBefore(from) && !e.at().isAfter(to)).toList();
            }
            public Instant first() { return all.isEmpty() ? null : all.get(0).capturedAt(); }
            public Instant last() { return all.isEmpty() ? null : all.get(all.size() - 1).capturedAt(); }
        };
    }

    private static final List<Snapshot> HISTORY = List.of(
        snapshot("2026-12-01T12:00:00Z", 100_000_000L, 0L, 0L),
        snapshot("2026-12-08T17:00:00Z", 100_000_000L, 600_000L, 60_000L),
        snapshot("2026-12-08T23:00:00Z", 100_000_000L, 1_200_000L, null),
        snapshot("2026-12-14T17:00:00Z", 900_000_000L, 3_600_000L, 60_000L),
        snapshot("2026-12-15T17:00:00Z", 900_000_000L, 1_800_000L, null));

    private List<Row> ask(String text) {
        return engine.ask(text, APPS, history(HISTORY, List.of()), ZONE, NOW);
    }

    private static String text(List<Row> rows) {
        return String.join("\n", rows.stream().map(r -> r.title() + ": " + r.detail()).toList());
    }

    private static void assertHas(String answer, String... parts) {
        for (String part : parts) {
            assertTrue(answer.contains(part), "falta «" + part + "» en:\n" + answer);
        }
    }

    @Test void sumsTheWindowsOfThePeriodAndComparesPerObservedDay() {
        assertHas(text(ask("uso de mapas esta semana comparado con la semana pasada")),
            "esta semana, comparado con la semana pasada",
            "1 h 30 min en total", // 60 + 30
            "30 min en total", // 10 + 20
            "Diferencia de uso: 15 min más por día observado"); // 45 frente a 30
    }

    @Test void spaceOfOneAppComesFromTheTwoEnds() {
        assertHas(text(ask("¿cuánto creció Mapas en los últimos 10 días?")), "95 MB → 858 MB");
    }

    @Test void saysWhatItDidNotUnderstandInsteadOfGuessing() {
        assertEquals("Consulta no reconocida", ask("¿Quién me espía?").get(0).title());
        assertHas(text(ask("uso de TikTok ayer")), "No he tenido en cuenta: tiktok");
        assertHas(text(ask("uso del 31 de febrero")), "no es una fecha que exista");
        assertHas(text(ask("uso en marzo de 2030")), "todavía no ha llegado");
        assertHas(text(ask("uso en enero de 2024")), "Sin datos suficientes");
        assertEquals("Sin historial", engine.ask("uso", APPS, history(List.of(), List.of()), ZONE, NOW).get(0).title());
        assertEquals("No puedo responder a eso", ask("uso ".repeat(200)).get(0).title());
    }

    @Test void listsStoredChangesOfThePeriod() {
        var update = ChangeEvent.builder(ChangeKind.APP_UPDATED, Instant.parse("2026-12-14T17:00:00Z"), TimeBucket.AYER)
            .id("u").title("Mapas").delta("v1 → v2").magnitude(1).confidence(Confidence.ALTA).source("t")
            .packageName("com.maps").build();
        var h = history(HISTORY, List.of(update));
        assertHas(text(engine.ask("¿qué se actualizó ayer?", APPS, h, ZONE, NOW)), "v1 → v2");
        assertHas(text(engine.ask("¿qué se actualizó hoy?", APPS, h, ZONE, NOW)), "Ninguno registrado");
        assertHas(text(engine.ask("batería de ayer", APPS, h, ZONE, NOW)), "60 %");
    }
}
