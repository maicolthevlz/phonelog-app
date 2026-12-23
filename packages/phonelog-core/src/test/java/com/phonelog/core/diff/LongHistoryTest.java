package com.phonelog.core.diff;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.phonelog.core.compare.ComparisonEngine;
import com.phonelog.core.expansion.HistoryAnalysis;
import com.phonelog.core.insight.InsightsEngine;
import com.phonelog.core.model.AppEntry;
import com.phonelog.core.model.Snapshot;
import com.phonelog.core.support.Fixtures;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * Las optimizaciones para historiales largos no pueden cambiar ni un resultado: aquí se comparan
 * con el recorrido completo sobre historiales pseudoaleatorios reproducibles.
 */
class LongHistoryTest {

    private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");
    private final DiffEngine engine = new DiffEngine(DiffThresholds.defaults(), ZoneOffset.UTC);

    /** @param shared si es verdadero, los estados sin cambios comparten objeto, como el almacén. */
    private static List<Snapshot> history(int captures, int apps, long seed, boolean shared) {
        Random random = new Random(seed);
        long[] storage = new long[apps];
        long[] version = new long[apps];
        AppEntry[] current = new AppEntry[apps];
        for (int i = 0; i < apps; i++) {
            storage[i] = (100 + random.nextInt(900)) * Fixtures.MB;
            version[i] = 1;
        }
        List<Snapshot> history = new ArrayList<>();
        for (int capture = 0; capture < captures; capture++) {
            List<AppEntry> entries = new ArrayList<>();
            for (int i = 0; i < apps; i++) {
                if (i > 0 && (i + capture) % 37 == 0) {
                    continue; // altas y bajas de visibilidad
                }
                boolean changed = random.nextInt(12) == 0;
                if (changed) {
                    storage[i] += (random.nextInt(400) - 150) * Fixtures.MB / 2;
                    storage[i] = Math.max(Fixtures.MB, storage[i]);
                    if (random.nextInt(4) == 0) {
                        version[i]++;
                    }
                }
                Fixtures.AppSpec spec = Fixtures.app("com.app" + i, "App " + i)
                        .version("1." + version[i], version[i])
                        .storage(storage[i]);
                if (i < 6) {
                    spec.usage((5 + random.nextInt(random.nextInt(9) == 0 ? 300 : 30)) * Fixtures.MINUTE);
                }
                AppEntry built = spec.build();
                if (!shared || !built.equals(current[i])) {
                    current[i] = built;
                }
                entries.add(current[i]);
            }
            history.add(Fixtures.snapshot(
                    "s" + capture,
                    START.plusSeconds(capture * 21_600L),
                    capture % 50 != 7,
                    entries,
                    (20 + random.nextInt(8)) * Fixtures.GB));
        }
        return history;
    }

    @Test
    void captureByCaptureProducesTheSameEventsAsTheFullWalk() {
        List<Snapshot> history = history(120, 40, 7, true);
        List<ChangeEvent> incremental = new ArrayList<>();
        for (int last = 1; last < history.size(); last++) {
            int from = Math.max(0, last + 1 - engine.latestWindow());
            incremental.addAll(engine.latestChanges(history.subList(from, last + 1), Fixtures.NOW));
        }
        List<ChangeEvent> full = new ArrayList<>(engine.changes(history, Fixtures.NOW));

        Comparator<ChangeEvent> byId = Comparator.comparing(ChangeEvent::id);
        incremental.sort(byId);
        full.sort(byId);
        assertFalse(full.isEmpty());
        assertTrue(full.stream().anyMatch(e -> e.kind() == ChangeKind.APP_USAGE_CHANGED));
        assertEquals(full, incremental);
    }

    @Test
    void sharingUnchangedStatesDoesNotChangeAnyEngineResult() {
        List<Snapshot> shared = history(90, 40, 11, true);
        List<Snapshot> copies = history(90, 40, 11, false);
        assertEquals(copies, shared);

        Instant from = shared.get(10).capturedAt();
        Instant to = shared.get(80).capturedAt();
        assertEquals(engine.changes(copies, to), engine.changes(shared, to));
        assertEquals(
                new InsightsEngine().analyze(copies, to), new InsightsEngine().analyze(shared, to));
        assertEquals(
                new ComparisonEngine(engine).compare(copies, from, to),
                new ComparisonEngine(engine).compare(shared, from, to));
        // Recortar el historial al tramo que se compara no cambia la respuesta.
        assertEquals(
                new ComparisonEngine(engine).compare(shared, from, to),
                new ComparisonEngine(engine).compare(shared.subList(10, 81), from, to));
    }

    @Test
    void oneCaptureHasNothingToCompareWith() {
        List<Snapshot> history = history(1, 5, 3, true);
        assertTrue(engine.latestChanges(history, Fixtures.NOW).isEmpty());
        assertTrue(engine.latestChanges(List.of(), Fixtures.NOW).isEmpty());
    }

    @Test
    void theReportStaysReadableAndSaysWhatItLeavesOut() {
        List<Snapshot> history = history(400, 40, 5, true);
        List<ChangeEvent> changes = engine.changes(history, Fixtures.NOW);
        var report = new HistoryAnalysis().analyze(history, changes, ZoneOffset.UTC, Fixtures.NOW);

        assertTrue(changes.size() > 200);
        assertTrue(report.updates().size() <= 201);
        assertTrue(report.chronicle().size() < 260);
        assertTrue(report.chronicle().stream()
                .anyMatch(row -> row.detail().contains("más recientes de " + changes.size())));
        // Los recuentos por mes siguen contando todos los cambios, también los no listados.
        long counted = report.monthly().stream()
                .mapToLong(row -> Long.parseLong(row.detail().replaceAll(".* · (\\d+) cambios.*", "$1")))
                .sum();
        assertEquals(changes.size(), counted);
    }
}
