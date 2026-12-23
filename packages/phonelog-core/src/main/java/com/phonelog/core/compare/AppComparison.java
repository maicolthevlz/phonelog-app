package com.phonelog.core.compare;

import com.phonelog.core.model.AppEntry;

import java.util.List;
import java.util.Objects;

/**
 * Qué pasó con las aplicaciones entre dos momentos.
 *
 * <p>La distinción importante está en {@link #disappeared()}: una app que ya no figura en el
 * inventario <b>no</b> es necesariamente una app desinstalada. Desde Android 11, el sistema filtra
 * qué paquetes ve PHONELOG, así que una app puede salir de la lista por un cambio de visibilidad.
 * Por eso hay dos listas y no una llamada "desinstaladas".
 *
 * @param installed apps presentes al final que no estaban al principio, con fecha de instalación
 *     que confirma que son nuevas
 * @param disappeared apps que estaban y ya no figuran, sin afirmar que se desinstalaron
 * @param updated apps cuyo {@code versionCode} subió
 * @param grew apps cuyo tamaño creció por encima del umbral
 * @param shrank apps cuyo tamaño bajó por encima del umbral
 */
public record AppComparison(
        List<AppEntry> installed,
        List<AppEntry> disappeared,
        List<AppUpdate> updated,
        List<AppSizeChange> grew,
        List<AppSizeChange> shrank) {

    public AppComparison {
        installed = installed == null ? List.of() : List.copyOf(installed);
        disappeared = disappeared == null ? List.of() : List.copyOf(disappeared);
        updated = updated == null ? List.of() : List.copyOf(updated);
        grew = grew == null ? List.of() : List.copyOf(grew);
        shrank = shrank == null ? List.of() : List.copyOf(shrank);
    }

    public static AppComparison empty() {
        return new AppComparison(List.of(), List.of(), List.of(), List.of(), List.of());
    }

    public boolean hasChanges() {
        return !installed.isEmpty()
                || !disappeared.isEmpty()
                || !updated.isEmpty()
                || !grew.isEmpty()
                || !shrank.isEmpty();
    }

    /** Una actualización observada: el sistema declaró una versión nueva. */
    public record AppUpdate(AppEntry before, AppEntry after) {

        public AppUpdate {
            Objects.requireNonNull(before, "before");
            Objects.requireNonNull(after, "after");
        }

        public String packageName() {
            return after.packageName();
        }

        public String label() {
            return after.label();
        }

        /** Texto «1.2.3 → 1.3.0», o solo la versión final si no se conocía la anterior. */
        public String versionTransition() {
            String from = before.versionName();
            String to = after.versionName();
            if (to == null) {
                return com.phonelog.core.text.Format.NOT_AVAILABLE;
            }
            return from == null ? to : from + " → " + to;
        }
    }

    /**
     * Variación de tamaño de una app.
     *
     * @param deltaBytes positivo si creció
     */
    public record AppSizeChange(AppEntry before, AppEntry after, long deltaBytes) {

        public AppSizeChange {
            Objects.requireNonNull(after, "after");
        }

        public String packageName() {
            return after.packageName();
        }

        public String label() {
            return after.label();
        }

        public String deltaLabel() {
            return com.phonelog.core.text.Format.bytesDelta(deltaBytes);
        }
    }
}
