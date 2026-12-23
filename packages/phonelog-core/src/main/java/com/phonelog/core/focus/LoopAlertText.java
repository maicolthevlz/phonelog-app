package com.phonelog.core.focus;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/** Texto de la notificación de un bucle, en el mismo tono que la pantalla Bucles. */
public final class LoopAlertText {

    /** Cuántas apps se nombran como mucho; el resto se resume como «y N más». */
    static final int MAX_NAMED_APPS = 3;

    private LoopAlertText() {}

    public static String title() {
        return "Llevas un rato saltando entre apps";
    }

    /**
     * Por ejemplo «11 saltos entre Instagram, TikTok y WhatsApp en 5 min».
     *
     * @param labelOf nombre visible de un paquete; si devuelve {@code null} o vacío se usa el paquete
     */
    public static String body(DistractionLoop loop, Function<String, String> labelOf) {
        Objects.requireNonNull(loop, "loop");
        Objects.requireNonNull(labelOf, "labelOf");
        List<String> names = new ArrayList<>();
        for (DistractionLoop.AppVisits app : loop.apps()) {
            String label = labelOf.apply(app.packageName());
            names.add(label == null || label.isBlank() ? app.packageName() : label.strip());
        }
        return loop.hops() + " saltos entre " + join(names) + " en " + minutes(loop.durationMillis());
    }

    static String join(List<String> names) {
        if (names.isEmpty()) {
            return "varias apps";
        }
        List<String> shown = names.size() > MAX_NAMED_APPS ? names.subList(0, MAX_NAMED_APPS) : names;
        int rest = names.size() - shown.size();
        if (rest > 0) {
            return String.join(", ", shown) + " y " + rest + " más";
        }
        if (shown.size() == 1) {
            return shown.get(0);
        }
        return String.join(", ", shown.subList(0, shown.size() - 1)) + " y " + shown.get(shown.size() - 1);
    }

    static String minutes(long millis) {
        long minutes = Math.max(1, Math.round(millis / (double) Duration.ofMinutes(1).toMillis()));
        return minutes + " min";
    }
}
