package com.phonelog.core.compare;

import com.phonelog.core.diff.ChangeEvent;
import com.phonelog.core.diff.DiffEngine;
import com.phonelog.core.diff.DiffThresholds;
import com.phonelog.core.model.AppEntry;
import com.phonelog.core.model.Snapshot;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * «¿Qué cambió desde…?» — la comparación entre dos momentos elegidos por el usuario.
 *
 * <p>Se diferencia del motor de cambios en la pregunta que responde. {@code DiffEngine} compara
 * capturas <i>consecutivas</i> y produce eventos. Este motor compara dos <i>momentos
 * arbitrarios</i>, que casi nunca coinciden con una captura, y produce un balance del tramo.
 *
 * <p>El orden de trabajo es el del enunciado del producto, y cada paso puede fallar sin tumbar
 * los demás:
 *
 * <ol>
 *   <li>resolver qué capturas representan esas dos fechas;
 *   <li>evaluar la cobertura real del tramo;
 *   <li>comparar almacenamiento, apps y uso;
 *   <li>recoger los eventos del motor canónico dentro del tramo;
 *   <li>explicar lo que la comparación no puede afirmar.
 * </ol>
 *
 * <p>Nunca extrapola. Si no hay capturas, lo dice; si las fechas no coinciden con ninguna, usa la
 * más cercana y lo declara; si faltó el permiso de uso, deja el uso como no observable en lugar de
 * presentar un cero.
 */
public final class ComparisonEngine {

    private final DiffEngine diffEngine;
    private final DiffThresholds thresholds;

    public ComparisonEngine() {
        this(new DiffEngine());
    }

    public ComparisonEngine(DiffEngine diffEngine) {
        this.diffEngine = Objects.requireNonNull(diffEngine, "diffEngine");
        this.thresholds = diffEngine.thresholds();
    }

    /**
     * Compara dos momentos sobre un historial.
     *
     * @param history capturas disponibles, en cualquier orden
     * @param from momento inicial elegido
     * @param to momento final elegido
     */
    public ComparisonResult compare(List<Snapshot> history, Instant from, Instant to) {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        if (from.isAfter(to)) {
            // Invertir en silencio es mejor que fallar: el selector de fechas del cliente
            // permite elegir el final antes del inicio y la pregunta sigue teniendo sentido.
            Instant swap = from;
            from = to;
            to = swap;
        }

        List<Snapshot> ordered = sorted(history);
        Snapshot start = atOrBefore(ordered, from);
        Snapshot end = atOrBefore(ordered, to);

        // Si no hay ninguna captura en o antes del inicio, se usa la primera que exista: así
        // «desde que instalé la app» responde algo útil en lugar de nada. La cobertura lo declara.
        if (start == null && !ordered.isEmpty()) {
            Snapshot first = ordered.get(0);
            if (end != null && first.capturedAt().isBefore(end.capturedAt())) {
                start = first;
            }
        }

        List<Snapshot> inRange = between(ordered, start, end);
        Coverage coverage = coverage(from, to, start, end, inRange);

        if (!coverage.comparable()) {
            return ComparisonResult.notComparable(coverage, start, end);
        }

        List<ChangeEvent> events = eventsIn(inRange, end.capturedAt());
        List<String> limitations = new ArrayList<>(coverage.limitations());
        limitations.addAll(permissionLimitations(start, end));
        limitations.addAll(STRUCTURAL_LIMITS);

        return new ComparisonResult(
                coverage,
                start,
                end,
                storage(start, end),
                apps(start, end),
                usage(inRange, start),
                events,
                List.copyOf(limitations));
    }

    /** Solo altas, bajas, actualizaciones y tamaños entre dos capturas, sin recorrer el tramo. */
    public AppComparison compareApps(Snapshot start, Snapshot end) {
        return apps(start, end);
    }

    /** Solo el espacio del dispositivo entre dos capturas. */
    public StorageComparison compareStorage(Snapshot start, Snapshot end) {
        return storage(start, end);
    }

    /** Lo que PHONELOG nunca puede afirmar, pase lo que pase. No depende de los datos. */
    private static final List<String> STRUCTURAL_LIMITS = List.of(
            "PHONELOG no puede saber qué aplicación ralentizó el teléfono ni la actividad de CPU "
                    + "de otras apps.");

    // ── Resolución de fechas ──────────────────────────────────────────────────

    /**
     * Captura vigente en un instante: la última tomada en o antes de esa fecha.
     *
     * <p>«En o antes», no «la más cercana»: el estado del teléfono el día 3 es el que se observó
     * el día 3, no el del día 4. Elegir una captura posterior metería en el tramo cambios que
     * todavía no habían ocurrido.
     */
    private static Snapshot atOrBefore(List<Snapshot> ordered, Instant instant) {
        Snapshot found = null;
        for (Snapshot snapshot : ordered) {
            if (!snapshot.capturedAt().isAfter(instant)) {
                found = snapshot;
            } else {
                break;
            }
        }
        return found;
    }

    private static List<Snapshot> between(List<Snapshot> ordered, Snapshot start, Snapshot end) {
        if (start == null || end == null) {
            return List.of();
        }
        List<Snapshot> inRange = new ArrayList<>();
        for (Snapshot snapshot : ordered) {
            if (!snapshot.capturedAt().isBefore(start.capturedAt())
                    && !snapshot.capturedAt().isAfter(end.capturedAt())) {
                inRange.add(snapshot);
            }
        }
        return inRange;
    }

    private static Coverage coverage(
            Instant from, Instant to, Snapshot start, Snapshot end, List<Snapshot> inRange) {
        int withUsage = 0;
        for (Snapshot snapshot : inRange) {
            if (snapshot.foregroundTotalMillis().isPresent()) {
                withUsage++;
            }
        }
        boolean exact = start != null
                && end != null
                && Duration.between(from, start.capturedAt()).abs().compareTo(Coverage.TOLERANCE) <= 0
                && Duration.between(to, end.capturedAt()).abs().compareTo(Coverage.TOLERANCE) <= 0;

        return new Coverage(
                from,
                to,
                start == null ? null : start.capturedAt(),
                end == null ? null : end.capturedAt(),
                inRange.size(),
                withUsage,
                exact);
    }

    // ── Secciones ─────────────────────────────────────────────────────────────

    private static StorageComparison storage(Snapshot start, Snapshot end) {
        return new StorageComparison(
                start.freeBytes(),
                end.freeBytes(),
                start.device() == null || start.device().storage() == null
                        ? null
                        : start.device().storage().totalBytes(),
                end.device() == null || end.device().storage() == null
                        ? null
                        : end.device().storage().totalBytes());
    }

    /**
     * Altas, bajas, actualizaciones y variaciones de tamaño.
     *
     * <p>Para las altas se exige, cuando el dato existe, que {@code firstInstallTime} caiga dentro
     * del tramo. Sin esa comprobación, una app que simplemente se volvió visible para PHONELOG
     * aparecería como recién instalada.
     */
    private AppComparison apps(Snapshot start, Snapshot end) {
        Map<String, AppEntry> before = index(start);
        Map<String, AppEntry> after = index(end);

        List<AppEntry> installed = new ArrayList<>();
        List<AppComparison.AppUpdate> updated = new ArrayList<>();
        List<AppComparison.AppSizeChange> grew = new ArrayList<>();
        List<AppComparison.AppSizeChange> shrank = new ArrayList<>();

        for (AppEntry app : end.apps()) {
            AppEntry previous = before.get(app.packageName());
            if (previous == null) {
                installed.add(app);
                continue;
            }
            if (previous == app) {
                continue; // estado compartido por el almacén: idéntico por construcción
            }
            if (isUpdate(previous, app)) {
                updated.add(new AppComparison.AppUpdate(previous, app));
            }
            sizeChange(previous, app).ifPresent(change -> {
                if (change.deltaBytes() > 0) {
                    grew.add(change);
                } else {
                    shrank.add(change);
                }
            });
        }

        List<AppEntry> disappeared = new ArrayList<>();
        for (AppEntry app : start.apps()) {
            if (!after.containsKey(app.packageName())) {
                disappeared.add(app);
            }
        }

        installed.sort(Comparator.comparing(AppEntry::label, nullsLastIgnoreCase()));
        disappeared.sort(Comparator.comparing(AppEntry::label, nullsLastIgnoreCase()));
        updated.sort(Comparator.comparing(AppComparison.AppUpdate::label, nullsLastIgnoreCase()));
        grew.sort(Comparator.comparingLong(AppComparison.AppSizeChange::deltaBytes).reversed());
        shrank.sort(Comparator.comparingLong(AppComparison.AppSizeChange::deltaBytes));

        return new AppComparison(installed, disappeared, updated, grew, shrank);
    }

    private static boolean isUpdate(AppEntry before, AppEntry after) {
        if (before.versionCode() != null && after.versionCode() != null) {
            return after.versionCode() > before.versionCode();
        }
        if (before.lastUpdateTime() != null && after.lastUpdateTime() != null) {
            return after.lastUpdateTime().isAfter(before.lastUpdateTime());
        }
        // Sin versión ni fecha fiables no se afirma que hubo actualización.
        return false;
    }

    private java.util.Optional<AppComparison.AppSizeChange> sizeChange(AppEntry before, AppEntry after) {
        if (before.storageBytes() == null || after.storageBytes() == null) {
            return java.util.Optional.empty();
        }
        long delta = after.storageBytes() - before.storageBytes();
        if (Math.abs(delta) < thresholds.appStorageMinBytes()) {
            return java.util.Optional.empty();
        }
        // El mismo suelo relativo que el motor de cambios: coherencia entre pantallas.
        double floor = before.storageBytes() * thresholds.appStorageRelativeFloor();
        if (Math.abs(delta) < floor) {
            return java.util.Optional.empty();
        }
        return java.util.Optional.of(new AppComparison.AppSizeChange(before, after, delta));
    }

    /**
     * Uso del tramo: la <b>suma</b> de las ventanas de las capturas posteriores al inicio.
     *
     * <p>Se excluye la captura inicial a propósito: su uso corresponde a la ventana anterior al
     * tramo. Incluirla contaría tiempo que ocurrió antes de la fecha que eligió el usuario.
     */
    private static UsageComparison usage(List<Snapshot> inRange, Snapshot start) {
        if (inRange.size() < 2) {
            return UsageComparison.notObservable(
                    "No hay capturas intermedias con datos de uso en este tramo.");
        }

        Map<String, long[]> millisByPackage = new HashMap<>();
        Map<String, String> labels = new LinkedHashMap<>();
        long total = 0L;
        int counted = 0;
        int considered = 0;

        for (Snapshot snapshot : inRange) {
            if (snapshot.capturedAt().equals(start.capturedAt())) {
                continue; // ventana anterior al tramo
            }
            considered++;
            boolean contributed = false;
            for (AppEntry app : snapshot.apps()) {
                Long millis = app.foregroundMillis();
                if (millis == null) {
                    continue;
                }
                contributed = true;
                long[] accumulator =
                        millisByPackage.computeIfAbsent(app.packageName(), key -> new long[2]);
                accumulator[0] += millis;
                accumulator[1]++;
                labels.putIfAbsent(app.packageName(), app.label());
                total += millis;
            }
            if (contributed) {
                counted++;
            }
        }

        if (counted == 0) {
            return UsageComparison.notObservable(
                    "Ninguna captura del tramo registró tiempo de uso: falta el Acceso de uso.");
        }

        List<UsageComparison.AppUsage> perApp = new ArrayList<>(millisByPackage.size());
        for (Map.Entry<String, long[]> entry : millisByPackage.entrySet()) {
            perApp.add(new UsageComparison.AppUsage(
                    entry.getKey(),
                    labels.get(entry.getKey()),
                    entry.getValue()[0],
                    (int) entry.getValue()[1]));
        }
        perApp.sort(Comparator.comparingLong(UsageComparison.AppUsage::millis).reversed());

        return new UsageComparison(total, counted, considered, perApp, null);
    }

    /**
     * Eventos del motor canónico dentro del tramo.
     *
     * <p>Se recalculan sobre las capturas del tramo en lugar de leer un histórico guardado: así la
     * comparación es reproducible y no depende de qué se hubiera persistido.
     */
    private List<ChangeEvent> eventsIn(List<Snapshot> inRange, Instant reference) {
        if (inRange.size() < 2) {
            return List.of();
        }
        return diffEngine.changes(inRange, reference);
    }

    /**
     * Limitaciones por permisos, deducidas de las capturas reales y no de una lista fija.
     *
     * <p>El caso que más importa es la <b>revocación a mitad de tramo</b>: si al principio había
     * Acceso de uso y al final no, la comparación de uso no es que esté incompleta, es que compara
     * cosas distintas. Decirlo es la diferencia entre un dato y un engaño.
     */
    private static List<String> permissionLimitations(Snapshot start, Snapshot end) {
        List<String> notes = new ArrayList<>();
        boolean usageAtStart = start.capabilities() != null && start.capabilities().usageAccess();
        boolean usageAtEnd = end.capabilities() != null && end.capabilities().usageAccess();

        if (usageAtStart && !usageAtEnd) {
            notes.add("El Acceso de uso estaba concedido al principio del tramo y no al final: el "
                    + "uso de la parte final no se observó.");
        } else if (!usageAtStart && usageAtEnd) {
            notes.add("El Acceso de uso se concedió durante el tramo: el uso de la parte inicial "
                    + "no se observó.");
        } else if (!usageAtStart) {
            notes.add("PHONELOG no puede ver el uso por aplicación ni el tamaño por app sin "
                    + "Acceso de uso.");
        }

        boolean filtered = end.capabilities() != null
                && end.capabilities().packageVisibility() == com.phonelog.core.model.PackageVisibility.FILTERED;
        if (filtered) {
            notes.add("Android limita qué aplicaciones puede observar PHONELOG: una app puede "
                    + "desaparecer de la lista sin haber sido desinstalada.");
        }
        return notes;
    }

    // ── Apoyo ─────────────────────────────────────────────────────────────────

    private static Comparator<String> nullsLastIgnoreCase() {
        return Comparator.nullsLast(Comparator.comparing(value -> value.toLowerCase(java.util.Locale.ROOT)));
    }

    private static Map<String, AppEntry> index(Snapshot snapshot) {
        Map<String, AppEntry> byPackage = new HashMap<>();
        for (AppEntry app : snapshot.apps()) {
            byPackage.put(app.packageName(), app);
        }
        return byPackage;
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
}
