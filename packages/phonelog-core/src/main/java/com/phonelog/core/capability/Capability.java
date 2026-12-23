package com.phonelog.core.capability;

import java.util.Objects;

/**
 * Una capacidad con su estado comprobado y la razón de ese estado.
 *
 * <p>La razón no es decorativa: es lo que la pantalla de permisos muestra en lugar de inventar una
 * explicación. Si una capacidad no está disponible, el usuario lee por qué.
 *
 * @param detail razón en español, legible, de por qué la capacidad está en este estado
 * @param checkedAtSdkInt nivel de API contra el que se comprobó; queda registrado porque el mismo
 *     estado puede tener causas distintas en versiones distintas de Android
 */
public record Capability(CapabilityId id, CapabilityState state, String detail, int checkedAtSdkInt) {

    public Capability {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(state, "state");
        detail = detail == null ? "" : detail;
    }

    /** Capacidad disponible y comprobada. */
    public static Capability available(CapabilityId id, int sdkInt) {
        return new Capability(id, CapabilityState.AVAILABLE, "Comprobada y disponible.", sdkInt);
    }

    public static Capability of(CapabilityId id, CapabilityState state, String detail, int sdkInt) {
        return new Capability(id, state, detail, sdkInt);
    }

    /** Atajo de lectura: {@code true} solo si el estado permite usar el dato. */
    public boolean usable() {
        return state.usable();
    }

    /** Si tiene sentido ofrecer al usuario un atajo a Ajustes para esta capacidad. */
    public boolean actionable() {
        return state.actionable();
    }
}
