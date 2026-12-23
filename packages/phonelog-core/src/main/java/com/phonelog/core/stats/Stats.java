package com.phonelog.core.stats;

import java.util.Comparator;
import java.util.List;
import com.phonelog.core.util.Streams;

/**
 * Estadística básica de series, sin dependencias.
 *
 * <p>La mediana es la medida que usa el producto para hablar de "habitual": una subida puntual no
 * debe arrastrar la línea base, cosa que sí haría una media.
 */
public final class Stats {

    private Stats() {
    }

    /** Mediana de una serie no vacía. */
    public static double median(List<Long> values) {
        if (values.isEmpty()) {
            throw new IllegalArgumentException("no hay valores para calcular la mediana");
        }
        List<Long> sorted = values.stream().sorted(Comparator.naturalOrder()).collect(Streams.toList());
        int size = sorted.size();
        int mid = size / 2;
        return size % 2 == 0
                ? (sorted.get(mid - 1) + sorted.get(mid)) / 2.0
                : sorted.get(mid);
    }

    /** Mediana redondeada a milisegundos enteros. */
    public static long medianRounded(List<Long> values) {
        return Math.round(median(values));
    }

    /** Mediana expresada en minutos enteros (para textos del tipo "mediana 49 min"). */
    public static long medianMinutes(List<Long> millis) {
        return Math.round(median(millis) / 60000.0);
    }

    /** Porcentaje de variación de {@code current} respecto a {@code reference}. */
    public static double percentChange(long current, long reference) {
        if (reference == 0L) {
            return current == 0L ? 0.0 : Double.POSITIVE_INFINITY;
        }
        return ((double) current / (double) reference) - 1.0;
    }

    /**
     * Mediana sobre una serie primitiva. No modifica {@code values}.
     *
     * <p>Existe por los historiales largos: un año son cientos de miles de valores, y envolver
     * cada uno en un {@code Long} multiplicaba la memoria sin aportar nada.
     */
    public static double median(long[] values) {
        if (values.length == 0) {
            throw new IllegalArgumentException("no hay valores para calcular la mediana");
        }
        long[] sorted = values.clone();
        java.util.Arrays.sort(sorted);
        int mid = sorted.length / 2;
        return sorted.length % 2 == 0 ? (sorted[mid - 1] + sorted[mid]) / 2.0 : sorted[mid];
    }
}
