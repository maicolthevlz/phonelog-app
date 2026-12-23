package com.phonelog.core.diff;

/**
 * Par clave/valor que acompaña a un cambio (`ORIGEN`, `OBSERVADO`, `ENTRE`, `CONFIANZA`…).
 *
 * <p>Es la parte visible de la trazabilidad: la interfaz muestra la procedencia tal y como llega,
 * sin reconstruirla.
 */
public record MetaEntry(String k, String v) {
}
