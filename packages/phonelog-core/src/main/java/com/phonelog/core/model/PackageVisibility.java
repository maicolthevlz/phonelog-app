package com.phonelog.core.model;

/**
 * Alcance de la visibilidad de paquetes (Android 11+).
 *
 * <p>Sin {@code QUERY_ALL_PACKAGES} el sistema solo devuelve las aplicaciones visibles para
 * PHONELOG: una app puede desaparecer de la lista sin haber sido desinstalada.
 */
public enum PackageVisibility {
    FILTERED("filtered"),
    ALL("all");

    private final String wire;

    PackageVisibility(String wire) {
        this.wire = wire;
    }

    public String wire() {
        return wire;
    }

    public static PackageVisibility fromWire(String value) {
        for (PackageVisibility visibility : values()) {
            if (visibility.wire.equalsIgnoreCase(value)) {
                return visibility;
            }
        }
        throw new IllegalArgumentException("visibilidad de paquetes desconocida: " + value);
    }
}
