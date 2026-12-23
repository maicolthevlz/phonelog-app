package com.phonelog.core.expansion;

import com.phonelog.core.model.*;
import com.phonelog.core.export.Exporter;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class HistoryAnalysisTest {
    private static final ZoneId ZONE = ZoneId.of("America/Bogota");
    private static final Instant NOW = Instant.parse("2026-11-19T18:00:00Z");
    private final HistoryAnalysis engine = new HistoryAnalysis();
    private Snapshot snapshot(String id, Instant at, long version, Long bytes, Long usage) {
        return new Snapshot("1.0", id, at, new DeviceState("Test", "A", "15", 35, null, new StorageInfo(1000000000L, 500000000L), null, null),
            new Capabilities(usage != null, bytes != null, PackageVisibility.FILTERED),
            List.of(new AppEntry("com.test", "Test", "v" + version, version, null, null, bytes, null, null, usage, null)), List.of());
    }
    @Test void emptyHistoryDoesNotFabricateDatesOrPatterns() {
        var r = engine.analyze(List.of(), List.of(), ZONE, NOW);
        assertNull(r.from()); assertNull(r.to()); assertEquals(0, r.snapshots());
        assertTrue(r.radar().isEmpty()); assertTrue(r.chronicle().isEmpty());
    }
    @Test void windowsOfTheSameDayAreAddedOnce() {
        var a = snapshot("a", NOW.minusSeconds(3600), 1, null, 60000L);
        var b = snapshot("b", NOW, 1, null, 120000L);
        var r = engine.analyze(List.of(b, a), List.of(), ZONE, NOW);
        assertEquals(1, r.observedDays()); assertEquals(a.capturedAt().toString(), r.from());
        assertEquals(1, r.habits().stream().filter(row -> row.packageName() != null).count());
        assertTrue(r.habits().get(0).detail().contains("3 min observados; media 3 min/día en 1 día"));
        assertTrue(r.habits().get(0).detail().contains("no equivale a días completos"));
        assertTrue(r.radar().isEmpty());
    }
    @Test void missingPermissionIsNotZeroUsage() {
        var r = engine.analyze(List.of(snapshot("a", NOW, 1, null, null)), List.of(), ZONE, NOW);
        assertTrue(r.habits().isEmpty()); assertTrue(r.updates().isEmpty());
    }
    @Test void updateImpactUsesCanonicalComparisonAndDeclaresCausalityLimit() {
        var a = snapshot("a", NOW.minusSeconds(3600), 1, 100000000L, null);
        var b = snapshot("b", NOW, 2, 300000000L, null);
        var r = engine.analyze(List.of(a, b), List.of(), ZONE, NOW);
        assertEquals(1, r.updates().size());
        assertTrue(r.updates().get(0).title().contains("v1 → v2"));
        assertTrue(r.updates().get(0).detail().contains("no evidencia causal"));
        assertTrue(r.storage().stream().anyMatch(row -> "com.test".equals(row.packageName())));
    }
    @Test void journalSplitsCalendarMonthsAndIsoWeeks() {
        var a = snapshot("a", Instant.parse("2026-10-30T18:00:00Z"), 1, null, null);
        var b = snapshot("b", NOW, 1, null, null);
        var r = engine.analyze(List.of(a, b), List.of(), ZONE, NOW);
        assertEquals(2, r.monthly().size()); assertEquals("Noviembre de 2026", r.monthly().get(0).title());
        assertEquals(2, r.weekly().size());
    }
    @Test void isoWeekUsesWeekBasedYear() {
        var s = snapshot("a", Instant.parse("2021-01-01T18:00:00Z"), 1, null, null);
        assertEquals("Semana del 28 de diciembre de 2020", engine.analyze(List.of(s), List.of(), ZONE, NOW).weekly().get(0).title());
    }
}
