package com.phonelog.core.timeline;

import com.phonelog.core.diff.ChangeKind;

/**
 * Categoría de presentación de un cambio: los filtros de la pantalla de historial.
 *
 * <p>Espejo exacto de {@code KIND_CATEGORY} en {@code src/domain/derive.ts}. La correspondencia
 * tipo → categoría vive aquí (en el núcleo canónico) y el cliente la recibe ya resuelta en cada
 * evento; que exista también en TypeScript es solo para la vista previa de demostración.
 */
public enum ChangeCategory {

    /** Pseudo-categoría del filtro «Todo»: no se asigna a ningún evento. */
    ALL("Todo"),
    APPS("Apps"),
    SPACE("Espacio"),
    USAGE("Uso"),

    /**
     * Cambios sobre lo que PHONELOG <i>puede</i> observar, no sobre el teléfono: conceder o
     * retirar el Acceso de uso. Es una categoría propia porque mezclarla con «Uso» haría pensar
     * que el usuario cambió de hábitos cuando lo que cambió fue el permiso.
     */
    OBSERVATION("Observación");

    private final String wire;

    ChangeCategory(String wire) {
        this.wire = wire;
    }

    /** Etiqueta tal y como la pinta la interfaz (y como viaja al cliente). */
    public String wire() {
        return wire;
    }

    /** Categoría de un tipo de cambio. Total: el {@code switch} no tiene rama por defecto. */
    public static ChangeCategory of(ChangeKind kind) {
        return switch (kind) {
            case APP_INSTALLED, APP_REMOVED, APP_UPDATED -> APPS;
            case APP_STORAGE_CHANGED, DEVICE_STORAGE_CHANGED -> SPACE;
            case APP_USAGE_CHANGED -> USAGE;
            case USAGE_PERMISSION_CHANGED -> OBSERVATION;
        };
    }

    /** Si un evento de este tipo debe aparecer con el filtro indicado. */
    public boolean accepts(ChangeKind kind) {
        return this == ALL || this == of(kind);
    }

    public static ChangeCategory fromWire(String value) {
        for (ChangeCategory category : values()) {
            if (category.wire.equalsIgnoreCase(value)) {
                return category;
            }
        }
        throw new IllegalArgumentException("categoría de cambio desconocida: " + value);
    }
}
