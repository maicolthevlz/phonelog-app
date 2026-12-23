package com.phonelog.core.compare;

import com.phonelog.core.diff.ChangeEvent;
import com.phonelog.core.model.Snapshot;

import java.util.List;
import java.util.Objects;

/**
 * La respuesta completa a «¿qué cambió desde…?».
 *
 * <p>Estructura estable para el cliente: cada sección puede venir vacía o declararse no
 * observable, pero nunca falta. Así la pantalla no tiene que adivinar si la ausencia de datos es
 * un error de la app o una limitación de Android — el resultado lo dice.
 *
 * @param coverage qué parte de lo preguntado se puede responder
 * @param from captura usada como inicio, o {@code null} si no había ninguna
 * @param to captura usada como final
 * @param storage comparación de almacenamiento del dispositivo
 * @param apps altas, bajas, actualizaciones y variaciones de tamaño
 * @param usage comparación de uso, no observable si faltó el permiso
 * @param events cambios detectados por el motor canónico dentro del tramo
 * @param limitations lo que esta comparación no puede afirmar, en español
 */
public record ComparisonResult(
        Coverage coverage,
        Snapshot from,
        Snapshot to,
        StorageComparison storage,
        AppComparison apps,
        UsageComparison usage,
        List<ChangeEvent> events,
        List<String> limitations) {

    public ComparisonResult {
        Objects.requireNonNull(coverage, "coverage");
        events = events == null ? List.of() : List.copyOf(events);
        limitations = limitations == null ? List.of() : List.copyOf(limitations);
    }

    /**
     * Resultado para una pregunta que no se puede responder: sin capturas en el tramo.
     *
     * <p>No es un error. Es una respuesta legítima («no estaba mirando entonces») y viaja con sus
     * limitaciones explicadas.
     */
    public static ComparisonResult notComparable(Coverage coverage, Snapshot from, Snapshot to) {
        return new ComparisonResult(
                coverage,
                from,
                to,
                StorageComparison.notObservable(),
                AppComparison.empty(),
                UsageComparison.notObservable("No hay dos capturas que comparar en este tramo."),
                List.of(),
                coverage.limitations());
    }

    public boolean comparable() {
        return coverage.comparable();
    }

    /** Si hubo algún cambio que contar. Un tramo sin cambios es información, no un fallo. */
    public boolean hasChanges() {
        return !events.isEmpty()
                || apps.hasChanges()
                || storage.changed()
                || usage.changed();
    }
}
