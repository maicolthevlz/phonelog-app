package com.phonelog.core.diff;

import java.time.Instant;
import java.util.Objects;

/**
 * Ventana de observación de un cambio agregado.
 *
 * <p>Un cambio de almacenamiento no ocurrió "en un instante": se observó <b>entre</b> dos
 * capturas. Declarar la ventana es lo que permite al cliente excluir la anomalía de la banda
 * "habitual" en lugar de presentarla como un suceso puntual.
 */
public record ObservationWindow(Instant from, Instant to) {

    public ObservationWindow {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        if (to.isBefore(from)) {
            throw new IllegalArgumentException("la ventana termina antes de empezar: " + from + " → " + to);
        }
    }
}
