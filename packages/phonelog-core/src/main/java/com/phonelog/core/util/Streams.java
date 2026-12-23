package com.phonelog.core.util;

import java.util.Collections;
import java.util.List;
import java.util.stream.Collector;
import java.util.stream.Collectors;

/**
 * Colectores que funcionan en el mínimo de Android de la app (API 26).
 *
 * <p>{@code Stream.toList()} es Java 16 y en Android solo existe desde API 34: en Android 8 a 13
 * lanza {@code NoSuchMethodError}. D8 no lo desugariza sin {@code coreLibraryDesugaring}, y el
 * núcleo viaja en el APK como código fuente, así que se usa este colector en su lugar.
 */
public final class Streams {
    private Streams() {
    }

    /** Lo mismo que {@code Stream.toList()}: lista inmutable, en orden, que admite {@code null}. */
    public static <T> Collector<T, ?, List<T>> toList() {
        return Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList);
    }
}
