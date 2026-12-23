package com.phonelog.core.compare;

import com.phonelog.core.text.Format;

import java.util.List;
import java.util.Objects;

/**
 * Comparación de tiempo de uso entre dos momentos.
 *
 * <p>Aquí hay una trampa que esta clase existe para no pisar: el uso que guarda una captura es el
 * de la ventana <i>desde la captura anterior</i>, no un total acumulado. Restar el uso de dos
 * capturas no da "el uso del tramo"; da la diferencia entre dos ventanas de longitud distinta,
 * que no significa nada.
 *
 * <p>Lo correcto, y lo que hace el motor, es <b>sumar</b> el uso de todas las capturas del tramo.
 * Y como las capturas pueden faltar, el resultado declara sobre cuántas se calculó.
 *
 * @param totalMillis uso sumado en el tramo, o {@code null} si no es observable
 * @param snapshotsCounted capturas del tramo que aportaron datos de uso
 * @param snapshotsInRange capturas del tramo en total
 * @param perApp uso por aplicación dentro del tramo, de mayor a menor
 * @param unavailableReason por qué no hay datos, cuando no los hay
 */
public record UsageComparison(
        Long totalMillis,
        int snapshotsCounted,
        int snapshotsInRange,
        List<AppUsage> perApp,
        String unavailableReason) {

    public UsageComparison {
        perApp = perApp == null ? List.of() : List.copyOf(perApp);
    }

    /** Sin permiso, o sin ninguna captura con datos de uso. */
    public static UsageComparison notObservable(String reason) {
        return new UsageComparison(null, 0, 0, List.of(), reason);
    }

    public boolean observable() {
        return totalMillis != null;
    }

    public boolean changed() {
        return totalMillis != null && totalMillis > 0L;
    }

    /** Si el tramo se midió entero o solo en parte. */
    public boolean complete() {
        return observable() && snapshotsInRange > 0 && snapshotsCounted == snapshotsInRange;
    }

    public String totalLabel() {
        return totalMillis == null ? Format.NOT_AVAILABLE : Format.duration(totalMillis);
    }

    /**
     * Uso de una app en el tramo.
     *
     * @param millis suma del tiempo en primer plano observado
     * @param windows cuántas ventanas de captura aportaron a esa suma
     */
    public record AppUsage(String packageName, String label, long millis, int windows) {

        public AppUsage {
            Objects.requireNonNull(packageName, "packageName");
            label = label == null ? packageName : label;
        }

        public String label() {
            return label;
        }

        public String millisLabel() {
            return Format.duration(millis);
        }
    }
}
