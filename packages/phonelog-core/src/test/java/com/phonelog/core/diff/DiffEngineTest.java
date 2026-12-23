package com.phonelog.core.diff;

import com.phonelog.core.model.AppEntry;
import com.phonelog.core.model.Confidence;
import com.phonelog.core.model.Snapshot;
import com.phonelog.core.support.Fixtures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * El motor es la pieza con más valor del proyecto: sus reglas se prueban sin Android, sin Spring y
 * sin dispositivo (ADR-0001).
 */
class DiffEngineTest {

    private static final ZoneId UTC = ZoneId.of("UTC");
    private static final DiffEngine ENGINE = new DiffEngine(DiffThresholds.defaults(), UTC);
    private static final Instant NOW = Fixtures.NOW;
    private static final long FREE_40_GB = 40 * Fixtures.GB;

    private static AppEntry spotifyApp(long storageMb, String versionName, long versionCode, long usageMinutes) {
        return Fixtures.app("com.spotify.music", "Spotify")
                .version(versionName, versionCode)
                .installTime(500)
                .updateTime(5)
                .storage(storageMb * Fixtures.MB)
                .usage(usageMinutes * Fixtures.MINUTE)
                .build();
    }

    private static AppEntry tiktokApp() {
        return Fixtures.app("com.tiktok.app", "TikTok")
                .version("41.2.5", 4125)
                .storage(3328 * Fixtures.MB)
                .build();
    }

    private static AppEntry retiredApp() {
        return Fixtures.app("com.demo.retirada.01", "App observada retirada")
                .version("3.2.1", 321)
                .storage(240 * Fixtures.MB)
                .build();
    }

    private static List<ChangeEvent> ofKind(List<ChangeEvent> events, ChangeKind kind) {
        return events.stream().filter(event -> event.kind() == kind).toList();
    }

    @Test
    @DisplayName("Una app que ya estaba instalada y empieza a verse no es una instalación")
    void aNewlyVisibleAppIsNotAnInstallation() {
        Snapshot before = Fixtures.snapshot("a", NOW.minusSeconds(86400), true, List.of(tiktokApp()), Fixtures.GB);
        Snapshot after = Fixtures.snapshot("b", NOW, true, List.of(
                tiktokApp(),
                Fixtures.app("com.antigua", "Antigua").installTime(400).build(),
                Fixtures.app("com.nueva", "Nueva").installTime(NOW.minusSeconds(60)).build(),
                Fixtures.app("com.sinfecha", "Sin fecha").build()), Fixtures.GB);
        assertEquals(
                List.of("com.nueva", "com.sinfecha"),
                ofKind(ENGINE.compare(before, after, NOW), ChangeKind.APP_INSTALLED).stream()
                        .map(ChangeEvent::packageName).sorted().toList());
    }

    @Test
    @DisplayName("detecta alta, baja, actualización, almacenamiento y espacio libre")
    void detectsEveryPairwiseFamily() {
        Snapshot before = Fixtures.snapshot(
                "snp_a",
                NOW.minusSeconds(86400),
                true,
                List.of(
                        spotifyApp(1006, "8.9.40", 8940, 60),
                        tiktokApp(),
                        retiredApp()),
                Math.round(43.8 * Fixtures.GB));
        Snapshot after = Fixtures.snapshot(
                "snp_b",
                NOW,
                true,
                List.of(
                        Fixtures.app("com.spotify.music", "Spotify")
                                .version("8.9.62", 8962)
                                .installTime(500)
                                .updateTime(NOW.minusSeconds(7200))
                                .storage(1434 * Fixtures.MB)
                                .usage(100 * Fixtures.MINUTE)
                                .build(),
                        tiktokApp(),
                        Fixtures.app("com.notion.app", "Notion")
                                .version("0.9.14", 914)
                                .installTime(NOW.minusSeconds(7200))
                                .storage(96 * Fixtures.MB)
                                .build()),
                Math.round(39.2 * Fixtures.GB));

        List<ChangeEvent> events = ENGINE.compare(before, after, NOW);

        assertEquals(
                List.of(
                        ChangeKind.DEVICE_STORAGE_CHANGED,
                        ChangeKind.APP_INSTALLED,
                        ChangeKind.APP_REMOVED,
                        ChangeKind.APP_UPDATED,
                        ChangeKind.APP_STORAGE_CHANGED),
                events.stream().map(ChangeEvent::kind).sorted().toList(),
                "cinco familias, ni una más");

        ChangeEvent storage = ofKind(events, ChangeKind.APP_STORAGE_CHANGED).get(0);
        assertEquals("+428 MB", storage.delta());
        assertEquals(3, storage.magnitude());
        assertEquals(Confidence.MEDIA, storage.confidence());
        assertEquals("StorageStatsManager", storage.source());
        assertEquals(before.capturedAt(), storage.observationWindow().orElseThrow().from());
        assertEquals(after.capturedAt(), storage.observationWindow().orElseThrow().to());
        assertEquals("com.spotify.music", storage.packageName());

        ChangeEvent device = ofKind(events, ChangeKind.DEVICE_STORAGE_CHANGED).get(0);
        assertEquals("\u22124,6 GB", device.delta());
        assertEquals(3, device.magnitude());
        assertEquals(Confidence.ALTA, device.confidence());
        assertEquals("StatFs", device.source());

        ChangeEvent installed = ofKind(events, ChangeKind.APP_INSTALLED).get(0);
        assertEquals("Se instaló Notion", installed.title());
        assertEquals("nueva", installed.delta());
        assertEquals(2, installed.magnitude());
        assertEquals(TimeBucket.HOY, installed.bucket());
        assertEquals(
                NOW.minusSeconds(7200),
                installed.at(),
                "usa el instante del sistema si cae dentro de la ventana observada");

        ChangeEvent removed = ofKind(events, ChangeKind.APP_REMOVED).get(0);
        assertEquals(Confidence.BAJA, removed.confidence());
        assertEquals("3 apps", removed.delta());
        assertEquals("com.demo.retirada.01", removed.packageName());

        ChangeEvent updated = ofKind(events, ChangeKind.APP_UPDATED).get(0);
        assertEquals("8.9.62", updated.delta());
        assertEquals("Versión 8.9.40 \u2192 8.9.62", updated.sub());

        assertTrue(
                ofKind(events, ChangeKind.APP_USAGE_CHANGED).isEmpty(),
                "el uso necesita línea base: no se decide comparando dos capturas");

        for (int index = 1; index < events.size(); index++) {
            assertFalse(
                    events.get(index).at().isAfter(events.get(index - 1).at()),
                    "los cambios llegan del más reciente al más antiguo");
        }
    }

    @Test
    @DisplayName("el mismo par de capturas produce siempre el mismo identificador")
    void idsAreReproducible() {
        Snapshot before = Fixtures.snapshot(
                "snp_a", NOW.minusSeconds(86400), true, List.of(spotifyApp(1006, "8.9.40", 8940, 60)), FREE_40_GB);
        Snapshot after = Fixtures.snapshot(
                "snp_b", NOW, true, List.of(spotifyApp(1434, "8.9.62", 8962, 60)), FREE_40_GB);

        List<String> first = ENGINE.compare(before, after, NOW).stream().map(ChangeEvent::id).sorted().toList();
        List<String> second = ENGINE.compare(before, after, NOW).stream().map(ChangeEvent::id).sorted().toList();

        assertEquals(first, second);
        assertTrue(first.stream().allMatch(id -> id.startsWith("ev_snp_b_")));
    }

    @Test
    @DisplayName("conceder y retirar Acceso de uso son cambios en sí mismos")
    void permissionChanges() {
        List<AppEntry> apps = List.of(spotifyApp(1006, "8.9.40", 8940, 60));

        Snapshot withoutAccess = Fixtures.snapshot("snp_a", NOW.minusSeconds(86400), false, List.of(), FREE_40_GB);
        Snapshot withAccess = Fixtures.snapshot("snp_b", NOW, true, apps, FREE_40_GB);

        ChangeEvent granted = ENGINE.compare(withoutAccess, withAccess, NOW).get(0);
        assertEquals(ChangeKind.USAGE_PERMISSION_CHANGED, granted.kind());
        assertEquals("Concediste Acceso de uso", granted.title());
        assertEquals("", granted.delta());
        assertEquals(1, granted.magnitude());
        assertEquals(Confidence.ALTA, granted.confidence());
        assertEquals("AppOpsManager", granted.source());

        ChangeEvent revoked = ENGINE.compare(withAccess, withoutAccess, NOW).get(0);
        assertEquals("Retiraste Acceso de uso", revoked.title());
        assertEquals("sin permiso", revoked.delta());
    }

    @Test
    @DisplayName("lo que no se puede observar no produce eventos")
    void unobservableDataProducesNothing() {
        List<AppEntry> apps =
                List.of(Fixtures.app("com.spotify.music", "Spotify").withoutStorage().withoutUsage().build());
        Snapshot before = Fixtures.snapshot("snp_a", NOW.minusSeconds(86400), false, apps, null);
        Snapshot after = Fixtures.snapshot("snp_b", NOW, false, apps, null);

        assertTrue(ENGINE.compare(before, after, NOW).isEmpty());
    }

    @Test
    @DisplayName("los cambios pequeños no son noticia")
    void smallChangesAreNoise() {
        assertTrue(storageEvents(1000, 1020).isEmpty(), "+20 MB no llegan al mínimo absoluto");
        assertEquals(List.of(1), magnitudes(storageEvents(1000, 1030)));
        assertEquals(List.of(2), magnitudes(storageEvents(1000, 1060)));
        assertEquals(List.of(3), magnitudes(storageEvents(1000, 1300)));
    }

    private static List<Integer> magnitudes(List<ChangeEvent> events) {
        return events.stream().map(ChangeEvent::magnitude).toList();
    }

    private static List<ChangeEvent> storageEvents(long storageBeforeMb, long storageAfterMb) {
        Snapshot before = Fixtures.snapshot(
                "snp_a",
                NOW.minusSeconds(86400),
                false,
                List.of(Fixtures.app("com.demo.observada.01", "App observada 01")
                        .storage(storageBeforeMb * Fixtures.MB)
                        .build()),
                FREE_40_GB);
        Snapshot after = Fixtures.snapshot(
                "snp_b",
                NOW,
                false,
                List.of(Fixtures.app("com.demo.observada.01", "App observada 01")
                        .storage(storageAfterMb * Fixtures.MB)
                        .build()),
                FREE_40_GB);
        return ofKind(ENGINE.compare(before, after, NOW), ChangeKind.APP_STORAGE_CHANGED);
    }

    @Test
    @DisplayName("una desviación de uso solo se juzga contra la línea base")
    void usageAnomalyNeedsBaseline() {
        long[] baselineMinutes = {36, 44, 41, 52, 47, 58, 50};
        List<Snapshot> history = new ArrayList<>();
        for (int index = 0; index < baselineMinutes.length; index++) {
            history.add(usageSnapshot(index, baselineMinutes[index]));
        }
        history.add(usageSnapshot(baselineMinutes.length, 103));

        List<ChangeEvent> events = ENGINE.changes(history, NOW);

        assertEquals(1, events.size());
        ChangeEvent anomaly = events.get(0);
        assertEquals(ChangeKind.APP_USAGE_CHANGED, anomaly.kind());
        assertEquals("+78%", anomaly.delta());
        assertEquals(3, anomaly.magnitude());
        assertEquals(Confidence.MEDIA, anomaly.confidence());
        assertEquals("UsageStatsManager", anomaly.source());
        assertEquals(
                "Uso diario habitual 36\u201358 min \u00B7 última captura 1 h 43 min", anomaly.sub());
        assertTrue(anomaly.observationWindow().isEmpty(), "el uso es agregado, sin ventana propia");
        assertTrue(
                anomaly.meta().stream()
                        .anyMatch(entry -> entry.k().equals("BASELINE")
                                && entry.v().equals("7 días \u00B7 mediana 47 min")),
                "la línea base se declara con su tamaño y su mediana");
    }

    @Test
    @DisplayName("una bajada fuerte de uso también es un cambio")
    void usageDropIsAChange() {
        long[] baselineMinutes = {60, 62, 58, 61, 59, 63, 60};
        List<Snapshot> history = new ArrayList<>();
        for (int index = 0; index < baselineMinutes.length; index++) {
            history.add(usageSnapshot(index, baselineMinutes[index]));
        }
        history.add(usageSnapshot(baselineMinutes.length, 12));

        List<ChangeEvent> events = ENGINE.usageChanges(history, NOW);

        assertEquals(1, events.size());
        assertEquals("YouTube se usó menos de lo habitual", events.get(0).title());
        assertEquals(3, events.get(0).magnitude());
    }

    @Test
    @DisplayName("con pocas capturas no se habla de habitual")
    void fewSamplesIsNotABaseline() {
        List<Snapshot> history = List.of(usageSnapshot(0, 36), usageSnapshot(1, 44), usageSnapshot(2, 30));
        assertTrue(ENGINE.usageChanges(history, NOW).isEmpty());
    }

    @Test
    @DisplayName("una app sin historial no tiene línea base con la que compararse")
    void appWithoutHistoryIsIgnored() {
        long[] baselineMinutes = {36, 44, 41, 52, 47};
        List<Snapshot> history = new ArrayList<>();
        for (int index = 0; index < baselineMinutes.length; index++) {
            history.add(usageSnapshot(index, baselineMinutes[index]));
        }
        List<AppEntry> currentApps = new ArrayList<>(history.get(history.size() - 1).apps());
        currentApps.set(
                0,
                Fixtures.app("com.google.youtube", "YouTube")
                        .version("19.32.36", 1932)
                        .usage(40 * Fixtures.MINUTE)
                        .build());
        currentApps.add(Fixtures.app("com.demo.nueva", "App recién instalada")
                .usage(103 * Fixtures.MINUTE)
                .build());
        history.add(Fixtures.snapshot("snp_nueva", NOW, true, currentApps, FREE_40_GB));

        assertTrue(
                ENGINE.usageChanges(history, NOW).isEmpty(),
                "sin siete días de la misma app no hay 'habitual'; la app nueva no tiene base");
    }

    private static Snapshot usageSnapshot(int index, long minutes) {
        return Fixtures.snapshot(
                "snp_" + index,
                NOW.minusSeconds((long) (8 - index) * 86400),
                true,
                List.of(Fixtures.app("com.google.youtube", "YouTube")
                        .version("19.32.36", 1932)
                        .usage(minutes * Fixtures.MINUTE)
                        .build()),
                FREE_40_GB);
    }
}
