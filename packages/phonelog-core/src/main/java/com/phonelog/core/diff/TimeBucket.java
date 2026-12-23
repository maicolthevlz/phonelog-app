package com.phonelog.core.diff;

/**
 * Bandeja temporal de presentación de un cambio.
 *
 * <p>Las tres primeras son las del prototipo visual (que solo tenía cambios de una semana).
 * {@link #ANTES} existe porque un historial real crece más allá de la semana: un cambio de hace
 * un mes no puede llamarse "esta semana" sin mentir.
 */
public enum TimeBucket {
    HOY("HOY"),
    AYER("AYER"),
    ESTA_SEMANA("ESTA SEMANA"),
    ANTES("ANTES");

    private final String wire;

    TimeBucket(String wire) {
        this.wire = wire;
    }

    public String wire() {
        return wire;
    }

    public static TimeBucket fromWire(String value) {
        for (TimeBucket bucket : values()) {
            if (bucket.wire.equalsIgnoreCase(value)) {
                return bucket;
            }
        }
        throw new IllegalArgumentException("bandeja temporal desconocida: " + value);
    }
}
