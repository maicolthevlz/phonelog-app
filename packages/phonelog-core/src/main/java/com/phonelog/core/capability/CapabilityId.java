package com.phonelog.core.capability;

/**
 * Las capacidades que PHONELOG consulta antes de observar algo.
 *
 * <p>El conjunto es cerrado: cada una corresponde a una fuente de datos concreta de
 * {@code docs/architecture/ANDROID-DATA-SOURCES.md}. Añadir una capacidad es añadir una fuente,
 * y eso se decide en un ADR, no en una pantalla.
 */
public enum CapabilityId {

    /**
     * Acceso de uso ({@code PACKAGE_USAGE_STATS}). Es un permiso <i>appop</i>: no hay diálogo de
     * runtime, se concede en Ajustes → Acceso de uso.
     */
    USAGE_ACCESS("usageAccess", "Acceso de uso", "Tiempo de uso por aplicación y tamaño por app."),

    /**
     * {@code StorageStatsManager.queryStatsForPackage}. Depende del mismo permiso que
     * {@link #USAGE_ACCESS}, pero se declara aparte: puede fallar sola (volumen no disponible,
     * UUID desconocido) y entonces el estado correcto es {@code TEMPORARILY_UNAVAILABLE}.
     */
    APP_STORAGE_STATS("appStorageStats", "Tamaño por aplicación", "Cuánto ocupa cada app, con su caché y sus datos."),

    /**
     * Inventario de paquetes. Desde Android 11 llega filtrado salvo {@code QUERY_ALL_PACKAGES},
     * que PHONELOG no declara: el estado honesto en ese caso es
     * {@code RESTRICTED_BY_ANDROID}, no {@code AVAILABLE}.
     */
    PACKAGE_INVENTORY("packageInventory", "Inventario de aplicaciones", "Qué aplicaciones hay instaladas y con qué versión."),

    /** Espacio del volumen de datos ({@code StatFs}). No requiere permiso. */
    DEVICE_STORAGE("deviceStorage", "Almacenamiento del dispositivo", "Espacio total, libre y ocupado."),

    /** Estado del sistema: versión, modelo, memoria, batería. No requiere permiso. */
    DEVICE_STATE("deviceState", "Estado del dispositivo", "Versión de Android, modelo, memoria y batería."),

    /**
     * Capturas periódicas en segundo plano (WorkManager). Puede estar restringida por las
     * optimizaciones de batería del fabricante, que no son un permiso que el usuario conceda.
     */
    BACKGROUND_CAPTURE("backgroundCapture", "Observación en segundo plano", "Capturas periódicas sin abrir la app.");

    private final String wire;
    private final String label;
    private final String grants;

    CapabilityId(String wire, String label, String grants) {
        this.wire = wire;
        this.label = label;
        this.grants = grants;
    }

    /** Clave estable que viaja al cliente. */
    public String wire() {
        return wire;
    }

    /** Nombre humano, en español, tal y como lo pinta la pantalla de permisos. */
    public String label() {
        return label;
    }

    /** Qué se gana concediéndola. La pantalla explica el beneficio, no el permiso. */
    public String grants() {
        return grants;
    }

    public static CapabilityId fromWire(String value) {
        for (CapabilityId id : values()) {
            if (id.wire.equalsIgnoreCase(value)) {
                return id;
            }
        }
        throw new IllegalArgumentException("capacidad desconocida: " + value);
    }
}
