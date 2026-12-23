package com.phonelog.core.model;

/**
 * Confianza declarada de un dato observado.
 *
 * <p>Los valores de transporte son los mismos que usa el cliente (`"alta"`, `"media"`,
 * `"baja"`), para que el bundle exportado y el contrato TypeScript sean idénticos.
 */
public enum Confidence {
    ALTA("alta"),
    MEDIA("media"),
    BAJA("baja");

    private final String wire;

    Confidence(String wire) {
        this.wire = wire;
    }

    /** Valor textual tal y como viaja en el snapshot y en el evento de cambio. */
    public String wire() {
        return wire;
    }

    /** El mismo valor con la inicial en mayúscula, como lo pinta la interfaz. */
    public String label() {
        return Character.toUpperCase(wire.charAt(0)) + wire.substring(1);
    }

    public static Confidence fromWire(String value) {
        for (Confidence confidence : values()) {
            if (confidence.wire.equalsIgnoreCase(value)) {
                return confidence;
            }
        }
        throw new IllegalArgumentException("confianza desconocida: " + value);
    }
}
