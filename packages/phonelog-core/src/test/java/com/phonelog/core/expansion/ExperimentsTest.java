package com.phonelog.core.expansion;

import static org.junit.jupiter.api.Assertions.*;

import com.phonelog.core.expansion.Experiments.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class ExperimentsTest {
    private static final ZoneId ZONE = ZoneId.of("UTC");
    private static final Instant START = Instant.parse("2026-11-10T09:00:00Z");
    private static final Instant NOW = Instant.parse("2026-11-20T18:00:00Z");
    private final Experiments engine = new Experiments();

    /** Dos capturas al día con la mitad del uso cada una. */
    private static List<Point> days(int before, long beforeMinutes, int after, long afterMinutes) {
        var points = new ArrayList<Point>();
        for (int d = -before; d <= after; d++) {
            long minutes = (d <= 0 ? beforeMinutes : afterMinutes) + (d % 3) * 2;
            Instant day = START.plus(Duration.ofDays(d));
            points.add(new Point(day, minutes * 30_000, 1_000L));
            points.add(new Point(day.plus(Duration.ofHours(6)), minutes * 30_000, 2_000L));
        }
        return points;
    }

    private static Spec usage(Instant finished, Pause... pauses) {
        return new Spec(Metric.USAGE, START, finished, List.of(pauses));
    }

    @Test void clearReductionIsReportedWithoutClaimingCause() {
        var r = engine.evaluate(days(7, 60, 8, 20), usage(null), ZONE, NOW);
        assertEquals(Verdict.LOWER, r.verdict());
        assertEquals(7, r.daysBefore());
        assertEquals(8, r.daysDuring());
        assertTrue(r.before() > 55 * 60_000 && r.during() < 25 * 60_000);
        assertTrue(String.join(" ", r.explanation()).contains("no prueba"));
    }

    @Test void variationWithinNoiseIsNotAResult() {
        assertEquals(Verdict.NO_CLEAR_CHANGE, engine.evaluate(days(7, 60, 8, 61), usage(null), ZONE, NOW).verdict());
    }

    @Test void fewDaysAreInsufficient() {
        var r = engine.evaluate(days(2, 60, 8, 20), usage(null), ZONE, NOW);
        assertEquals(Verdict.INSUFFICIENT, r.verdict());
        assertNull(r.change());
        assertEquals(Verdict.INSUFFICIENT, engine.evaluate(List.of(), usage(null), ZONE, NOW).verdict());
    }

    @Test void pausedDaysAndDaysAfterFinishingDoNotCount() {
        var pause = new Pause(START.plus(Duration.ofDays(2)), START.plus(Duration.ofDays(3)));
        assertEquals(6, engine.evaluate(days(7, 60, 8, 20), usage(null, pause), ZONE, NOW).daysDuring());
        assertEquals(4, engine.evaluate(days(7, 60, 8, 20), usage(START.plus(Duration.ofDays(4))), ZONE, NOW).daysDuring());
        var open = new Pause(START.plus(Duration.ofDays(5)), null);
        assertEquals(4, engine.evaluate(days(7, 60, 8, 20), usage(null, open), ZONE, NOW).daysDuring());
    }

    @Test void storageUsesTheLastSizeOfEachDay() {
        var r = engine.evaluate(days(7, 60, 8, 20), new Spec(Metric.STORAGE, START, null, List.of()), ZONE, NOW);
        assertEquals(2_000L, r.before());
        assertEquals(Verdict.NO_CLEAR_CHANGE, r.verdict());
    }

    @Test void unmeasuredUsageIsNotZero() {
        var points = days(7, 60, 8, 20).stream().map(p -> new Point(p.at(), null, p.storageBytes())).toList();
        assertEquals(0, engine.evaluate(points, usage(null), ZONE, NOW).daysBefore());
    }
}
