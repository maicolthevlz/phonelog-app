package com.phonelog.core.focus;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Una racha de saltos entre apps que cumple {@link LoopThresholds}.
 *
 * @param start inicio de la primera visita
 * @param end final de la última visita
 * @param hops número de visitas de la racha
 * @param apps apps que intervinieron, de más visitada a menos (empate: la que apareció antes)
 */
public record DistractionLoop(Instant start, Instant end, int hops, List<AppVisits> apps) {

    public DistractionLoop {
        apps = List.copyOf(apps);
    }

    public long durationMillis() {
        return Duration.between(start, end).toMillis();
    }

    /** Vueltas a una app ya visitada dentro de la racha. */
    public int returns() {
        return hops - apps.size();
    }

    /**
     * Cuántas veces se visitó una app dentro del bucle y cuánto tiempo sumaron esas visitas.
     *
     * @param packageName paquete de la app
     * @param visits visitas dentro del bucle
     * @param foregroundMillis tiempo total en primer plano dentro del bucle
     */
    public record AppVisits(String packageName, int visits, long foregroundMillis) {}
}
