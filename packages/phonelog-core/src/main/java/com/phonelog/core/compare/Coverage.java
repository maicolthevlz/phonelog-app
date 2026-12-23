package com.phonelog.core.compare;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Cuánto de lo que se preguntó se puede responder de verdad.
 *
 * <p>El usuario pide «qué cambió desde el 3 de agosto», pero PHONELOG solo sabe lo que observó.
 * Si la captura más cercana al 3 de agosto es del día 5, la respuesta cubre un tramo distinto del
 * que se pidió, y eso <b>se dice</b> en lugar de responder como si las fechas coincidieran.
 *
 * @param requestedFrom instante que pidió el usuario
 * @param requestedTo instante final que pidió el usuario
 * @param resolvedFrom instante de la captura realmente usada como inicio, o {@code null}
 * @param resolvedTo instante de la captura realmente usada como final, o {@code null}
 * @param snapshotsInRange capturas disponibles dentro del tramo (inclusive)
 * @param usableSnapshots capturas del tramo con datos de uso observados
 * @param exact si las capturas coinciden con las fechas pedidas dentro de la tolerancia
 */
public record Coverage(
        Instant requestedFrom,
        Instant requestedTo,
        Instant resolvedFrom,
        Instant resolvedTo,
        int snapshotsInRange,
        int usableSnapshots,
        boolean exact) {

    /**
     * Tolerancia para considerar que una captura "es" la fecha pedida: medio día.
     *
     * <p>PHONELOG captura unas pocas veces al día; exigir coincidencia al segundo marcaría como
     * inexacta toda comparación, que es tan inútil como no avisar nunca.
     */
    public static final Duration TOLERANCE = Duration.ofHours(12);

    public Coverage {
        Objects.requireNonNull(requestedFrom, "requestedFrom");
        Objects.requireNonNull(requestedTo, "requestedTo");
    }

    /** Si hay con qué comparar: hacen falta dos capturas distintas. */
    public boolean comparable() {
        return resolvedFrom != null && resolvedTo != null && !resolvedFrom.equals(resolvedTo);
    }

    /** Desfase entre la fecha pedida y la captura usada como inicio. */
    public Duration fromDrift() {
        return resolvedFrom == null ? Duration.ZERO : Duration.between(requestedFrom, resolvedFrom).abs();
    }

    public Duration toDrift() {
        return resolvedTo == null ? Duration.ZERO : Duration.between(requestedTo, resolvedTo).abs();
    }

    /** Tramo realmente observado, que puede ser más corto que el pedido. */
    public Duration resolvedSpan() {
        return comparable() ? Duration.between(resolvedFrom, resolvedTo) : Duration.ZERO;
    }

    public Duration requestedSpan() {
        return Duration.between(requestedFrom, requestedTo);
    }

    /** Si todas las capturas del tramo traían datos de uso. */
    public boolean usageComplete() {
        return snapshotsInRange > 0 && usableSnapshots == snapshotsInRange;
    }

    /**
     * Las limitaciones de esta comparación, en español y listas para mostrar.
     *
     * <p>Se construyen a partir de lo que realmente ocurrió, no de una lista fija: una
     * comparación perfecta devuelve una lista vacía.
     */
    public List<String> limitations() {
        List<String> notes = new java.util.ArrayList<>();
        if (resolvedFrom == null) {
            notes.add("No hay ninguna captura en o antes de la fecha inicial elegida: el historial "
                    + "empieza después.");
        }
        if (resolvedTo == null) {
            notes.add("No hay ninguna captura en o antes de la fecha final elegida.");
        }
        if (resolvedFrom != null && resolvedTo != null && resolvedFrom.equals(resolvedTo)) {
            notes.add("Las dos fechas caen sobre la misma captura: no hay nada que comparar entre "
                    + "ellas.");
        }
        if (!exact && comparable()) {
            notes.add("Las fechas elegidas no coinciden con ninguna captura: se comparan las "
                    + "observaciones más cercanas disponibles.");
        }
        if (comparable() && snapshotsInRange <= 2) {
            notes.add("Solo hay observaciones en los extremos del tramo: lo que pasó en medio no "
                    + "se observó.");
        }
        if (snapshotsInRange > 0 && usableSnapshots == 0) {
            notes.add("Ninguna captura del tramo tiene datos de uso: no se puede comparar el "
                    + "tiempo de uso.");
        } else if (snapshotsInRange > 0 && usableSnapshots < snapshotsInRange) {
            notes.add("Solo " + usableSnapshots + " de " + snapshotsInRange + " capturas del tramo "
                    + "tienen datos de uso: la comparación de uso es parcial.");
        }
        return List.copyOf(notes);
    }
}
