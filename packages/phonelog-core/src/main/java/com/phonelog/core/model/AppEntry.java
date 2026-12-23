package com.phonelog.core.model;

import java.time.Instant;

/**
 * Una aplicación observada en una captura.
 *
 * <p>Qué campos llegan depende de los permisos concedidos: sin <i>Acceso de uso</i> los campos
 * de almacenamiento por app y de uso llegan a {@code null} (no a cero).
 *
 * @param versionCode versión numérica; se compara entre capturas para detectar actualizaciones
 * @param firstInstallTime instante declarado por el sistema ({@code PackageInfo})
 * @param lastUpdateTime instante declarado por el sistema, no una estimación
 * @param foregroundMillis tiempo acumulado en primer plano dentro de la ventana de la captura
 */
public record AppEntry(
        String packageName,
        String label,
        String versionName,
        Long versionCode,
        Instant firstInstallTime,
        Instant lastUpdateTime,
        Long storageBytes,
        Long dataBytes,
        Long cacheBytes,
        Long foregroundMillis,
        Instant lastTimeUsed) {
}
