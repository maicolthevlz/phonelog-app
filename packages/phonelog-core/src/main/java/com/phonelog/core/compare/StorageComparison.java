package com.phonelog.core.compare;

import com.phonelog.core.text.Format;

/**
 * Almacenamiento del dispositivo entre dos momentos.
 *
 * <p>Los tres campos son {@code Long} y no {@code long}: {@code null} significa "no se pudo
 * medir", que no es lo mismo que cero bytes libres.
 *
 * @param freeBefore espacio libre en la captura inicial
 * @param freeAfter espacio libre en la captura final
 * @param totalBefore capacidad total declarada al principio
 * @param totalAfter capacidad total al final; puede cambiar si se montó otro volumen
 */
public record StorageComparison(Long freeBefore, Long freeAfter, Long totalBefore, Long totalAfter) {

    /** Cuando ninguna de las dos capturas pudo medir el almacenamiento. */
    public static StorageComparison notObservable() {
        return new StorageComparison(null, null, null, null);
    }

    /** Variación del espacio libre, o {@code null} si falta alguna de las dos medidas. */
    public Long freeDelta() {
        return freeBefore == null || freeAfter == null ? null : freeAfter - freeBefore;
    }

    /**
     * Variación del espacio <i>ocupado</i>, que es lo que el usuario suele querer saber. Se
     * calcula como la caída del espacio libre; si la capacidad total cambió entre capturas, no se
     * puede deducir y devuelve {@code null}.
     */
    public Long usedDelta() {
        Long delta = freeDelta();
        if (delta == null) {
            return null;
        }
        if (totalBefore != null && totalAfter != null && !totalBefore.equals(totalAfter)) {
            // La capacidad total cambió: el ocupado ya no se deduce del libre.
            return null;
        }
        return -delta;
    }

    public boolean observable() {
        return freeDelta() != null;
    }

    public boolean changed() {
        Long delta = freeDelta();
        return delta != null && delta != 0L;
    }

    /** Texto ya formateado en es-ES, o «no disponible». */
    public String freeDeltaLabel() {
        Long delta = freeDelta();
        return delta == null ? Format.NOT_AVAILABLE : Format.bytesDelta(delta);
    }
}
