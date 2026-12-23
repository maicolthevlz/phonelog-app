package com.phonelog.core.model;

/**
 * Batería ({@code BatteryManager}).
 *
 * @param cycleCount ciclos de carga; API 34+ y {@code null} si el dispositivo no lo expone.
 */
public record BatteryInfo(Integer levelPercent, Boolean charging, Integer cycleCount) {
}
