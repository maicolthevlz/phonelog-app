package com.phonelog.core.expansion;

import com.phonelog.core.diff.ChangeEvent;
import com.phonelog.core.diff.ChangeKind;
import com.phonelog.core.model.Snapshot;
import com.phonelog.core.text.Format;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import com.phonelog.core.util.Streams;

/**
 * Decide si merece la pena interrumpir a alguien. Casi siempre la respuesta es no.
 *
 * <p>Como mucho un aviso por captura, separado del anterior, nunca de noche y nunca dos veces por
 * el mismo motivo en dos semanas. Lo que no se avisa no se pierde: sigue en el historial.
 */
public final class AlertPolicy {

    public enum Topic { SECURITY, STORAGE, CHANGES }

    /** @param key identifica el motivo, para no repetirlo */
    public record Alert(Topic topic, String key, String title, String text) {}

    public record Settings(boolean security, boolean storage, boolean changes, int minHours) {
        boolean allows(Topic topic) {
            return switch (topic) {
                case SECURITY -> security;
                case STORAGE -> storage;
                case CHANGES -> changes;
            };
        }
    }

    static final Duration REPEAT_AFTER = Duration.ofDays(14);
    private static final int QUIET_FROM = 22;
    private static final int QUIET_TO = 8;
    private static final double LOW_FREE_RATIO = 0.05;
    private static final long BIG_GROWTH = 1024L * 1024 * 1024;

    /** @param sent cuándo se avisó por última vez de cada motivo */
    public Optional<Alert> choose(
            List<Alert> candidates, Settings settings, Map<String, Instant> sent, Instant now, ZoneId zone) {
        int hour = now.atZone(zone).getHour();
        if (hour >= QUIET_FROM || hour < QUIET_TO) {
            return Optional.empty();
        }
        Instant last = sent.values().stream().max(Comparator.naturalOrder()).orElse(null);
        if (last != null && last.plus(Duration.ofHours(Math.max(1, settings.minHours()))).isAfter(now)) {
            return Optional.empty();
        }
        return candidates.stream()
                .filter(alert -> settings.allows(alert.topic()))
                .filter(alert -> {
                    Instant before = sent.get(alert.key());
                    return before == null || !before.plus(REPEAT_AFTER).isAfter(now);
                })
                .min(Comparator.comparing(Alert::topic));
    }

    /**
     * Lo que la última captura tiene de destacable en espacio y aplicaciones.
     *
     * @param previous la captura anterior, o {@code null}
     */
    public List<Alert> fromCapture(Snapshot previous, Snapshot current, List<ChangeEvent> changes) {
        List<Alert> alerts = new ArrayList<>();
        Double before = freeRatio(previous);
        Double after = freeRatio(current);
        // Solo al cruzar el umbral: quien vive con el teléfono lleno ya lo sabe.
        if (after != null && after < LOW_FREE_RATIO && (before == null || before >= LOW_FREE_RATIO)) {
            alerts.add(new Alert(Topic.STORAGE, "storage-low", "Queda poco espacio libre",
                    "Quedan " + Format.bytes(current.freeBytes()) + ". Mira qué ha crecido."));
        }
        changes.stream()
                .filter(event -> event.kind() == ChangeKind.APP_STORAGE_CHANGED && event.packageName() != null)
                .map(event -> growth(previous, current, event.packageName()))
                .filter(grown -> grown != null && grown.bytes() >= BIG_GROWTH)
                .max(Comparator.comparingLong(Grown::bytes))
                .ifPresent(grown -> alerts.add(new Alert(Topic.STORAGE, "storage-app-" + grown.packageName(),
                        grown.label() + " ha crecido " + Format.bytes(grown.bytes()),
                        "Es lo que cambió desde la captura anterior. Puede ser contenido que descargaste.")));
        List<ChangeEvent> installed = changes.stream()
                .filter(event -> event.kind() == ChangeKind.APP_INSTALLED).collect(Streams.toList());
        List<ChangeEvent> removed = changes.stream()
                .filter(event -> event.kind() == ChangeKind.APP_REMOVED).collect(Streams.toList());
        if (!installed.isEmpty() || !removed.isEmpty()) {
            List<String> parts = new ArrayList<>();
            if (!installed.isEmpty()) {
                parts.add(installed.size() == 1 ? "1 app nueva" : installed.size() + " apps nuevas");
            }
            if (!removed.isEmpty()) {
                parts.add(removed.size() == 1 ? "1 app que ya no está" : removed.size() + " apps que ya no están");
            }
            ChangeEvent first = installed.isEmpty() ? removed.get(0) : installed.get(0);
            alerts.add(new Alert(Topic.CHANGES, "apps-" + first.id(), "Cambios en tus aplicaciones",
                    String.join(" y ", parts) + "."));
        }
        return alerts;
    }

    private record Grown(String packageName, String label, long bytes) {}

    private static Grown growth(Snapshot previous, Snapshot current, String packageName) {
        if (previous == null) {
            return null;
        }
        var before = previous.app(packageName).orElse(null);
        var after = current.app(packageName).orElse(null);
        if (before == null || after == null || before.storageBytes() == null || after.storageBytes() == null) {
            return null;
        }
        return new Grown(packageName, after.label() == null ? packageName : after.label(),
                after.storageBytes() - before.storageBytes());
    }

    private static Double freeRatio(Snapshot snapshot) {
        if (snapshot == null || snapshot.device() == null || snapshot.device().storage() == null) {
            return null;
        }
        Long free = snapshot.device().storage().freeBytes();
        long total = snapshot.device().storage().totalBytes();
        return free == null || total <= 0 ? null : free / (double) total;
    }
}
