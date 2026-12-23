package com.phonelog.core.capability;

/**
 * Estado real de una capacidad de observación.
 *
 * <p>Seis estados, no un booleano: "no tengo el dato" y "el usuario dijo que no" y "esta versión
 * de Android no lo permite" llevan a la misma ausencia de dato pero exigen interfaces distintas.
 * Un booleano obliga a inventar la razón en la pantalla; este enum la transporta.
 *
 * <p>Regla que no se negocia: ninguna capacidad se declara {@link #AVAILABLE} sin haberla
 * comprobado contra el sistema en el instante de la consulta. No hay permisos concedidos de
 * manera optimista.
 */
public enum CapabilityState {

    /** Comprobada contra el sistema y utilizable ahora. */
    AVAILABLE("available", true),

    /**
     * El sistema la permite pero el usuario todavía no la ha concedido. Es el único estado que
     * justifica llevar al usuario a Ajustes.
     */
    REQUIRES_AUTHORIZATION("requires_authorization", false),

    /**
     * El usuario la concedió y la retiró, o la rechazó explícitamente. Se distingue de
     * {@link #REQUIRES_AUTHORIZATION} para no volver a empujar a Ajustes a quien ya dijo que no.
     */
    DENIED("denied", false),

    /**
     * Android la restringe al margen del usuario: política de visibilidad de paquetes, perfil
     * gestionado, modo restringido de batería. Conceder permisos no la desbloquea.
     */
    RESTRICTED_BY_ANDROID("restricted_by_android", false),

    /** La versión de Android de este dispositivo no tiene la API. No hay nada que hacer. */
    UNSUPPORTED("unsupported", false),

    /**
     * Existe y está concedida, pero la lectura falló ahora (servicio no disponible, dispositivo
     * recién arrancado, almacenamiento ocupado). Reintentar tiene sentido.
     */
    TEMPORARILY_UNAVAILABLE("temporarily_unavailable", false);

    private final String wire;
    private final boolean usable;

    CapabilityState(String wire, boolean usable) {
        this.wire = wire;
        this.usable = usable;
    }

    /** Valor textual que viaja al cliente TypeScript. */
    public String wire() {
        return wire;
    }

    /** {@code true} solo para {@link #AVAILABLE}: si no, el campo asociado viaja a {@code null}. */
    public boolean usable() {
        return usable;
    }

    /**
     * Si llevar al usuario a Ajustes puede cambiar el estado. Falso para lo que no depende de él:
     * no se ofrece un botón que no arregla nada.
     */
    public boolean actionable() {
        return this == REQUIRES_AUTHORIZATION || this == DENIED;
    }

    public static CapabilityState fromWire(String value) {
        for (CapabilityState state : values()) {
            if (state.wire.equalsIgnoreCase(value)) {
                return state;
            }
        }
        throw new IllegalArgumentException("estado de capacidad desconocido: " + value);
    }
}
