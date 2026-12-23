package com.phonelog.core.diff;

import com.phonelog.core.model.AppEntry;
import com.phonelog.core.model.Confidence;
import com.phonelog.core.model.Snapshot;
import com.phonelog.core.stats.Stats;
import com.phonelog.core.text.Format;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import com.phonelog.core.util.Streams;

/**
 * Motor canónico de cambios.
 *
 * <p>Compara capturas y produce los cambios observables. **Es la única implementación de las
 * reglas de diff del proyecto**: el cliente no las reimplementa, solo presenta el resultado
 * (regla 3 de arquitectura). El workbench usa este mismo motor para re-simular históricos.
 *
 * <p>Tres ideas gobiernan el diseño:
 *
 * <ol>
 *   <li><b>Un cambio no se inventa, se observa.</b> Cada evento declara su fuente y su confianza;
 *       lo que no se puede observar no aparece.
 *   <li><b>Un cambio agregado tiene ventana.</b> El almacenamiento por app se mide entre dos
 *       capturas, no en un instante: el evento lleva esa ventana para que nadie lo lea como un
 *       suceso puntual.
 *   <li><b>La bandeja temporal es del presente, no de la captura.</b> "Hoy" es el hoy del usuario
 *       que mira el historial, por eso las bandejas se calculan contra una referencia explícita.
 * </ol>
 */
public final class DiffEngine {

    private final DiffThresholds thresholds;
    private final ZoneId zone;

    public DiffEngine() {
        this(DiffThresholds.defaults(), ZoneId.systemDefault());
    }

    public DiffEngine(DiffThresholds thresholds) {
        this(thresholds, ZoneId.systemDefault());
    }

    public DiffEngine(DiffThresholds thresholds, ZoneId zone) {
        this.thresholds = Objects.requireNonNull(thresholds, "thresholds");
        this.zone = Objects.requireNonNull(zone, "zone");
    }

    public DiffThresholds thresholds() {
        return thresholds;
    }

    /**
     * Cambios observados entre dos capturas consecutivas (todas las reglas salvo las de uso, que
     * necesitan línea base: ver {@link #usageChanges(List, Instant)}).
     */
    public List<ChangeEvent> compare(Snapshot before, Snapshot after, Instant reference) {
        Objects.requireNonNull(before, "before");
        Objects.requireNonNull(after, "after");
        Objects.requireNonNull(reference, "reference");

        return compareIndexed(before, index(before), after, index(after), reference);
    }

    /** El mismo cálculo que {@link #compare}, con los índices ya construidos por quien llama. */
    private List<ChangeEvent> compareIndexed(
            Snapshot before,
            Map<String, AppEntry> beforeApps,
            Snapshot after,
            Map<String, AppEntry> afterApps,
            Instant reference) {
        List<ChangeEvent> events = new ArrayList<>();
        permissionChange(before, after, reference).ifPresent(events::add);
        deviceStorageChange(before, after, reference).ifPresent(events::add);

        for (AppEntry app : after.apps()) {
            AppEntry previous = beforeApps.get(app.packageName());
            if (previous == null) {
                installed(app, before, after, reference).ifPresent(events::add);
                continue;
            }
            if (previous == app) {
                // El almacén comparte el objeto cuando el estado no cambió: no hay nada que mirar.
                continue;
            }
            updated(previous, app, before, after, reference).ifPresent(events::add);
            storageChanged(previous, app, before, after, reference).ifPresent(events::add);
        }

        for (AppEntry app : before.apps()) {
            if (!afterApps.containsKey(app.packageName())) {
                events.add(removed(app, after, reference));
            }
        }

        return orderByRecency(events);
    }

    /** Igual que {@link #compare(Snapshot, Snapshot, Instant)} con la referencia por defecto. */
    public List<ChangeEvent> compare(Snapshot before, Snapshot after) {
        return compare(before, after, after.capturedAt());
    }

    /**
     * Historial completo: pares consecutivos más las anomalías de uso que solo se pueden juzgar
     * contra una línea base.
     */
    public List<ChangeEvent> changes(List<Snapshot> history, Instant reference) {
        List<Snapshot> ordered = sortByCapture(history);
        List<ChangeEvent> events = new ArrayList<>();
        Map<String, AppEntry> beforeApps = ordered.isEmpty() ? Map.of() : index(ordered.get(0));
        for (int index = 1; index < ordered.size(); index++) {
            Map<String, AppEntry> afterApps = index(ordered.get(index));
            events.addAll(compareIndexed(
                    ordered.get(index - 1), beforeApps, ordered.get(index), afterApps, reference));
            beforeApps = afterApps;
        }
        events.addAll(usageChanges(ordered, reference));
        return orderByRecency(events);
    }

    /** Historial completo con la referencia por defecto. */
    public List<ChangeEvent> changes(List<Snapshot> history) {
        return changes(history, Instant.now());
    }

    /**
     * Anomalías de uso por aplicación frente a la línea base de los días anteriores.
     *
     * <p>La línea base son las {@link DiffThresholds#usageBaselineDays()} capturas previas; hacen
     * falta al menos {@link DiffThresholds#usageMinSamples()} medidas para hablar de "habitual".
     * La desviación se mide contra el máximo (o la mitad del mínimo) de la base, que es lo que
     * separa "un día algo más alto" de "un día que no se parece al resto".
     */
    public List<ChangeEvent> usageChanges(List<Snapshot> history, Instant reference) {
        List<Snapshot> ordered = sortByCapture(history);
        List<ChangeEvent> events = new ArrayList<>();

        // Solo se conserva el uso de la ventana de referencia, no el de todo el historial.
        Deque<Map<String, Long>> window = new ArrayDeque<>();
        for (int index = 0; index < ordered.size(); index++) {
            events.addAll(usageChangesOf(ordered.get(index), window, reference));
            window.addLast(usageByPackage(ordered.get(index)));
            if (window.size() > thresholds.usageBaselineDays()) {
                window.removeFirst();
            }
        }

        return orderByRecency(events);
    }

    /** Cuántas capturas necesita {@link #latestChanges}: la nueva y su línea base de uso. */
    public int latestWindow() {
        return Math.max(1, thresholds.usageBaselineDays()) + 1;
    }

    /**
     * Los cambios que aporta <b>la última captura</b>, y solo ella.
     *
     * <p>Es lo que debe ejecutarse al capturar. {@link #changes} recorre el historial entero y
     * vuelve a producir eventos que ya están guardados; su coste crece con cada captura. Aquí
     * basta con las {@link #latestWindow()} capturas más recientes, y los identificadores son los
     * mismos que daría el recorrido completo.
     */
    public List<ChangeEvent> latestChanges(List<Snapshot> recent, Instant reference) {
        Objects.requireNonNull(reference, "reference");
        List<Snapshot> ordered = sortByCapture(recent);
        if (ordered.size() < 2) {
            return List.of();
        }
        int last = ordered.size() - 1;
        Snapshot current = ordered.get(last);
        List<ChangeEvent> events =
                new ArrayList<>(compare(ordered.get(last - 1), current, reference));

        Deque<Map<String, Long>> window = new ArrayDeque<>();
        for (int index = Math.max(0, last - thresholds.usageBaselineDays()); index < last; index++) {
            window.addLast(usageByPackage(ordered.get(index)));
        }
        events.addAll(usageChangesOf(current, window, reference));
        return orderByRecency(events);
    }

    private List<ChangeEvent> usageChangesOf(
            Snapshot current, Collection<Map<String, Long>> baseline, Instant reference) {
        if (baseline.size() < thresholds.usageMinSamples()
                || current.capabilities() == null
                || !current.capabilities().usageAccess()) {
            return List.of();
        }
        List<ChangeEvent> events = new ArrayList<>();
        for (AppEntry app : current.apps()) {
            Long usage = app.foregroundMillis();
            if (usage == null || usage < thresholds.usageMinMillis()) {
                continue;
            }
            usageAnomaly(app, usage, baseline, current, reference).ifPresent(events::add);
        }
        return events;
    }

    private static Map<String, Long> usageByPackage(Snapshot snapshot) {
        Map<String, Long> usage = new HashMap<>();
        for (AppEntry app : snapshot.apps()) {
            if (app.foregroundMillis() != null) {
                usage.put(app.packageName(), app.foregroundMillis());
            }
        }
        return usage;
    }

    // ── Reglas ────────────────────────────────────────────────────────────────

    private Optional<ChangeEvent> permissionChange(Snapshot before, Snapshot after, Instant reference) {
        boolean hadAccess = before.capabilities().usageAccess();
        boolean hasAccess = after.capabilities().usageAccess();
        if (hadAccess == hasAccess) {
            return Optional.empty();
        }
        return Optional.of(ChangeEvent.builder(ChangeKind.USAGE_PERMISSION_CHANGED, after.capturedAt(),
                        bucket(after.capturedAt(), reference))
                .id(eventId(after, ChangeKind.USAGE_PERMISSION_CHANGED, null))
                .title(hasAccess ? "Concediste Acceso de uso" : "Retiraste Acceso de uso")
                .delta(hasAccess ? "" : "sin permiso")
                .magnitude(1)
                .sub(hasAccess
                        ? "Desde este momento el historial incluye uso por aplicación"
                        : "Desde este momento PHONELOG deja de ver el uso por aplicación")
                .note(hasAccess
                        ? "Antes de esta fecha no existe historial de uso."
                        : "El historial anterior se conserva; deja de ampliarse.")
                .confidence(Confidence.ALTA)
                .source("AppOpsManager")
                .meta(List.of(
                        new MetaEntry("ORIGEN", "AppOpsManager"),
                        new MetaEntry("OBSERVADO", Format.observedAt(after.capturedAt(), zone, true)),
                        new MetaEntry("CONFIANZA", Confidence.ALTA.label())))
                .build());
    }

    private Optional<ChangeEvent> deviceStorageChange(Snapshot before, Snapshot after, Instant reference) {
        Long previous = before.freeBytes();
        Long current = after.freeBytes();
        if (previous == null || current == null) {
            return Optional.empty();
        }
        long delta = current - previous;
        if (Math.abs(delta) < thresholds.deviceStorageMinBytes()) {
            return Optional.empty();
        }
        ObservationWindow window = new ObservationWindow(before.capturedAt(), after.capturedAt());
        long magnitudeAbs = Math.abs(delta);
        int magnitude = magnitudeAbs >= thresholds.deviceStorageMagnitude3Bytes() ? 3
                : magnitudeAbs >= thresholds.deviceStorageMagnitude2Bytes() ? 2
                : 1;
        return Optional.of(ChangeEvent.builder(ChangeKind.DEVICE_STORAGE_CHANGED, after.capturedAt(),
                        bucket(after.capturedAt(), reference))
                .id(eventId(after, ChangeKind.DEVICE_STORAGE_CHANGED, null))
                .title(delta < 0 ? "El almacenamiento libre bajó" : "El almacenamiento libre subió")
                .delta(Format.bytesDelta(delta))
                .magnitude(magnitude)
                .sub(Format.bytes(previous) + " → " + Format.bytes(current) + " libres")
                .note("El total libre del dispositivo es directamente observable en cualquier "
                        + "versión de Android; no depende de permisos.")
                .confidence(Confidence.ALTA)
                .source("StatFs")
                .meta(List.of(
                        new MetaEntry("ORIGEN", "StatFs"),
                        new MetaEntry("ENTRE", windowLabel(window)),
                        new MetaEntry("CONFIANZA", Confidence.ALTA.label())))
                .window(window)
                .build());
    }

    private Optional<ChangeEvent> installed(
            AppEntry app, Snapshot before, Snapshot after, Instant reference) {
        if (app.firstInstallTime() != null && app.firstInstallTime().isBefore(before.capturedAt())) {
            // Android dice que ya estaba instalada entonces: no es nueva, ahora se deja ver.
            return Optional.empty();
        }
        Instant at = observedAt(app.firstInstallTime(), before, after);
        return Optional.of(ChangeEvent.builder(ChangeKind.APP_INSTALLED, at, bucket(at, reference))
                .id(eventId(after, ChangeKind.APP_INSTALLED, app.packageName()))
                .title("Se instaló " + app.label())
                .delta("nueva")
                .magnitude(2)
                .sub("Detectada como nueva respecto al snapshot anterior")
                .note("firstInstallTime lo proporciona Android directamente. Sin permiso de uso, "
                        + "su almacenamiento y su uso llegan como no disponibles.")
                .confidence(Confidence.ALTA)
                .source("PackageManager")
                .meta(List.of(
                        new MetaEntry("ORIGEN", "Package metadata"),
                        new MetaEntry("PAQUETE", app.packageName()),
                        new MetaEntry(
                                "FECHA CONOCIDA",
                                app.firstInstallTime() == null
                                        ? "no declarada por el sistema"
                                        : Format.observedAt(app.firstInstallTime(), zone, true)),
                        new MetaEntry("CONFIANZA", Confidence.ALTA.label())))
                .packageName(app.packageName())
                .build());
    }

    private ChangeEvent removed(AppEntry app, Snapshot after, Instant reference) {
        return ChangeEvent.builder(ChangeKind.APP_REMOVED, after.capturedAt(), bucket(after.capturedAt(), reference))
                .id(eventId(after, ChangeKind.APP_REMOVED, app.packageName()))
                .title("Una app observada ya no aparece")
                .delta(after.apps().size() + " apps")
                .magnitude(1)
                .sub("Puede tratarse de una pérdida temporal de visibilidad")
                .note("Package Visibility puede ocultar una app sin que haya sido desinstalada. "
                        + "PHONELOG lo registra como observación, no como certeza.")
                .confidence(Confidence.BAJA)
                .source("Package diff")
                .meta(List.of(
                        new MetaEntry("ORIGEN", "Package diff"),
                        new MetaEntry("PAQUETE", app.packageName()),
                        new MetaEntry("OBSERVADO", Format.observedAt(after.capturedAt(), zone, true)),
                        new MetaEntry("CONFIANZA", Confidence.BAJA.label())))
                .packageName(app.packageName())
                .build();
    }

    private Optional<ChangeEvent> updated(
            AppEntry previous, AppEntry current, Snapshot before, Snapshot after, Instant reference) {
        boolean codeChanged =
                previous.versionCode() != null
                        && current.versionCode() != null
                        && !previous.versionCode().equals(current.versionCode());
        boolean nameChanged =
                previous.versionName() != null
                        && current.versionName() != null
                        && !previous.versionName().equals(current.versionName());
        if (!codeChanged && !nameChanged) {
            return Optional.empty();
        }
        Instant at = observedAt(current.lastUpdateTime(), before, after);
        String from = previous.versionName() == null ? "desconocida" : previous.versionName();
        String to = current.versionName() == null ? "desconocida" : current.versionName();
        return Optional.of(ChangeEvent.builder(ChangeKind.APP_UPDATED, at, bucket(at, reference))
                .id(eventId(after, ChangeKind.APP_UPDATED, current.packageName()))
                .title(current.label() + " se actualizó")
                .delta(current.versionName() == null ? "" : current.versionName())
                .magnitude(1)
                .sub("Versión " + from + " → " + to)
                .note("lastUpdateTime es un dato del sistema, no una estimación.")
                .confidence(Confidence.ALTA)
                .source("PackageManager")
                .meta(List.of(
                        new MetaEntry("ORIGEN", "Package metadata"),
                        new MetaEntry(
                                "FECHA CONOCIDA",
                                current.lastUpdateTime() == null
                                        ? "no declarada por el sistema"
                                        : Format.observedAt(current.lastUpdateTime(), zone, true)),
                        new MetaEntry("CONFIANZA", Confidence.ALTA.label())))
                .packageName(current.packageName())
                .build());
    }

    private Optional<ChangeEvent> storageChanged(
            AppEntry previous, AppEntry current, Snapshot before, Snapshot after, Instant reference) {
        Long wasBytes = previous.storageBytes();
        Long isBytes = current.storageBytes();
        if (wasBytes == null || isBytes == null) {
            return Optional.empty();
        }
        long delta = isBytes - wasBytes;
        long magnitudeAbs = Math.abs(delta);
        boolean relevant = magnitudeAbs >= thresholds.appStorageMinBytes()
                && (magnitudeAbs >= thresholds.appStorageMagnitude3Bytes()
                        || magnitudeAbs >= Math.abs(wasBytes) * thresholds.appStorageRelativeFloor());
        if (!relevant) {
            return Optional.empty();
        }
        int magnitude = magnitudeAbs >= thresholds.appStorageMagnitude3Bytes() ? 3
                : magnitudeAbs >= thresholds.appStorageMagnitude2Bytes() ? 2
                : 1;
        ObservationWindow window = new ObservationWindow(before.capturedAt(), after.capturedAt());
        return Optional.of(ChangeEvent.builder(ChangeKind.APP_STORAGE_CHANGED, after.capturedAt(),
                        bucket(after.capturedAt(), reference))
                .id(eventId(after, ChangeKind.APP_STORAGE_CHANGED, current.packageName()))
                .title(current.label() + (delta > 0 ? " ocupa más espacio" : " ocupa menos espacio"))
                .delta(Format.bytesDelta(delta))
                .magnitude(magnitude)
                .sub(Format.bytes(wasBytes) + " → " + Format.bytes(isBytes))
                .note("El almacenamiento por aplicación es un agregado por intervalos: no hay un "
                        + "instante exacto para la variación.")
                .confidence(Confidence.MEDIA)
                .source("StorageStatsManager")
                .meta(List.of(
                        new MetaEntry("ORIGEN", "StorageStatsManager"),
                        new MetaEntry("ENTRE", windowLabel(window)),
                        new MetaEntry("CONFIANZA", Confidence.MEDIA.label())))
                .packageName(current.packageName())
                .window(window)
                .build());
    }

    private Optional<ChangeEvent> usageAnomaly(
            AppEntry app, long usage, Collection<Map<String, Long>> baseline, Snapshot current, Instant reference) {
        List<Long> samples = baseline.stream()
                .map(usageByPackage -> usageByPackage.get(app.packageName()))
                .filter(Objects::nonNull)
                .collect(Streams.toList());
        if (samples.size() < thresholds.usageMinSamples()) {
            return Optional.empty();
        }
        long highest = samples.stream().mapToLong(Long::longValue).max().orElseThrow();
        long lowest = samples.stream().mapToLong(Long::longValue).min().orElseThrow();
        double ratio = thresholds.usageAnomalyRatio();
        boolean above = usage > highest * (1 + ratio);
        boolean below = usage < lowest * (1 - ratio);
        if (!above && !below) {
            return Optional.empty();
        }
        double deviation = Stats.percentChange(usage, highest);
        double weight = Math.abs(deviation);
        int magnitude = weight >= thresholds.usageMagnitude3Ratio() ? 3
                : weight >= thresholds.usageMagnitude2Ratio() ? 2
                : 1;
        return Optional.of(ChangeEvent.builder(ChangeKind.APP_USAGE_CHANGED, current.capturedAt(),
                        bucket(current.capturedAt(), reference))
                .id(eventId(current, ChangeKind.APP_USAGE_CHANGED, app.packageName()))
                .title(app.label() + (above
                        ? " se usó bastante más de lo habitual"
                        : " se usó menos de lo habitual"))
                .delta(Format.percentDelta(deviation))
                .magnitude(magnitude)
                .sub("Uso diario habitual " + Format.rangeMinutes(lowest, highest) + " \u00B7 última captura "
                        + Format.duration(usage))
                .note("El uso se agrega por intervalos; Android no expone el minuto exacto de cada sesión.")
                .confidence(Confidence.MEDIA)
                .source("UsageStatsManager")
                .meta(List.of(
                        new MetaEntry("ORIGEN", "UsageStatsManager"),
                        new MetaEntry("OBSERVADO", Format.observedAt(current.capturedAt(), zone, true)),
                        new MetaEntry("BASELINE", samples.size() + " días \u00B7 mediana "
                                + Stats.medianMinutes(samples) + " min"),
                        new MetaEntry("CONFIANZA", Confidence.MEDIA.label())))
                .packageName(app.packageName())
                .build());
    }

    // ── Apoyo ─────────────────────────────────────────────────────────────────

    /** Instante del sistema si cae dentro de la ventana observada; si no, la captura. */
    private Instant observedAt(Instant candidate, Snapshot before, Snapshot after) {
        if (candidate != null
                && candidate.isAfter(before.capturedAt())
                && !candidate.isAfter(after.capturedAt())) {
            return candidate;
        }
        return after.capturedAt();
    }

    private TimeBucket bucket(Instant at, Instant reference) {
        return Buckets.of(at, reference, zone);
    }

    /**
     * Identificador estable y reproducible: el mismo par de capturas produce siempre el mismo id,
     * de modo que ingerir dos veces el mismo bundle no duplica eventos.
     */
    private String eventId(Snapshot after, ChangeKind kind, String packageName) {
        String suffix = packageName == null ? "" : "_" + packageName.replace('.', '-');
        return "ev_" + after.id() + "_" + kind.name().toLowerCase() + suffix;
    }

    private String windowLabel(ObservationWindow window) {
        return Format.observedAt(window.from(), zone, true)
                + " → "
                + Format.observedAt(window.to(), zone, true);
    }

    private Map<String, AppEntry> index(Snapshot snapshot) {
        Map<String, AppEntry> byPackage = new LinkedHashMap<>();
        for (AppEntry app : snapshot.apps()) {
            byPackage.put(app.packageName(), app);
        }
        return byPackage;
    }

    private List<Snapshot> sortByCapture(List<Snapshot> history) {
        return history.stream()
                .sorted(Comparator.comparing(Snapshot::capturedAt))
                .collect(Streams.toList());
    }

    private List<ChangeEvent> orderByRecency(List<ChangeEvent> events) {
        return events.stream()
                .sorted(Comparator.comparing(ChangeEvent::at).reversed())
                .collect(Streams.toList());
    }
}
