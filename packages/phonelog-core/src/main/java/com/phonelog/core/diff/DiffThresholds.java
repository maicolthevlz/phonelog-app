package com.phonelog.core.diff;

/**
 * Umbrales del motor de cambios, en un solo sitio y explícitos.
 *
 * <p>Son decisiones de producto, no constantes mágicas repartidas por el código: un cambio de
 * 4 MB de almacenamiento existe, pero no es una noticia. Están todos juntos para poder
 * ajustarlos (y volver a simularlos en el workbench) sin tocar las reglas.
 *
 * @param appStorageMinBytes variación mínima para considerar un cambio de almacenamiento de app
 * @param appStorageRelativeFloor fracción mínima respecto al tamaño anterior (ruido relativo)
 * @param appStorageMagnitude2Bytes a partir de aquí, magnitud 2
 * @param appStorageMagnitude3Bytes a partir de aquí, magnitud 3 (acento latón)
 * @param deviceStorageMinBytes variación mínima del espacio libre del dispositivo
 * @param deviceStorageMagnitude2Bytes a partir de aquí, magnitud 2
 * @param deviceStorageMagnitude3Bytes a partir de aquí, magnitud 3
 * @param usageBaselineDays capturas previas que forman la línea base de uso
 * @param usageMinSamples capturas mínimas para atreverse a hablar de "habitual"
 * @param usageMinMillis uso mínimo de la captura a analizar (por debajo es ruido)
 * @param usageAnomalyRatio desviación mínima frente al máximo (o la mitad del mínimo) de la base
 * @param usageMagnitude2Ratio desviación a partir de la cual el cambio pesa 2
 * @param usageMagnitude3Ratio desviación a partir de la cual el cambio pesa 3
 */
public record DiffThresholds(
        long appStorageMinBytes,
        double appStorageRelativeFloor,
        long appStorageMagnitude2Bytes,
        long appStorageMagnitude3Bytes,
        long deviceStorageMinBytes,
        long deviceStorageMagnitude2Bytes,
        long deviceStorageMagnitude3Bytes,
        int usageBaselineDays,
        int usageMinSamples,
        long usageMinMillis,
        double usageAnomalyRatio,
        double usageMagnitude2Ratio,
        double usageMagnitude3Ratio) {

    private static final long MB = 1024L * 1024L;
    private static final long GB = 1024L * MB;
    private static final long MINUTE = 60_000L;

    /** Umbrales por defecto: los que usa el producto salvo que el workbench simule otros. */
    public static DiffThresholds defaults() {
        return new DiffThresholds(
                25 * MB, // una app que cambia menos de 25 MB no genera aviso
                0.02, // ni una variación por debajo del 2 % de su tamaño
                50 * MB,
                250 * MB,
                500 * MB, // el espacio libre del dispositivo oscila; por debajo no es noticia
                GB,
                2 * GB,
                7, // línea base de uso: la semana anterior
                4, // con menos de 4 capturas no hay "habitual", hay anécdota
                10 * MINUTE,
                0.5, // +50 % sobre el máximo habitual (o por debajo de la mitad del mínimo)
                0.5, // todo aviso de uso pesa al menos 2: con el umbral de emisión en 0.5
                0.75); // tres cuartos de desviación ya es un día que no se parece al resto
    }
}
