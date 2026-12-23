package com.phonelog.core.model;

/** Memoria del dispositivo ({@code ActivityManager.MemoryInfo}). */
public record MemoryInfo(long totalBytes, Long availBytes, Boolean lowMemory) {
}
