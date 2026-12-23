package com.phonelog.core.support;

import com.phonelog.core.model.AppEntry;
import com.phonelog.core.model.BatteryInfo;
import com.phonelog.core.model.Capabilities;
import com.phonelog.core.model.Confidence;
import com.phonelog.core.model.DeviceState;
import com.phonelog.core.model.MemoryInfo;
import com.phonelog.core.model.Observation;
import com.phonelog.core.model.PackageVisibility;
import com.phonelog.core.model.Snapshot;
import com.phonelog.core.model.StorageInfo;

import java.time.Instant;
import java.util.List;

/**
 * Capturas sintéticas para las pruebas del motor.
 *
 * <p>Zona fija UTC: las bandejas temporales dependen de la zona horaria y un test que cambie de
 * resultado según dónde se ejecute no es un test.
 */
public final class Fixtures {

    public static final long KB = 1024L;
    public static final long MB = 1024L * KB;
    public static final long GB = 1024L * MB;
    public static final long MINUTE = 60_000L;

    /** Momento de referencia de las pruebas: un jueves a mediodía UTC. */
    public static final Instant NOW = Instant.parse("2026-08-13T12:00:00Z");

    private Fixtures() {
    }

    public static Instant daysBefore(int days) {
        return NOW.minusSeconds(days * 86400L);
    }

    public static AppSpec app(String packageName, String label) {
        return new AppSpec(packageName, label);
    }

    public static Snapshot snapshot(
            String id, Instant capturedAt, boolean usageAccess, List<AppEntry> apps, Long freeBytes) {
        return new Snapshot(
                "1.0",
                id,
                capturedAt,
                new DeviceState(
                        "Google",
                        "Pixel 8",
                        "15",
                        35,
                        "2026-08-05",
                        new StorageInfo(128 * GB, freeBytes),
                        new MemoryInfo((long) (7.6 * GB), null, false),
                        new BatteryInfo(62, false, null)),
                new Capabilities(usageAccess, usageAccess, PackageVisibility.FILTERED),
                apps,
                List.of(new Observation(
                        "device.storage.freeBytes", "StatFs", Confidence.ALTA, "Medición directa.")));
    }

    /** Constructor de apps: en las pruebas casi nunca se rellenan todos los campos. */
    public static final class AppSpec {

        private final String packageName;
        private final String label;
        private String versionName = "1.0";
        private Long versionCode = 100L;
        private Instant firstInstallTime;
        private Instant lastUpdateTime;
        private Long storageBytes;
        private Long dataBytes;
        private Long cacheBytes;
        private Long foregroundMillis;
        private Instant lastTimeUsed;

        private AppSpec(String packageName, String label) {
            this.packageName = packageName;
            this.label = label;
        }

        public AppSpec version(String versionName, long versionCode) {
            this.versionName = versionName;
            this.versionCode = versionCode;
            return this;
        }

        public AppSpec withoutVersion() {
            this.versionName = null;
            this.versionCode = null;
            return this;
        }

        public AppSpec installTime(int daysAgo) {
            this.firstInstallTime = daysBefore(daysAgo);
            return this;
        }

        public AppSpec installTime(Instant instant) {
            this.firstInstallTime = instant;
            return this;
        }

        public AppSpec updateTime(int daysAgo) {
            this.lastUpdateTime = daysBefore(daysAgo);
            return this;
        }

        public AppSpec updateTime(Instant instant) {
            this.lastUpdateTime = instant;
            return this;
        }

        public AppSpec storage(long bytes) {
            this.storageBytes = bytes;
            this.dataBytes = Math.round(bytes * 0.62);
            this.cacheBytes = Math.round(bytes * 0.14);
            return this;
        }

        public AppSpec withoutStorage() {
            this.storageBytes = null;
            this.dataBytes = null;
            this.cacheBytes = null;
            return this;
        }

        public AppSpec usage(long millis) {
            this.foregroundMillis = millis;
            this.lastTimeUsed = NOW;
            return this;
        }

        public AppSpec withoutUsage() {
            this.foregroundMillis = null;
            this.lastTimeUsed = null;
            return this;
        }

        public AppEntry build() {
            return new AppEntry(
                    packageName,
                    label,
                    versionName,
                    versionCode,
                    firstInstallTime,
                    lastUpdateTime,
                    storageBytes,
                    dataBytes,
                    cacheBytes,
                    foregroundMillis,
                    lastTimeUsed);
        }
    }
}
