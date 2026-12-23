package com.phonelog.core.model;

/**
 * Procedencia declarada de una familia de datos dentro de un snapshot.
 *
 * <p>Un dato sin origen y sin confianza no se muestra: la interfaz pinta lo que declara este
 * registro, sin inventar procedencia.
 *
 * @param note matiz humano sobre el límite del dato (por ejemplo, que el almacenamiento por
 *     app es un agregado por intervalos y no tiene instante exacto)
 */
public record Observation(String field, String source, Confidence confidence, String note) {
}
