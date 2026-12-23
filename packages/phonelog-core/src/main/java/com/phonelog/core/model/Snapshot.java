package com.phonelog.core.model;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Estado del teléfono en un instante: la unidad de almacenamiento de PHONELOG.
 *
 * <p>El formato coincide exactamente con lo que el cliente lee y con lo que ingiere el
 * workbench (un solo formato, cero conversiones).
 *
 * @param schemaVersion versión del contrato de datos (ver {@code snapshot.schema.json})
 * @param id identificador estable del snapshot
 * @param capturedAt instante de la captura en UTC
 * @param apps aplicaciones observadas, sin orden garantizado
 * @param observations procedencia de cada familia de datos
 */
public record Snapshot(
        String schemaVersion,
        String id,
        Instant capturedAt,
        DeviceState device,
        Capabilities capabilities,
        List<AppEntry> apps,
        List<Observation> observations) {

    public Snapshot {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(capturedAt, "capturedAt");
        apps = apps == null ? List.of() : List.copyOf(apps);
        observations = observations == null ? List.of() : List.copyOf(observations);
    }

    /** App observada por nombre de paquete, si está en esta captura. */
    public Optional<AppEntry> app(String packageName) {
        return apps.stream().filter(app -> app.packageName().equals(packageName)).findFirst();
    }

    /** Almacenamiento libre del dispositivo, si se pudo medir. */
    public Long freeBytes() {
        return device == null || device.storage() == null ? null : device.storage().freeBytes();
    }

    /** Suma del uso en primer plano observado (milisegundos), o vacío si no hay permiso. */
    public Optional<Long> foregroundTotalMillis() {
        long total = 0L;
        boolean observed = false;
        for (AppEntry app : apps) {
            if (app.foregroundMillis() != null) {
                total += app.foregroundMillis();
                observed = true;
            }
        }
        return observed ? Optional.of(total) : Optional.empty();
    }
}
