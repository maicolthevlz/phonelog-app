package com.phonelog.core.focus;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Decide si un bucle merece una notificación.
 *
 * <p>La comprobación corre en segundo plano cada 15 min como mínimo (lo que permite WorkManager),
 * así que no puede avisar «en el segundo»: avisa del bucle más reciente si terminó hace poco, si
 * no se avisó ya de él y si ha pasado la pausa desde el último aviso. Sin la pausa, una tarde
 * entera saltando entre apps produciría una notificación por bucle, que es justo el tipo de
 * interrupción que la función quiere señalar.
 *
 * @param freshWindow cuánto puede haber pasado desde el final del bucle para que aún valga avisar
 * @param cooldown tiempo mínimo entre dos avisos
 */
public record LoopAlertPolicy(Duration freshWindow, Duration cooldown) {

    /** 20 min: un ciclo de 15 min de WorkManager más margen para el retraso de Doze. */
    public static final Duration DEFAULT_FRESH_WINDOW = Duration.ofMinutes(20);

    /** 45 min entre avisos. */
    public static final Duration DEFAULT_COOLDOWN = Duration.ofMinutes(45);

    public LoopAlertPolicy {
        Objects.requireNonNull(freshWindow, "freshWindow");
        Objects.requireNonNull(cooldown, "cooldown");
        if (freshWindow.isNegative() || freshWindow.isZero()) {
            throw new IllegalArgumentException("freshWindow debe ser positivo");
        }
        if (cooldown.isNegative()) {
            throw new IllegalArgumentException("cooldown no puede ser negativo");
        }
    }

    public LoopAlertPolicy() {
        this(DEFAULT_FRESH_WINDOW, DEFAULT_COOLDOWN);
    }

    /**
     * El bucle del que avisar ahora, si hay uno.
     *
     * @param loops bucles detectados, en cualquier orden
     * @param now momento de la comprobación
     * @param lastAlertedLoopEnd final del último bucle avisado, o {@code null} si nunca se avisó
     * @param lastAlertAt momento del último aviso, o {@code null} si nunca se avisó
     */
    public Optional<DistractionLoop> pick(
            List<DistractionLoop> loops, Instant now, Instant lastAlertedLoopEnd, Instant lastAlertAt) {
        Objects.requireNonNull(loops, "loops");
        Objects.requireNonNull(now, "now");
        if (lastAlertAt != null && Duration.between(lastAlertAt, now).compareTo(cooldown) < 0) {
            return Optional.empty();
        }
        DistractionLoop latest = null;
        for (DistractionLoop loop : loops) {
            if (latest == null || loop.end().isAfter(latest.end())) {
                latest = loop;
            }
        }
        if (latest == null) {
            return Optional.empty();
        }
        if (Duration.between(latest.end(), now).compareTo(freshWindow) > 0) {
            return Optional.empty();
        }
        if (lastAlertedLoopEnd != null && !latest.end().isAfter(lastAlertedLoopEnd)) {
            return Optional.empty();
        }
        return Optional.of(latest);
    }
}
