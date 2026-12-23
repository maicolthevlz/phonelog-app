package com.phonelog.core.model;

/**
 * Estado del dispositivo en una captura.
 *
 * <p>Todos los campos pueden ser {@code null}: la app funciona sin permisos, simplemente con
 * menos datos (principio P4 del diseño). {@code null} es un valor legítimo y significa
 * "no observable", no cero.
 */
public record DeviceState(
        String manufacturer,
        String model,
        String androidRelease,
        Integer sdkInt,
        String securityPatch,
        StorageInfo storage,
        MemoryInfo memory,
        BatteryInfo battery) {
}
