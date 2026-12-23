package com.phonelog.core.insight;

/**
 * Umbrales del motor de observaciones, explícitos y en un solo sitio.
 *
 * <p>Mismo criterio que {@code DiffThresholds}: son decisiones de producto. Lo importante aquí es
 * {@link #minSamples()} — por debajo de ese número de capturas el motor <b>no habla de
 * «habitual»</b>, porque con tres observaciones no hay costumbre, hay anécdota.
 *
 * @param minSamples capturas mínimas de línea base para atreverse a comparar
 * @param highConfidenceSamples a partir de esta muestra la confianza sube a alta
 * @param storageDeviationRatio desviación relativa mínima de almacenamiento para avisar
 * @param storageMinBytes desviación absoluta mínima: un 50 % de 2 MB no es noticia
 * @param usageDeviationRatio desviación relativa mínima de uso
 * @param usageMinMillis uso mínimo de la captura analizada para que merezca análisis
 * @param freeSpaceDeviationRatio desviación relativa mínima del espacio libre del dispositivo
 * @param freeSpaceMinBytes desviación absoluta mínima del espacio libre
 * @param magnitude2Ratio desviación a partir de la cual la observación pesa 2
 * @param magnitude3Ratio desviación a partir de la cual la observación pesa 3
 * @param gapFactor múltiplo del intervalo habitual que convierte un silencio en hueco declarado
 * @param gapMinHours horas mínimas para llamar hueco a un silencio, por muy regular que sea el resto
 */
public record InsightThresholds(
        int minSamples,
        int highConfidenceSamples,
        double storageDeviationRatio,
        long storageMinBytes,
        double usageDeviationRatio,
        long usageMinMillis,
        double freeSpaceDeviationRatio,
        long freeSpaceMinBytes,
        double magnitude2Ratio,
        double magnitude3Ratio,
        double gapFactor,
        long gapMinHours) {

    private static final long MB = 1024L * 1024L;
    private static final long GB = 1024L * MB;
    private static final long MINUTE = 60_000L;

    public InsightThresholds {
        if (minSamples < 2) {
            // Con una sola muestra la mediana es ese valor y toda comparación sería circular.
            throw new IllegalArgumentException("minSamples debe ser al menos 2: " + minSamples);
        }
    }

    /** Los umbrales del producto. */
    public static InsightThresholds defaults() {
        return new InsightThresholds(
                4, // cuatro capturas previas: el mismo mínimo que usa el motor de cambios
                10, // con diez o más, la línea base ya es sólida
                0.25, // +25 % sobre la mediana de almacenamiento
                50 * MB, // y al menos 50 MB de diferencia real
                0.40, // el uso oscila más que el almacenamiento: se exige más desviación
                15 * MINUTE, // por debajo de un cuarto de hora no se analiza el uso
                0.15, // el espacio libre del dispositivo se mueve poco en términos relativos
                GB, // y al menos 1 GB
                0.50,
                1.00, // el doble de lo habitual: magnitud 3
                3.0, // un intervalo tres veces mayor que el habitual es un hueco
                36); // y nunca se llama hueco a menos de 36 h
    }
}
