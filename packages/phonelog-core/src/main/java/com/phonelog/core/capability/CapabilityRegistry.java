package com.phonelog.core.capability;

import com.phonelog.core.model.Capabilities;
import com.phonelog.core.model.PackageVisibility;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * El estado de todas las capacidades en un instante.
 *
 * <p>Es inmutable a propósito: un registro es el resultado de <i>una</i> comprobación contra el
 * sistema. Cuando el usuario vuelve de Ajustes no se muta este objeto, se construye otro y se
 * comparan — así es como se detecta una revocación
 * ({@link #revokedSince(CapabilityRegistry)}) sin confiar en lo que la app creía saber.
 *
 * <p>Una capacidad que no se ha comprobado <b>no existe</b> en el registro y se lee como
 * {@link CapabilityState#TEMPORARILY_UNAVAILABLE}: nunca como disponible.
 */
public final class CapabilityRegistry {

    private final Map<CapabilityId, Capability> byId;

    private CapabilityRegistry(Map<CapabilityId, Capability> byId) {
        this.byId = byId;
    }

    public static CapabilityRegistry of(List<Capability> capabilities) {
        Objects.requireNonNull(capabilities, "capabilities");
        Map<CapabilityId, Capability> map = new EnumMap<>(CapabilityId.class);
        for (Capability capability : capabilities) {
            map.put(capability.id(), capability);
        }
        return new CapabilityRegistry(map);
    }

    /** Registro vacío: todo "temporalmente no disponible" porque nada se ha comprobado aún. */
    public static CapabilityRegistry empty() {
        return new CapabilityRegistry(new EnumMap<>(CapabilityId.class));
    }

    /**
     * Estado de una capacidad. Una capacidad ausente del registro se reporta como
     * {@link CapabilityState#TEMPORARILY_UNAVAILABLE}: el valor por defecto seguro es "no lo sé",
     * no "sí".
     */
    public Capability get(CapabilityId id) {
        Capability known = byId.get(id);
        if (known != null) {
            return known;
        }
        return new Capability(
                id, CapabilityState.TEMPORARILY_UNAVAILABLE, "Sin comprobar en esta captura.", 0);
    }

    public CapabilityState state(CapabilityId id) {
        return get(id).state();
    }

    /** {@code true} solo si se comprobó y resultó disponible. */
    public boolean isAvailable(CapabilityId id) {
        return get(id).usable();
    }

    /** Todas las capacidades comprobadas, en el orden declarado por {@link CapabilityId}. */
    public List<Capability> all() {
        List<Capability> ordered = new ArrayList<>(CapabilityId.values().length);
        for (CapabilityId id : CapabilityId.values()) {
            ordered.add(get(id));
        }
        return List.copyOf(ordered);
    }

    /** Las que el usuario puede arreglar desde Ajustes. Alimenta la pantalla de permisos. */
    public List<Capability> actionable() {
        List<Capability> pending = new ArrayList<>();
        for (Capability capability : all()) {
            if (capability.actionable()) {
                pending.add(capability);
            }
        }
        return List.copyOf(pending);
    }

    /** Si falta alguna capacidad: la app funciona igual, pero la interfaz lo declara. */
    public boolean degraded() {
        for (CapabilityId id : CapabilityId.values()) {
            if (!isAvailable(id)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Capacidades que estaban disponibles en {@code previous} y ya no lo están.
     *
     * <p>Es la detección de revocación: el usuario retiró el permiso en Ajustes mientras la app no
     * miraba. Se calcula comparando dos comprobaciones reales, no un flag guardado.
     */
    public List<Capability> revokedSince(CapabilityRegistry previous) {
        Objects.requireNonNull(previous, "previous");
        List<Capability> revoked = new ArrayList<>();
        for (CapabilityId id : CapabilityId.values()) {
            if (previous.isAvailable(id) && !isAvailable(id)) {
                revoked.add(get(id));
            }
        }
        return List.copyOf(revoked);
    }

    /** Capacidades que no estaban disponibles en {@code previous} y ahora sí. */
    public List<Capability> grantedSince(CapabilityRegistry previous) {
        Objects.requireNonNull(previous, "previous");
        List<Capability> granted = new ArrayList<>();
        for (CapabilityId id : CapabilityId.values()) {
            if (!previous.isAvailable(id) && isAvailable(id)) {
                granted.add(get(id));
            }
        }
        return List.copyOf(granted);
    }

    /**
     * Proyección al contrato de snapshot ({@link Capabilities}), que es el que ya entienden el
     * motor de cambios, el workbench y los esquemas JSON congelados en {@code schemaVersion 1.0}.
     *
     * <p>El registro es más rico que esta proyección y eso es intencionado: el snapshot guarda lo
     * que hacía falta para comparar capturas; la pantalla de permisos usa el registro completo.
     */
    public Capabilities toSnapshotCapabilities() {
        return new Capabilities(
                isAvailable(CapabilityId.USAGE_ACCESS),
                isAvailable(CapabilityId.APP_STORAGE_STATS),
                state(CapabilityId.PACKAGE_INVENTORY) == CapabilityState.AVAILABLE
                        ? PackageVisibility.ALL
                        : PackageVisibility.FILTERED);
    }

    /**
     * Reconstruye un registro a partir de un snapshot guardado.
     *
     * <p>Los snapshots de {@code schemaVersion 1.0} solo guardaron tres booleanos, así que esta
     * reconstrucción es deliberadamente conservadora: un {@code false} se traduce a
     * {@link CapabilityState#REQUIRES_AUTHORIZATION} ("faltaba el permiso") y no a {@code DENIED},
     * porque el snapshot no registró la diferencia. Lo que no se sabe no se afirma.
     */
    public static CapabilityRegistry fromSnapshotCapabilities(Capabilities capabilities, int sdkInt) {
        if (capabilities == null) {
            return empty();
        }
        List<Capability> list = new ArrayList<>();
        list.add(fromFlag(CapabilityId.USAGE_ACCESS, capabilities.usageAccess(), sdkInt));
        list.add(fromFlag(CapabilityId.APP_STORAGE_STATS, capabilities.appStorageStats(), sdkInt));
        list.add(
                capabilities.packageVisibility() == PackageVisibility.ALL
                        ? Capability.available(CapabilityId.PACKAGE_INVENTORY, sdkInt)
                        : Capability.of(
                                CapabilityId.PACKAGE_INVENTORY,
                                CapabilityState.RESTRICTED_BY_ANDROID,
                                "Inventario filtrado por la política de visibilidad de paquetes.",
                                sdkInt));
        // Estas dos no requieren permiso y toda captura guardada las tuvo.
        list.add(Capability.available(CapabilityId.DEVICE_STORAGE, sdkInt));
        list.add(Capability.available(CapabilityId.DEVICE_STATE, sdkInt));
        return of(list);
    }

    private static Capability fromFlag(CapabilityId id, boolean granted, int sdkInt) {
        return granted
                ? Capability.available(id, sdkInt)
                : Capability.of(
                        id,
                        CapabilityState.REQUIRES_AUTHORIZATION,
                        "La captura se hizo sin esta capacidad.",
                        sdkInt);
    }

    public Optional<Capability> find(CapabilityId id) {
        return Optional.ofNullable(byId.get(id));
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof CapabilityRegistry registry && byId.equals(registry.byId);
    }

    @Override
    public int hashCode() {
        return byId.hashCode();
    }

    @Override
    public String toString() {
        return "CapabilityRegistry" + byId.values();
    }
}
