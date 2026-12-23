package com.phonelog.core.export;

import com.phonelog.core.diff.ChangeEvent;
import com.phonelog.core.model.AppEntry;
import com.phonelog.core.model.Snapshot;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;

/**
 * Exportación del historial a JSON y CSV.
 *
 * <p>Vive en el núcleo y no en Android por una razón concreta: el JSON que exporta el teléfono
 * es el mismo que ingiere el workbench, y el formato lo define el contrato
 * ({@code bundle.schema.json}), no la plataforma. Escribirlo dos veces sería tener dos
 * formatos que se parecen.
 *
 * <p>El escritor de JSON es manual y mínimo a propósito: el núcleo no tiene dependencias, y
 * añadir Jackson o Gson para producir un documento de forma conocida no se paga.
 *
 * <p><b>Todo queda en el dispositivo.</b> Esta clase produce texto; quién lo escribe y dónde
 * lo decide el usuario a través del selector de ficheros de Android. No hay subida, ni
 * servidor, ni destino por defecto fuera del almacenamiento que el usuario elija.
 */
public final class Exporter {

    private static final DateTimeFormatter ISO =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'").withZone(ZoneOffset.UTC);

    private Exporter() {
    }

    /**
     * El bundle completo: capturas más cambios, en el formato del contrato.
     *
     * @param exportedAt instante de la exportación, que se declara en el documento
     */
    public static String toJson(List<Snapshot> snapshots, List<ChangeEvent> changes, Instant exportedAt) {
        Objects.requireNonNull(exportedAt, "exportedAt");
        List<Snapshot> history = snapshots == null ? List.of() : snapshots;
        List<ChangeEvent> events = changes == null ? List.of() : changes;

        StringBuilder json = new StringBuilder(1024);
        json.append("{\"schemaVersion\":\"1.0\"");
        json.append(",\"exportedAt\":").append(quote(ISO.format(exportedAt)));
        json.append(",\"snapshots\":[");
        for (int index = 0; index < history.size(); index++) {
            if (index > 0) {
                json.append(',');
            }
            appendSnapshot(json, history.get(index));
        }
        json.append("],\"changes\":[");
        for (int index = 0; index < events.size(); index++) {
            if (index > 0) {
                json.append(',');
            }
            appendChange(json, events.get(index));
        }
        json.append("]}");
        return json.toString();
    }

    /** Una captura suelta, con el mismo formato que dentro de {@link #toJson}. */
    public static String snapshotJson(Snapshot snapshot) {
        StringBuilder json = new StringBuilder(16 * 1024);
        appendSnapshot(json, snapshot);
        return json.toString();
    }

    /** Un cambio suelto, con el mismo formato que dentro de {@link #toJson}. */
    public static String changeJson(ChangeEvent event) {
        StringBuilder json = new StringBuilder(512);
        appendChange(json, event);
        return json.toString();
    }

    private static void appendSnapshot(StringBuilder json, Snapshot snapshot) {
        json.append("{\"schemaVersion\":").append(quote(snapshot.schemaVersion()));
        json.append(",\"id\":").append(quote(snapshot.id()));
        json.append(",\"capturedAt\":").append(quote(ISO.format(snapshot.capturedAt())));

        json.append(",\"device\":");
        if (snapshot.device() == null) {
            json.append("null");
        } else {
            var device = snapshot.device();
            json.append('{');
            json.append("\"manufacturer\":").append(quote(device.manufacturer()));
            json.append(",\"model\":").append(quote(device.model()));
            json.append(",\"androidRelease\":").append(quote(device.androidRelease()));
            json.append(",\"sdkInt\":").append(number(device.sdkInt()));
            json.append(",\"securityPatch\":").append(quote(device.securityPatch()));
            json.append(",\"storage\":");
            if (device.storage() == null) {
                json.append("null");
            } else {
                json.append("{\"totalBytes\":").append(number(device.storage().totalBytes()))
                        .append(",\"freeBytes\":").append(number(device.storage().freeBytes()))
                        .append('}');
            }
            json.append(",\"memory\":");
            if (device.memory() == null) {
                json.append("null");
            } else {
                json.append("{\"totalBytes\":").append(number(device.memory().totalBytes()))
                        .append(",\"availBytes\":").append(number(device.memory().availBytes()))
                        .append(",\"lowMemory\":").append(device.memory().lowMemory())
                        .append('}');
            }
            json.append(",\"battery\":");
            if (device.battery() == null) {
                json.append("null");
            } else {
                json.append("{\"levelPercent\":").append(number(device.battery().levelPercent()))
                        .append(",\"charging\":").append(device.battery().charging())
                        .append(",\"cycleCount\":").append(number(device.battery().cycleCount()))
                        .append('}');
            }
            json.append('}');
        }

        json.append(",\"capabilities\":");
        if (snapshot.capabilities() == null) {
            json.append("null");
        } else {
            json.append("{\"usageAccess\":").append(snapshot.capabilities().usageAccess())
                    .append(",\"appStorageStats\":").append(snapshot.capabilities().appStorageStats())
                    .append(",\"packageVisibility\":")
                    .append(quote(snapshot.capabilities().packageVisibility().wire()))
                    .append('}');
        }

        json.append(",\"apps\":[");
        List<AppEntry> apps = snapshot.apps();
        for (int index = 0; index < apps.size(); index++) {
            if (index > 0) {
                json.append(',');
            }
            AppEntry app = apps.get(index);
            json.append("{\"packageName\":").append(quote(app.packageName()));
            json.append(",\"label\":").append(quote(app.label()));
            json.append(",\"versionName\":").append(quote(app.versionName()));
            json.append(",\"versionCode\":").append(number(app.versionCode()));
            json.append(",\"firstInstallTime\":").append(instant(app.firstInstallTime()));
            json.append(",\"lastUpdateTime\":").append(instant(app.lastUpdateTime()));
            json.append(",\"storageBytes\":").append(number(app.storageBytes()));
            json.append(",\"dataBytes\":").append(number(app.dataBytes()));
            json.append(",\"cacheBytes\":").append(number(app.cacheBytes()));
            json.append(",\"foregroundMillis\":").append(number(app.foregroundMillis()));
            json.append(",\"lastTimeUsed\":").append(instant(app.lastTimeUsed()));
            json.append('}');
        }

        json.append("],\"observations\":[");
        var observations = snapshot.observations();
        for (int index = 0; index < observations.size(); index++) {
            if (index > 0) {
                json.append(',');
            }
            var observation = observations.get(index);
            json.append("{\"field\":").append(quote(observation.field()));
            json.append(",\"source\":").append(quote(observation.source()));
            json.append(",\"confidence\":").append(quote(observation.confidence().wire()));
            json.append(",\"note\":").append(quote(observation.note()));
            json.append('}');
        }
        json.append("]}");
    }

    private static void appendChange(StringBuilder json, ChangeEvent event) {
        json.append("{\"id\":").append(quote(event.id()));
        json.append(",\"kind\":").append(quote(event.kind().name()));
        json.append(",\"at\":").append(quote(ISO.format(event.at())));
        json.append(",\"bucket\":").append(quote(event.bucket().wire()));
        json.append(",\"title\":").append(quote(event.title()));
        json.append(",\"delta\":").append(quote(event.delta()));
        json.append(",\"magnitude\":").append(event.magnitude());
        json.append(",\"sub\":").append(quote(event.sub()));
        json.append(",\"note\":").append(quote(event.note()));
        json.append(",\"confidence\":").append(quote(event.confidence().wire()));
        json.append(",\"source\":").append(quote(event.source()));
        json.append(",\"packageName\":").append(quote(event.packageName()));
        json.append(",\"window\":");
        if (event.window() == null) {
            json.append("null");
        } else {
            json.append("{\"from\":").append(quote(ISO.format(event.window().from())))
                    .append(",\"to\":").append(quote(ISO.format(event.window().to())))
                    .append('}');
        }
        json.append(",\"meta\":[");
        var meta = event.meta();
        for (int index = 0; index < meta.size(); index++) {
            if (index > 0) {
                json.append(',');
            }
            json.append("{\"k\":").append(quote(meta.get(index).k()))
                    .append(",\"v\":").append(quote(meta.get(index).v()))
                    .append('}');
        }
        json.append("]}");
    }

    /**
     * Serie de almacenamiento y uso por app y captura, en CSV.
     *
     * <p>CSV porque este corte concreto — una fila por (captura, app) — es lo que se abre en
     * una hoja de cálculo para mirar una tendencia, y es el único caso donde el formato tabular
     * gana al JSON. El resto del historial no es tabular y exportarlo así obligaría a aplanar
     * datos anidados, perdiendo información.
     *
     * <p>Separador coma y números sin formato local: un CSV con decimales en coma y separador
     * coma es ambiguo. El formateo en es-ES es cosa de la interfaz, no del fichero.
     */
    public static String appsToCsv(List<Snapshot> snapshots) {
        StringBuilder csv = new StringBuilder(512);
        csv.append("capturedAt,snapshotId,packageName,label,versionName,versionCode,")
                .append("storageBytes,dataBytes,cacheBytes,foregroundMillis,lastUpdateTime\n");
        if (snapshots == null) {
            return csv.toString();
        }
        for (Snapshot snapshot : snapshots) {
            String capturedAt = ISO.format(snapshot.capturedAt());
            for (AppEntry app : snapshot.apps()) {
                csv.append(capturedAt).append(',');
                csv.append(csv(snapshot.id())).append(',');
                csv.append(csv(app.packageName())).append(',');
                csv.append(csv(app.label())).append(',');
                csv.append(csv(app.versionName())).append(',');
                csv.append(app.versionCode() == null ? "" : app.versionCode()).append(',');
                csv.append(app.storageBytes() == null ? "" : app.storageBytes()).append(',');
                csv.append(app.dataBytes() == null ? "" : app.dataBytes()).append(',');
                csv.append(app.cacheBytes() == null ? "" : app.cacheBytes()).append(',');
                csv.append(app.foregroundMillis() == null ? "" : app.foregroundMillis()).append(',');
                csv.append(app.lastUpdateTime() == null ? "" : ISO.format(app.lastUpdateTime()));
                csv.append('\n');
            }
        }
        return csv.toString();
    }

    /** Un cambio por fila: lo que se revisa en una hoja de cálculo. */
    public static String changesToCsv(List<ChangeEvent> changes) {
        StringBuilder csv = new StringBuilder(512);
        csv.append("at,kind,bucket,packageName,title,delta,magnitude,confidence,source\n");
        if (changes == null) {
            return csv.toString();
        }
        for (ChangeEvent event : changes) {
            csv.append(ISO.format(event.at())).append(',');
            csv.append(event.kind().name()).append(',');
            csv.append(csv(event.bucket().wire())).append(',');
            csv.append(csv(event.packageName())).append(',');
            csv.append(csv(event.title())).append(',');
            csv.append(csv(event.delta())).append(',');
            csv.append(event.magnitude()).append(',');
            csv.append(event.confidence().wire()).append(',');
            csv.append(csv(event.source()));
            csv.append('\n');
        }
        return csv.toString();
    }

    /**
     * Celda CSV: se entrecomilla si contiene coma, comilla o salto de línea, y las comillas se
     * duplican (RFC 4180). Un nombre de app con una coma no debe partir la fila.
     */
    private static String csv(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        boolean needsQuotes = value.indexOf(',') >= 0
                || value.indexOf('"') >= 0
                || value.indexOf('\n') >= 0
                || value.indexOf('\r') >= 0;
        if (!needsQuotes) {
            return value;
        }
        return '"' + value.replace("\"", "\"\"") + '"';
    }

    /** `null` se escribe como `null` literal, nunca como cadena vacía ni como cero. */
    private static String quote(String value) {
        if (value == null) {
            return "null";
        }
        StringBuilder escaped = new StringBuilder(value.length() + 2);
        escaped.append('"');
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            switch (character) {
                case '"' -> escaped.append("\\\"");
                case '\\' -> escaped.append("\\\\");
                case '\n' -> escaped.append("\\n");
                case '\r' -> escaped.append("\\r");
                case '\t' -> escaped.append("\\t");
                default -> {
                    if (character < 0x20) {
                        escaped.append(String.format("\\u%04x", (int) character));
                    } else {
                        escaped.append(character);
                    }
                }
            }
        }
        return escaped.append('"').toString();
    }

    private static String number(Number value) {
        return value == null ? "null" : value.toString();
    }

    private static String instant(Instant value) {
        return value == null ? "null" : quote(ISO.format(value));
    }
}
