package com.phonelog.core.text;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Locale;

/**
 * Formato de valores para es-ES, idéntico al del cliente.
 *
 * <p>Este fichero es la mitad Java de un contrato de presentación: el motor emite textos
 * ({@code +428 MB}, {@code −4,6 GB}, {@code 5 h 03 min}) y el cliente los pinta tal cual. Las
 * pruebas de ambos lados comprueban <b>los mismos literales</b>; si uno cambia sin el otro, el
 * test falla (regla 3 de arquitectura).
 *
 * <p>Sin {@code Locale} del sistema: un teléfono configurado en otro idioma no debe cambiar los
 * separadores de la app.
 */
public final class Format {

    /** Texto único para un dato que no se pudo observar. Nunca se sustituye por cero. */
    public static final String NOT_AVAILABLE = "no disponible";

    /** Signo menos tipográfico real (U+2212), como en el prototipo. */
    public static final char MINUS = '\u2212';

    private static final String[] MONTHS = {
        "ENE", "FEB", "MAR", "ABR", "MAY", "JUN", "JUL", "AGO", "SEP", "OCT", "NOV", "DIC"
    };

    private static final String[] WEEKDAYS = {"LUN", "MAR", "MI\u00C9", "JUE", "VIE", "S\u00C1B", "DOM"};

    private static final String[] LONG_MONTHS = {
        "enero", "febrero", "marzo", "abril", "mayo", "junio",
        "julio", "agosto", "septiembre", "octubre", "noviembre", "diciembre"
    };

    private static final long GB = 1024L * 1024L * 1024L;
    private static final long MB = 1024L * 1024L;
    private static final long KB = 1024L;

    private Format() {
    }

    /**
     * Bytes legibles con la convención del prototipo:
     * {@code < 1 GB → MB sin decimales}, {@code ≥ 1 GB → GB con un decimal}.
     */
    public static String bytes(Long bytes) {
        if (bytes == null) {
            return NOT_AVAILABLE;
        }
        long abs = Math.abs(bytes);
        if (abs >= GB) {
            return number(abs / (double) GB, 1) + " GB";
        }
        if (abs >= MB) {
            return number(abs / (double) MB, 0) + " MB";
        }
        if (abs >= KB) {
            return number(abs / (double) KB, 0) + " KB";
        }
        return number(abs, 0) + " B";
    }

    /** Delta de bytes con signo: {@code +428 MB}, {@code −4,6 GB}, {@code sin cambios}. */
    public static String bytesDelta(Long bytes) {
        if (bytes == null) {
            return NOT_AVAILABLE;
        }
        if (bytes == 0L) {
            return "sin cambios";
        }
        return (bytes > 0 ? "+" : String.valueOf(MINUS)) + bytes(Math.abs(bytes));
    }

    /** Duración {@code 5 h 03 min} · {@code 47 min} · {@code 12 s}. */
    public static String duration(Long millis) {
        if (millis == null) {
            return NOT_AVAILABLE;
        }
        long totalSeconds = Math.round(Math.max(0L, millis) / 1000.0);
        long hours = totalSeconds / 3600;
        long minutes = (totalSeconds % 3600) / 60;
        if (hours > 0) {
            return hours + " h " + pad2(minutes) + " min";
        }
        if (minutes > 0) {
            return minutes + " min";
        }
        return totalSeconds + " s";
    }

    /** Duración abreviada sin unidad de minutos: {@code 5 h 03} (comparaciones). */
    public static String durationShort(Long millis) {
        if (millis == null) {
            return "\u2014";
        }
        long totalMinutes = Math.round(Math.max(0L, millis) / 60000.0);
        long hours = totalMinutes / 60;
        long minutes = totalMinutes % 60;
        return hours > 0 ? hours + " h " + pad2(minutes) : minutes + " min";
    }

    /** Porcentaje con signo: {@code +78%}, {@code −8%}, {@code 0%}. */
    public static String percentDelta(double ratio) {
        long pct = Math.round(ratio * 100);
        if (pct == 0) {
            return "0%";
        }
        return (pct > 0 ? "+" : String.valueOf(MINUS)) + Math.abs(pct) + "%";
    }

    /**
     * Por encima de este cambio relativo, el porcentaje deja de informar.
     *
     * Diez veces la referencia, es decir {@code +1000 %}. Sale de un caso real: una app con
     * mediana de uso de segundos pasó a 1 h 21 min y la pantalla mostró
     * <em>+65707 %</em>. Es aritméticamente correcto y completamente inútil — y, peor, hace
     * dudar del resto de cifras de la pantalla.
     */
    private static final double UNINFORMATIVE_RATIO = 10.0;

    /**
     * Variación relativa **solo cuando aporta algo**, o cadena vacía cuando no.
     *
     * Con una referencia diminuta el porcentaje se dispara sin decir nada que los valores
     * absolutos («habitual 0–65 min · ahora 1 h 21 min») no digan ya mejor. En ese caso se
     * calla, en lugar de rellenar con una cifra escandalosa.
     *
     * @return el porcentaje con signo, o {@code ""} si el cambio es demasiado grande para
     *     expresarlo en tanto por ciento
     */
    public static String deviationDelta(double ratio) {
        return Math.abs(ratio) >= UNINFORMATIVE_RATIO ? "" : percentDelta(ratio);
    }

    /**
     * Recorrido de una serie en minutos: {@code 36–58 min}; si no hay recorrido, un solo valor.
     */
    public static String rangeMinutes(long minMillis, long maxMillis) {
        long min = Math.round(minMillis / 60000.0);
        long max = Math.round(maxMillis / 60000.0);
        return min == max ? min + " min" : min + "\u2013" + max + " min";
    }

    /** Hora local {@code 20:17} (la hora no se rellena a dos dígitos, como el prototipo). */
    public static String clock(Instant instant, ZoneId zone) {
        if (instant == null) {
            return "\u2014";
        }
        ZonedDateTime local = instant.atZone(zone);
        return local.getHour() + ":" + pad2(local.getMinute());
    }

    /** {@code 13 AGO}. */
    public static String shortDate(Instant instant, ZoneId zone) {
        if (instant == null) {
            return "\u2014";
        }
        ZonedDateTime local = instant.atZone(zone);
        return local.getDayOfMonth() + " " + MONTHS[local.getMonthValue() - 1];
    }

    /** {@code MIÉ 13 AGO} (fiel al prototipo). */
    public static String dayStamp(Instant instant, ZoneId zone) {
        if (instant == null) {
            return "\u2014";
        }
        ZonedDateTime local = instant.atZone(zone);
        return WEEKDAYS[local.getDayOfWeek().getValue() - 1]
                + " "
                + local.getDayOfMonth()
                + " "
                + MONTHS[local.getMonthValue() - 1];
    }

    /** {@code 13 AGO · 19:40}, o {@code 8 AGO} si la hora no es fiable. */
    public static String observedAt(Instant instant, ZoneId zone, boolean withTime) {
        String date = shortDate(instant, zone);
        return withTime ? date + " \u00B7 " + clock(instant, zone) : date;
    }

    /** {@code 28 de julio}. */
    public static String longDate(Instant instant, ZoneId zone) {
        if (instant == null) {
            return "\u2014";
        }
        ZonedDateTime local = instant.atZone(zone);
        return local.getDayOfMonth() + " de " + LONG_MONTHS[local.getMonthValue() - 1];
    }

    /**
     * Número con separador de miles (punto) y decimales (coma).
     *
     * <p>Se construye a mano para no depender del {@code Locale} del dispositivo.
     */
    public static String number(double value, int decimals) {
        BigDecimal rounded =
                BigDecimal.valueOf(Math.abs(value)).setScale(decimals, RoundingMode.HALF_UP);
        String plain = rounded.toPlainString();
        int dot = plain.indexOf('.');
        String integerPart = dot < 0 ? plain : plain.substring(0, dot);
        String decimalPart = dot < 0 ? "" : plain.substring(dot + 1);
        StringBuilder grouped = new StringBuilder();
        for (int index = 0; index < integerPart.length(); index++) {
            if (index > 0 && (integerPart.length() - index) % 3 == 0) {
                grouped.append('.');
            }
            grouped.append(integerPart.charAt(index));
        }
        return decimalPart.isEmpty()
                ? grouped.toString()
                : grouped.append(',').append(decimalPart).toString();
    }

    private static String pad2(long value) {
        return String.format(Locale.ROOT, "%02d", value);
    }
}
