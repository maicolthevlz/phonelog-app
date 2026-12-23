package com.phonelog.core.diff;

import com.phonelog.core.model.Confidence;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Un cambio observado entre dos capturas, listo para presentar.
 *
 * <p>El cliente <b>no</b> detecta cambios ni redacta sus consecuencias: recibe este registro y lo
 * presenta. Por eso el evento viaja con su texto ya en español, su origen declarado y su
 * confianza (principio P3 del diseño).
 *
 * @param id identificador estable y reproducible (mismo par de capturas → mismo id)
 * @param magnitude 1–3; decide el peso visual (3 = acento latón en la línea temporal)
 * @param delta variación ya formateada en es-ES ({@code +428 MB}, {@code nueva}, {@code 374.0})
 * @param packageName paquete afectado, o {@code null} si el cambio es del dispositivo
 * @param window ventana de observación en los cambios agregados, o {@code null} si es puntual
 */
public record ChangeEvent(
        String id,
        ChangeKind kind,
        Instant at,
        TimeBucket bucket,
        String title,
        String delta,
        int magnitude,
        String sub,
        String note,
        Confidence confidence,
        String source,
        List<MetaEntry> meta,
        String packageName,
        ObservationWindow window) {

    public ChangeEvent {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(at, "at");
        Objects.requireNonNull(bucket, "bucket");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(delta, "delta");
        if (magnitude < 1 || magnitude > 3) {
            throw new IllegalArgumentException("magnitud fuera de rango: " + magnitude);
        }
        Objects.requireNonNull(confidence, "confidence");
        Objects.requireNonNull(source, "source");
        meta = meta == null ? List.of() : List.copyOf(meta);
    }

    /** Etiqueta técnica visible, fiel al prototipo ({@code APP_INSTALLED}). */
    public String tag() {
        return kind.name();
    }

    /** Glifo del tipo de cambio (identidad visual del prototipo). */
    public String glyph() {
        return Glyphs.of(kind);
    }

    public Optional<ObservationWindow> observationWindow() {
        return Optional.ofNullable(window);
    }

    public Optional<String> affectedPackage() {
        return Optional.ofNullable(packageName);
    }

    public static Builder builder(ChangeKind kind, Instant at, TimeBucket bucket) {
        return new Builder(kind, at, bucket);
    }

    /** Construcción paso a paso: un evento tiene catorce campos y no todos aplican siempre. */
    public static final class Builder {
        private final ChangeKind kind;
        private final Instant at;
        private final TimeBucket bucket;
        private String id;
        private String title = "";
        private String delta = "";
        private int magnitude = 1;
        private String sub;
        private String note;
        private Confidence confidence = Confidence.MEDIA;
        private String source = "";
        private List<MetaEntry> meta = List.of();
        private String packageName;
        private ObservationWindow window;

        private Builder(ChangeKind kind, Instant at, TimeBucket bucket) {
            this.kind = kind;
            this.at = at;
            this.bucket = bucket;
        }

        public Builder id(String value) {
            this.id = value;
            return this;
        }

        public Builder title(String value) {
            this.title = value;
            return this;
        }

        public Builder delta(String value) {
            this.delta = value == null ? "" : value;
            return this;
        }

        public Builder magnitude(int value) {
            this.magnitude = value;
            return this;
        }

        public Builder sub(String value) {
            this.sub = value;
            return this;
        }

        public Builder note(String value) {
            this.note = value;
            return this;
        }

        public Builder confidence(Confidence value) {
            this.confidence = value;
            return this;
        }

        public Builder source(String value) {
            this.source = value;
            return this;
        }

        public Builder meta(List<MetaEntry> value) {
            this.meta = value;
            return this;
        }

        public Builder packageName(String value) {
            this.packageName = value;
            return this;
        }

        public Builder window(ObservationWindow value) {
            this.window = value;
            return this;
        }

        public ChangeEvent build() {
            return new ChangeEvent(
                    id,
                    kind,
                    at,
                    bucket,
                    title,
                    delta,
                    magnitude,
                    sub,
                    note,
                    confidence,
                    source,
                    meta,
                    packageName,
                    window);
        }
    }
}
