package com.phonelog.core.diff;

import java.util.EnumMap;
import java.util.Map;

/**
 * Glifo de cada tipo de cambio.
 *
 * <p>Los eligió el prototipo visual y forman parte de la identidad del producto: la línea
 * temporal se lee por forma antes que por texto.
 */
public final class Glyphs {

    private static final Map<ChangeKind, String> BY_KIND = new EnumMap<>(ChangeKind.class);

    static {
        BY_KIND.put(ChangeKind.APP_USAGE_CHANGED, "\u25D4");
        BY_KIND.put(ChangeKind.APP_STORAGE_CHANGED, "\u25A4");
        BY_KIND.put(ChangeKind.APP_INSTALLED, "\uFF0B");
        BY_KIND.put(ChangeKind.APP_UPDATED, "\u21BB");
        BY_KIND.put(ChangeKind.DEVICE_STORAGE_CHANGED, "\u25BD");
        BY_KIND.put(ChangeKind.APP_REMOVED, "\u2212");
        BY_KIND.put(ChangeKind.USAGE_PERMISSION_CHANGED, "\u25C7");
    }

    private Glyphs() {
    }

    public static String of(ChangeKind kind) {
        String glyph = BY_KIND.get(kind);
        if (glyph == null) {
            throw new IllegalStateException("sin glifo para " + kind);
        }
        return glyph;
    }
}
