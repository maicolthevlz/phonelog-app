package com.phonelog.core.insight;

import com.phonelog.core.model.Confidence;

import java.time.Instant;
import java.util.Objects;

/**
 * Una observación estadística lista para presentar.
 *
 * <p>Viaja con el tamaño de la muestra y el recorrido habitual porque son parte del dato: una
 * desviación medida contra cuatro capturas y otra medida contra cuarenta no merecen la misma
 * confianza, y la interfaz debe poder decirlo.
 *
 * @param id identificador estable: los mismos datos producen el mismo id (sin duplicados al
 *     recalcular)
 * @param title frase principal, ya en español
 * @param detail el soporte numérico de la frase («habitual 1,2–1,4 GB · ahora 1,9 GB»)
 * @param packageName app implicada, o {@code null} si la observación es del dispositivo
 * @param deviationRatio desviación relativa frente al recorrido habitual (0,5 = 50 % por encima)
 * @param sampleCount capturas que formaron la línea base; nunca menor que el mínimo exigido
 * @param magnitude 1–3, el mismo peso visual que usan los cambios
 */
public record Insight(
        String id,
        InsightKind kind,
        Instant at,
        String title,
        String detail,
        String packageName,
        double deviationRatio,
        int sampleCount,
        Confidence confidence,
        int magnitude) {

    public Insight {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(at, "at");
        title = title == null ? "" : title;
        detail = detail == null ? "" : detail;
        Objects.requireNonNull(confidence, "confidence");
        if (magnitude < 1 || magnitude > 3) {
            throw new IllegalArgumentException("magnitud fuera de rango: " + magnitude);
        }
        if (sampleCount < 0) {
            throw new IllegalArgumentException("muestra negativa: " + sampleCount);
        }
    }

    public boolean aboutApp() {
        return packageName != null;
    }
}
