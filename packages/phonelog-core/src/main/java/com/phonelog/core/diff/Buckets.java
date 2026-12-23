package com.phonelog.core.diff;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * Bandejas temporales: la regla de "hoy", "ayer" y "esta semana".
 *
 * <p>Se cuentan <b>días de calendario locales</b>, no horas transcurridas: un cambio de las 23:50
 * visto a las 00:10 ocurrió <i>ayer</i>, aunque hayan pasado veinte minutos. La misma regla se
 * aplica en el cliente cuando la bandeja no viene dada.
 */
public final class Buckets {

    /** Días que abarca la bandeja "esta semana". */
    public static final int WEEK_DAYS = 7;

    private Buckets() {
    }

    /** Días de calendario entre dos instantes, en la zona indicada. */
    public static int daysBetween(Instant at, Instant reference, ZoneId zone) {
        Objects.requireNonNull(at, "at");
        Objects.requireNonNull(reference, "reference");
        Objects.requireNonNull(zone, "zone");
        LocalDate from = at.atZone(zone).toLocalDate();
        LocalDate to = reference.atZone(zone).toLocalDate();
        return (int) ChronoUnit.DAYS.between(from, to);
    }

    /**
     * Bandeja de un cambio observado en {@code at}, tomando {@code reference} como "ahora".
     *
     * <p>Un instante futuro respecto a la referencia se trata como {@link TimeBucket#HOY}: el reloj
     * del dispositivo no es una fuente fiable y la app no debe ocultar un dato por eso.
     */
    public static TimeBucket of(Instant at, Instant reference, ZoneId zone) {
        int days = daysBetween(at, reference, zone);
        if (days <= 0) {
            return TimeBucket.HOY;
        }
        if (days == 1) {
            return TimeBucket.AYER;
        }
        if (days <= WEEK_DAYS) {
            return TimeBucket.ESTA_SEMANA;
        }
        return TimeBucket.ANTES;
    }

    /** Bandeja en la zona horaria por defecto del dispositivo. */
    public static TimeBucket of(Instant at, Instant reference) {
        return of(at, reference, ZoneId.systemDefault());
    }
}
