package com.phonelog.core.focus;

import java.util.Set;

/**
 * Qué cuenta como bucle de distracción. Decisiones de producto, en un solo sitio, igual que
 * {@code InsightThresholds}.
 *
 * <p>La idea: un bucle no es usar muchas apps, es <b>saltar</b> entre ellas sin quedarse en
 * ninguna y <b>volver</b> a las mismas. Abrir el correo, luego el mapa y luego la cámara es
 * hacer cosas; Instagram → TikTok → WhatsApp → Instagram → TikTok, veinte segundos en cada
 * una, es dar vueltas.
 *
 * @param maxHopMillis una visita más larga que esto ya no es un salto: alguien se quedó a hacer algo
 * @param maxGapMillis hueco máximo entre dos visitas para seguir en la misma racha
 * @param minHops visitas mínimas de la racha
 * @param minDistinctApps apps distintas mínimas: saltar siempre a la misma app no es un bucle
 * @param minReturns vueltas mínimas a una app ya visitada en la racha (visitas − apps distintas)
 * @param ignoredPackages paquetes que no cuentan como visita ni cortan la racha (el lanzador,
 *     la barra de sistema, la propia PhoneLog)
 */
public record LoopThresholds(
        long maxHopMillis,
        long maxGapMillis,
        int minHops,
        int minDistinctApps,
        int minReturns,
        Set<String> ignoredPackages) {

    private static final long SECOND = 1_000L;

    public LoopThresholds {
        if (maxHopMillis <= 0 || maxGapMillis < 0) {
            throw new IllegalArgumentException("maxHopMillis debe ser positivo y maxGapMillis no negativo");
        }
        if (minDistinctApps < 2) {
            throw new IllegalArgumentException("minDistinctApps debe ser al menos 2: " + minDistinctApps);
        }
        if (minHops < minDistinctApps + minReturns) {
            throw new IllegalArgumentException("minHops no alcanza para las apps y vueltas pedidas");
        }
        ignoredPackages = Set.copyOf(ignoredPackages);
    }

    /** Los umbrales del producto. */
    public static LoopThresholds defaults() {
        return new LoopThresholds(
                90 * SECOND, // minuto y medio: más que eso ya es leer o contestar algo
                30 * SECOND, // pasar por el lanzador o la multitarea no corta la racha
                6, // seis visitas seguidas
                2, // entre al menos dos apps
                3, // y al menos tres vueltas a una app ya abierta en la racha
                Set.of());
    }

    /** Los mismos umbrales ignorando además estos paquetes. */
    public LoopThresholds ignoring(Set<String> packages) {
        java.util.HashSet<String> all = new java.util.HashSet<>(ignoredPackages);
        all.addAll(packages);
        return new LoopThresholds(maxHopMillis, maxGapMillis, minHops, minDistinctApps, minReturns, all);
    }
}
