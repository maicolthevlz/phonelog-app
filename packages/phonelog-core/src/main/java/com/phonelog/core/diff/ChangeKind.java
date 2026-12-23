package com.phonelog.core.diff;

/**
 * Tipo de cambio observable entre dos capturas.
 *
 * <p>El conjunto es cerrado a propósito: cada tipo declara una forma de detección, una fuente y
 * una confianza (ver la tabla del motor de cambios en {@code docs/architecture/ARCHITECTURE.md}).
 */
public enum ChangeKind {
    DEVICE_STORAGE_CHANGED,
    APP_INSTALLED,
    APP_REMOVED,
    APP_UPDATED,
    APP_STORAGE_CHANGED,
    APP_USAGE_CHANGED,
    USAGE_PERMISSION_CHANGED
}
