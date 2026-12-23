package com.phonelog.core.model;

/**
 * Almacenamiento del dispositivo en el instante de la captura ({@code StatFs}).
 *
 * <p>{@code null} en un campo significa <b>no observable</b>, nunca cero.
 */
public record StorageInfo(long totalBytes, Long freeBytes) {
}
