package com.phonelog.core.model;

/**
 * Qué se pudo observar en una captura.
 *
 * <p>Es un dato de primera clase: explica <i>por qué</i> falta algo en el historial y genera su
 * propio evento de cambio ({@code USAGE_PERMISSION_CHANGED}) cuando el usuario concede o
 * retira el acceso.
 */
public record Capabilities(boolean usageAccess, boolean appStorageStats, PackageVisibility packageVisibility) {
}
