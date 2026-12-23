package com.phonelog.core.insight;

/**
 * Tipo de observación estadística sobre el historial.
 *
 * <p>No son cambios: un cambio compara dos capturas consecutivas ({@code ChangeKind}); una
 * observación de estas compara la <b>última</b> captura contra lo habitual de muchas. De ahí que
 * el texto sea «más que de costumbre» y no «ha subido».
 *
 * <p>Ninguno de estos tipos afirma una causa. "Spotify ocupa más de lo habitual" es un hecho
 * medido; "Spotify ocupa más porque descargaste música" sería una invención.
 */
public enum InsightKind {

    /** El almacenamiento de una app está por encima de su recorrido habitual. */
    APP_STORAGE_ABOVE_USUAL("app_storage_above_usual"),

    /** Por debajo: suele ser una limpieza de caché, pero eso no se afirma. */
    APP_STORAGE_BELOW_USUAL("app_storage_below_usual"),

    /** El uso de una app está por encima de su mediana histórica. */
    APP_USAGE_ABOVE_USUAL("app_usage_above_usual"),

    APP_USAGE_BELOW_USUAL("app_usage_below_usual"),

    /** El espacio libre del dispositivo se aparta de su mediana reciente. */
    DEVICE_FREE_SPACE_BELOW_USUAL("device_free_space_below_usual"),

    /**
     * Hay un hueco en el historial: entre dos capturas pasó mucho más tiempo del habitual. No es
     * un cambio del teléfono, es una limitación de lo observado, y se dice.
     */
    OBSERVATION_GAP("observation_gap");

    private final String wire;

    InsightKind(String wire) {
        this.wire = wire;
    }

    public String wire() {
        return wire;
    }

    /** Si el tipo habla del teléfono (y no de los límites de la observación). */
    public boolean aboutDevice() {
        return this != OBSERVATION_GAP;
    }

    public static InsightKind fromWire(String value) {
        for (InsightKind kind : values()) {
            if (kind.wire.equalsIgnoreCase(value)) {
                return kind;
            }
        }
        throw new IllegalArgumentException("tipo de observación desconocido: " + value);
    }
}
