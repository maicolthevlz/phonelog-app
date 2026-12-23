package com.phonelog.core.expansion;

import static org.junit.jupiter.api.Assertions.*;

import com.phonelog.core.diff.*;
import com.phonelog.core.expansion.AlertPolicy.*;
import com.phonelog.core.model.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class AlertPolicyTest {
    private static final ZoneId ZONE = ZoneId.of("UTC");
    private static final Instant NOON = Instant.parse("2026-12-15T12:00:00Z");
    private static final Settings ALL = new Settings(true, true, true, 24);
    private static final Alert SPACE = new Alert(Topic.STORAGE, "s", "t", "x");
    private static final Alert RISK = new Alert(Topic.SECURITY, "r", "t", "x");
    private final AlertPolicy policy = new AlertPolicy();

    private Optional<Alert> choose(List<Alert> alerts, Settings settings, Map<String, Instant> sent, Instant now) {
        return policy.choose(alerts, settings, sent, now, ZONE);
    }

    @Test void atMostOneAndSecurityFirst() {
        assertEquals(RISK, choose(List.of(SPACE, RISK), ALL, Map.of(), NOON).orElseThrow());
        assertEquals(SPACE, choose(List.of(SPACE, RISK), new Settings(false, true, true, 24), Map.of(), NOON).orElseThrow());
        assertTrue(choose(List.of(SPACE, RISK), new Settings(false, false, false, 24), Map.of(), NOON).isEmpty());
    }

    @Test void neverAtNightNorTooOftenNorTwiceForTheSameReason() {
        assertTrue(choose(List.of(RISK), ALL, Map.of(), Instant.parse("2026-12-15T23:30:00Z")).isEmpty());
        assertTrue(choose(List.of(RISK), ALL, Map.of(), Instant.parse("2026-12-15T07:59:00Z")).isEmpty());
        assertTrue(choose(List.of(RISK), ALL, Map.of("otro", NOON.minus(Duration.ofHours(5))), NOON).isEmpty());
        assertTrue(choose(List.of(RISK), ALL, Map.of("r", NOON.minus(Duration.ofDays(5))), NOON).isEmpty());
        assertTrue(choose(List.of(RISK), ALL, Map.of("r", NOON.minus(Duration.ofDays(15))), NOON).isPresent());
    }

    private static Snapshot snapshot(long free, long appBytes) {
        return new Snapshot("1.0", "s" + free, NOON,
            new DeviceState(null, null, null, null, null, new StorageInfo(100_000_000_000L, free), null, null),
            new Capabilities(false, true, PackageVisibility.FILTERED),
            List.of(new AppEntry("com.a", "Alfa", "1", 1L, null, null, appBytes, null, null, null, null)), List.of());
    }

    private static ChangeEvent change(ChangeKind kind) {
        return ChangeEvent.builder(kind, NOON, TimeBucket.HOY).id(kind.name()).title("Alfa").delta("").magnitude(3)
            .confidence(Confidence.ALTA).source("t").packageName("com.a").build();
    }

    @Test void lowStorageOnlyWhenCrossingTheLine() {
        assertEquals("storage-low", policy.fromCapture(snapshot(9_000_000_000L, 1), snapshot(4_000_000_000L, 1), List.of()).get(0).key());
        assertTrue(policy.fromCapture(snapshot(4_500_000_000L, 1), snapshot(4_000_000_000L, 1), List.of()).isEmpty());
        assertTrue(policy.fromCapture(null, snapshot(50_000_000_000L, 1), List.of()).isEmpty());
    }

    @Test void onlyBigGrowthIsWorthInterrupting() {
        var changes = List.of(change(ChangeKind.APP_STORAGE_CHANGED));
        assertTrue(policy.fromCapture(snapshot(50_000_000_000L, 1), snapshot(50_000_000_000L, 300_000_000L), changes).isEmpty());
        var alert = policy.fromCapture(snapshot(50_000_000_000L, 1), snapshot(50_000_000_000L, 3_000_000_000L), changes).get(0);
        assertEquals("Alfa ha crecido 2,8 GB", alert.title());
    }

    @Test void installedAndRemovedAppsShareOneAlert() {
        var alerts = policy.fromCapture(null, snapshot(50_000_000_000L, 1),
            List.of(change(ChangeKind.APP_INSTALLED), change(ChangeKind.APP_REMOVED)));
        assertEquals(1, alerts.size());
        assertEquals("1 app nueva y 1 app que ya no está.", alerts.get(0).text());
    }
}
