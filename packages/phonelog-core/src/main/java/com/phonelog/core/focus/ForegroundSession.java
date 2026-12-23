package com.phonelog.core.focus;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Un rato seguido con una app en primer plano, tal como lo reconstruye el colector a partir de
 * los eventos de uso de Android (reanudada → pausada).
 *
 * @param packageName paquete de la app
 * @param start cuándo pasó a primer plano
 * @param end cuándo dejó de estarlo; nunca antes que {@code start}
 */
public record ForegroundSession(String packageName, Instant start, Instant end) {

    public ForegroundSession {
        Objects.requireNonNull(packageName, "packageName");
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(end, "end");
        if (end.isBefore(start)) {
            throw new IllegalArgumentException("end anterior a start en " + packageName);
        }
    }

    public long durationMillis() {
        return Duration.between(start, end).toMillis();
    }
}
