package com.phonelog.core.compare;

import com.phonelog.core.model.AppEntry;
import com.phonelog.core.model.BatteryInfo;
import com.phonelog.core.model.Capabilities;
import com.phonelog.core.model.Confidence;
import com.phonelog.core.model.DeviceState;
import com.phonelog.core.model.MemoryInfo;
import com.phonelog.core.model.Observation;
import com.phonelog.core.model.PackageVisibility;
import com.phonelog.core.model.Snapshot;
import com.phonelog.core.model.StorageInfo;
import com.phonelog.core.support.Fixtures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static com.phonelog.core.support.Fixtures.GB;
import static com.phonelog.core.support.Fixtures.MB;
import static com.phonelog.core.support.Fixtures.MINUTE;
import static com.phonelog.core.support.Fixtures.app;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** La función estrella: comparar dos momentos que el usuario elige. */
class ComparisonEngineTest {

    private final ComparisonEngine engine = new ComparisonEngine();

    /** Captura con control total de capacidades (para los casos de permiso revocado). */
    private static Snapshot snapshot(
            String id, Instant at, boolean usageAccess, List<AppEntry> apps, Long freeBytes) {
        return new Snapshot(
                "1.0",
                id,
                at,
                new DeviceState(
                        "Google",
                        "Pixel 8",
                        "15",
                        35,
                        "2026-08-05",
                        new StorageInfo(128 * GB, freeBytes),
                        new MemoryInfo(8 * GB, null, false),
                        new BatteryInfo(62, false, null)),
                new Capabilities(usageAccess, usageAccess, PackageVisibility.FILTERED),
                apps,
                List.of(new Observation("device.storage.freeBytes", "StatFs", Confidence.ALTA, null)));
    }

    @Test
    @DisplayName("Sin historial, la pregunta se responde con honestidad en lugar de un error")
    void emptyHistoryIsAnsweredNotThrown() {
        ComparisonResult result =
                engine.compare(List.of(), Fixtures.daysBefore(7), Fixtures.NOW);

        assertFalse(result.comparable());
        assertFalse(result.limitations().isEmpty(), "se explica por qué no se puede comparar");
        assertNull(result.from());
        assertFalse(result.usage().observable());
    }

    @Test
    @DisplayName("Una fecha sin captura usa la observación vigente y lo declara")
    void resolvesToSnapshotInEffect() {
        // Capturas el día 10 y el día 2. Se pregunta por el día 5: vigente es la del día 10
        // (que en días-antes es la más antigua de las dos).
        List<Snapshot> history = List.of(
                snapshot("a", Fixtures.daysBefore(10), true, List.of(app("com.a", "A").storage(100 * MB).build()), 40 * GB),
                snapshot("b", Fixtures.daysBefore(2), true, List.of(app("com.a", "A").storage(100 * MB).build()), 38 * GB));

        ComparisonResult result = engine.compare(history, Fixtures.daysBefore(5), Fixtures.NOW);

        assertTrue(result.comparable());
        assertEquals("a", result.from().id(), "la captura vigente el día 5 es la del día 10");
        assertEquals("b", result.to().id());
        assertTrue(
                result.limitations().stream().anyMatch(note -> note.contains("no coinciden")),
                "se declara que las fechas no coinciden con una captura");
    }

    @Test
    @DisplayName("No se elige una captura posterior a la fecha pedida")
    void neverPicksASnapshotAfterTheRequestedDate() {
        // Solo hay capturas recientes; se pregunta por un momento anterior a todas ellas.
        List<Snapshot> history = List.of(
                snapshot("a", Fixtures.daysBefore(3), true, List.of(app("com.a", "A").storage(100 * MB).build()), 40 * GB),
                snapshot("b", Fixtures.daysBefore(1), true, List.of(app("com.a", "A").storage(100 * MB).build()), 39 * GB));

        ComparisonResult result = engine.compare(history, Fixtures.daysBefore(30), Fixtures.NOW);

        // Se cae en la primera captura existente, y la cobertura lo dice.
        assertEquals("a", result.from().id());
        assertTrue(Fixtures.daysBefore(30).isBefore(result.coverage().resolvedFrom()));
        assertFalse(result.coverage().exact());
    }

    @Test
    @DisplayName("Dos fechas sobre la misma captura no son comparables, y se explica")
    void sameSnapshotIsNotComparable() {
        List<Snapshot> history = List.of(
                snapshot("a", Fixtures.daysBefore(5), true, List.of(app("com.a", "A").storage(100 * MB).build()), 40 * GB));

        ComparisonResult result =
                engine.compare(history, Fixtures.daysBefore(3), Fixtures.daysBefore(2));

        assertFalse(result.comparable());
        assertTrue(result.limitations().stream().anyMatch(note -> note.contains("misma captura")));
    }

    @Test
    @DisplayName("Fechas invertidas se corrigen en silencio: la pregunta sigue teniendo sentido")
    void swapsInvertedDates() {
        List<Snapshot> history = List.of(
                snapshot("a", Fixtures.daysBefore(10), true, List.of(app("com.a", "A").storage(100 * MB).build()), 40 * GB),
                snapshot("b", Fixtures.daysBefore(1), true, List.of(app("com.a", "A").storage(100 * MB).build()), 30 * GB));

        ComparisonResult result = engine.compare(history, Fixtures.NOW, Fixtures.daysBefore(12));

        assertTrue(result.comparable());
        assertEquals("a", result.from().id());
        assertEquals("b", result.to().id());
    }

    @Test
    @DisplayName("Compara el espacio libre y deduce el ocupado")
    void comparesStorage() {
        List<Snapshot> history = List.of(
                snapshot("a", Fixtures.daysBefore(7), true, List.of(app("com.a", "A").storage(100 * MB).build()), 40 * GB),
                snapshot("b", Fixtures.daysBefore(1), true, List.of(app("com.a", "A").storage(100 * MB).build()), 32 * GB));

        StorageComparison storage = engine.compare(history, Fixtures.daysBefore(7), Fixtures.NOW).storage();

        assertTrue(storage.observable());
        assertEquals(-8 * GB, storage.freeDelta(), "se perdieron 8 GB libres");
        assertEquals(8 * GB, storage.usedDelta(), "que son 8 GB más ocupados");
        assertTrue(storage.changed());
    }

    @Test
    @DisplayName("Si la capacidad total cambió, el ocupado no se deduce")
    void doesNotInferUsedWhenTotalChanged() {
        Snapshot before = snapshot("a", Fixtures.daysBefore(7), true, List.of(), 40 * GB);
        Snapshot after = new Snapshot(
                "1.0",
                "b",
                Fixtures.daysBefore(1),
                new DeviceState("Google", "Pixel 8", "15", 35, null,
                        new StorageInfo(256 * GB, 100L * GB), null, null),
                new Capabilities(true, true, PackageVisibility.FILTERED),
                List.of(),
                List.of());

        StorageComparison storage =
                engine.compare(List.of(before, after), Fixtures.daysBefore(7), Fixtures.NOW).storage();

        assertEquals(60 * GB, storage.freeDelta());
        assertNull(storage.usedDelta(), "con otra capacidad total, el ocupado no se puede deducir");
    }

    @Test
    @DisplayName("Sin medición de almacenamiento, no disponible en lugar de cero")
    void storageNotObservableIsNotZero() {
        Snapshot before = snapshot("a", Fixtures.daysBefore(7), true, List.of(), null);
        Snapshot after = snapshot("b", Fixtures.daysBefore(1), true, List.of(), null);

        StorageComparison storage =
                engine.compare(List.of(before, after), Fixtures.daysBefore(7), Fixtures.NOW).storage();

        assertFalse(storage.observable());
        assertNull(storage.freeDelta());
        assertEquals("no disponible", storage.freeDeltaLabel());
    }

    @Test
    @DisplayName("Detecta altas, bajas, actualizaciones y variaciones de tamaño")
    void comparesApps() {
        List<Snapshot> history = List.of(
                snapshot(
                        "a",
                        Fixtures.daysBefore(7),
                        true,
                        List.of(
                                app("com.queda", "Queda").version("1.0", 100).storage(500 * MB).build(),
                                app("com.sube", "Sube").version("1.0", 100).storage(200 * MB).build(),
                                app("com.se.va", "Se va").version("1.0", 100).storage(300 * MB).build()),
                        40 * GB),
                snapshot(
                        "b",
                        Fixtures.daysBefore(1),
                        true,
                        List.of(
                                app("com.queda", "Queda").version("1.0", 100).storage(500 * MB).build(),
                                app("com.sube", "Sube").version("2.0", 200).storage(900 * MB).build(),
                                app("com.nueva", "Nueva").version("1.0", 100).storage(80 * MB).build()),
                        32 * GB));

        AppComparison apps = engine.compare(history, Fixtures.daysBefore(7), Fixtures.NOW).apps();

        assertEquals(List.of("com.nueva"), apps.installed().stream().map(AppEntry::packageName).toList());
        assertEquals(List.of("com.se.va"), apps.disappeared().stream().map(AppEntry::packageName).toList());
        assertEquals(List.of("com.sube"), apps.updated().stream().map(AppComparison.AppUpdate::packageName).toList());
        assertEquals("1.0 → 2.0", apps.updated().get(0).versionTransition());
        assertEquals(
                List.of("com.sube"),
                apps.grew().stream().map(AppComparison.AppSizeChange::packageName).toList());
        assertTrue(apps.hasChanges());
    }

    @Test
    @DisplayName("Una app que desaparece no se llama desinstalada")
    void disappearedIsNotUninstalled() {
        List<Snapshot> history = List.of(
                snapshot("a", Fixtures.daysBefore(7), true,
                        List.of(app("com.invisible", "Invisible").storage(100 * MB).build()), 40 * GB),
                snapshot("b", Fixtures.daysBefore(1), true, List.of(), 40 * GB));

        ComparisonResult result = engine.compare(history, Fixtures.daysBefore(7), Fixtures.NOW);

        assertEquals(1, result.apps().disappeared().size());
        assertTrue(
                result.limitations().stream().anyMatch(note -> note.contains("sin haber sido desinstalada")),
                "se declara que la visibilidad filtrada puede explicar la desaparición");
    }

    @Test
    @DisplayName("Una variación de tamaño por debajo del umbral no se reporta")
    void ignoresNoiseSizeChanges() {
        List<Snapshot> history = List.of(
                snapshot("a", Fixtures.daysBefore(7), true,
                        List.of(app("com.a", "A").storage(500 * MB).build()), 40 * GB),
                snapshot("b", Fixtures.daysBefore(1), true,
                        List.of(app("com.a", "A").storage(505 * MB).build()), 40 * GB));

        AppComparison apps = engine.compare(history, Fixtures.daysBefore(7), Fixtures.NOW).apps();

        assertTrue(apps.grew().isEmpty(), "5 MB sobre 500 MB es ruido");
    }

    @Test
    @DisplayName("El uso del tramo se suma, no se resta: las ventanas no son acumulados")
    void sumsUsageAcrossRange() {
        // Tres capturas: la inicial aporta su ventana anterior (excluida) y las dos siguientes
        // aportan 30 y 45 minutos.
        List<Snapshot> history = List.of(
                snapshot("a", Fixtures.daysBefore(3), true,
                        List.of(app("com.a", "A").storage(100 * MB).usage(999 * MINUTE).build()), 40 * GB),
                snapshot("b", Fixtures.daysBefore(2), true,
                        List.of(app("com.a", "A").storage(100 * MB).usage(30 * MINUTE).build()), 40 * GB),
                snapshot("c", Fixtures.daysBefore(1), true,
                        List.of(app("com.a", "A").storage(100 * MB).usage(45 * MINUTE).build()), 40 * GB));

        UsageComparison usage = engine.compare(history, Fixtures.daysBefore(3), Fixtures.NOW).usage();

        assertTrue(usage.observable());
        assertEquals(75 * MINUTE, usage.totalMillis(), "30 + 45, sin contar la ventana de la inicial");
        assertEquals(1, usage.perApp().size());
        assertEquals(2, usage.perApp().get(0).windows());
        assertTrue(usage.complete());
    }

    @Test
    @DisplayName("Sin Acceso de uso, el uso es no observable y dice por qué")
    void usageWithoutPermissionIsNotObservable() {
        List<Snapshot> history = List.of(
                snapshot("a", Fixtures.daysBefore(3), false,
                        List.of(app("com.a", "A").withoutUsage().withoutStorage().build()), 40 * GB),
                snapshot("b", Fixtures.daysBefore(1), false,
                        List.of(app("com.a", "A").withoutUsage().withoutStorage().build()), 40 * GB));

        ComparisonResult result = engine.compare(history, Fixtures.daysBefore(3), Fixtures.NOW);

        assertFalse(result.usage().observable());
        assertNull(result.usage().totalMillis(), "no disponible, no cero");
        assertTrue(result.usage().unavailableReason().contains("Acceso de uso"));
        assertTrue(result.limitations().stream().anyMatch(note -> note.contains("sin")));
    }

    @Test
    @DisplayName("Un permiso revocado a mitad de tramo se declara explícitamente")
    void declaresPermissionRevokedMidRange() {
        List<Snapshot> history = List.of(
                snapshot("a", Fixtures.daysBefore(5), true,
                        List.of(app("com.a", "A").storage(100 * MB).usage(30 * MINUTE).build()), 40 * GB),
                snapshot("b", Fixtures.daysBefore(3), true,
                        List.of(app("com.a", "A").storage(100 * MB).usage(30 * MINUTE).build()), 40 * GB),
                snapshot("c", Fixtures.daysBefore(1), false,
                        List.of(app("com.a", "A").withoutStorage().withoutUsage().build()), 40 * GB));

        ComparisonResult result = engine.compare(history, Fixtures.daysBefore(5), Fixtures.NOW);

        assertTrue(
                result.limitations().stream()
                        .anyMatch(note -> note.contains("al principio del tramo y no al final")),
                "la revocación a mitad de tramo se dice: " + result.limitations());
    }

    @Test
    @DisplayName("Un permiso concedido a mitad de tramo también se declara")
    void declaresPermissionGrantedMidRange() {
        List<Snapshot> history = List.of(
                snapshot("a", Fixtures.daysBefore(5), false,
                        List.of(app("com.a", "A").withoutStorage().withoutUsage().build()), 40 * GB),
                snapshot("b", Fixtures.daysBefore(1), true,
                        List.of(app("com.a", "A").storage(100 * MB).usage(30 * MINUTE).build()), 40 * GB));

        ComparisonResult result = engine.compare(history, Fixtures.daysBefore(5), Fixtures.NOW);

        assertTrue(
                result.limitations().stream()
                        .anyMatch(note -> note.contains("se concedió durante el tramo")));
    }

    @Test
    @DisplayName("Un uso parcial se declara parcial, no completo")
    void partialUsageIsDeclaredPartial() {
        List<Snapshot> history = List.of(
                snapshot("a", Fixtures.daysBefore(4), true,
                        List.of(app("com.a", "A").storage(100 * MB).usage(10 * MINUTE).build()), 40 * GB),
                snapshot("b", Fixtures.daysBefore(3), true,
                        List.of(app("com.a", "A").storage(100 * MB).usage(30 * MINUTE).build()), 40 * GB),
                snapshot("c", Fixtures.daysBefore(2), false,
                        List.of(app("com.a", "A").withoutUsage().build()), 40 * GB));

        UsageComparison usage = engine.compare(history, Fixtures.daysBefore(4), Fixtures.NOW).usage();

        assertTrue(usage.observable(), "hay al menos una ventana con datos");
        assertFalse(usage.complete(), "pero no todas las capturas aportaron");
        assertEquals(1, usage.snapshotsCounted());
        assertEquals(2, usage.snapshotsInRange());
    }

    @Test
    @DisplayName("Solo observaciones en los extremos: se avisa de que el medio no se observó")
    void warnsWhenOnlyEndpointsObserved() {
        List<Snapshot> history = List.of(
                snapshot("a", Fixtures.daysBefore(30), true,
                        List.of(app("com.a", "A").storage(100 * MB).build()), 40 * GB),
                snapshot("b", Fixtures.daysBefore(1), true,
                        List.of(app("com.a", "A").storage(100 * MB).build()), 40 * GB));

        ComparisonResult result = engine.compare(history, Fixtures.daysBefore(30), Fixtures.NOW);

        assertTrue(
                result.limitations().stream().anyMatch(note -> note.contains("lo que pasó en medio")));
    }

    @Test
    @DisplayName("Un tramo sin cambios es un resultado válido, no un fallo")
    void unchangedRangeIsAValidAnswer() {
        List<AppEntry> apps = List.of(app("com.a", "A").version("1.0", 100).storage(100 * MB).build());
        List<Snapshot> history = List.of(
                snapshot("a", Fixtures.daysBefore(3), true, apps, 40 * GB),
                snapshot("b", Fixtures.daysBefore(2), true, apps, 40 * GB),
                snapshot("c", Fixtures.daysBefore(1), true, apps, 40 * GB));

        ComparisonResult result = engine.compare(history, Fixtures.daysBefore(3), Fixtures.NOW);

        assertTrue(result.comparable());
        assertFalse(result.apps().hasChanges());
        assertFalse(result.storage().changed());
    }

    @Test
    @DisplayName("La cobertura informa de cuántas capturas hay en el tramo")
    void coverageCountsSnapshots() {
        List<Snapshot> history = new ArrayList<>();
        for (int index = 0; index < 5; index++) {
            history.add(snapshot("s" + index, Fixtures.daysBefore(5 - index), true,
                    List.of(app("com.a", "A").storage(100 * MB).usage(20 * MINUTE).build()), 40 * GB));
        }

        Coverage coverage =
                engine.compare(history, Fixtures.daysBefore(5), Fixtures.NOW).coverage();

        assertEquals(5, coverage.snapshotsInRange());
        assertEquals(5, coverage.usableSnapshots());
        assertTrue(coverage.usageComplete());
        assertTrue(coverage.comparable());
    }

    @Test
    @DisplayName("Los eventos del tramo los calcula el motor canónico, no esta clase")
    void eventsComeFromCanonicalEngine() {
        List<Snapshot> history = List.of(
                snapshot("a", Fixtures.daysBefore(3), true,
                        List.of(app("com.a", "A").version("1.0", 100).storage(500 * MB).build()), 40 * GB),
                snapshot("b", Fixtures.daysBefore(1), true,
                        List.of(
                                app("com.a", "A").version("1.0", 100).storage(500 * MB).build(),
                                app("com.nueva", "Nueva").version("1.0", 100).storage(80 * MB)
                                        .installTime(1).build()),
                        30 * GB));

        ComparisonResult result = engine.compare(history, Fixtures.daysBefore(3), Fixtures.NOW);

        assertFalse(result.events().isEmpty(), "el DiffEngine produjo eventos para el tramo");
        assertTrue(result.hasChanges());
    }
}
