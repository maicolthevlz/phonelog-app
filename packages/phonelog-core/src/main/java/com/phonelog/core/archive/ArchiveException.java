package com.phonelog.core.archive;

import java.io.IOException;

/** Un archivo que no se puede leer, con el motivo declarado para poder explicarlo. */
public final class ArchiveException extends IOException {

    private static final long serialVersionUID = 1L;

    public enum Reason {
        /** No es un Life Archive, o es de un formato que esta versión no conoce. */
        NOT_AN_ARCHIVE,
        /** Está cifrado y no se dio contraseña. */
        PASSWORD_REQUIRED,
        /** La contraseña no es esa, o el principio del archivo está dañado: no se distinguen. */
        WRONG_PASSWORD,
        /** Cortado, alterado o con un contenido imposible. */
        CORRUPT
    }

    private final Reason reason;

    public ArchiveException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public ArchiveException(Reason reason, String message, Throwable cause) {
        super(message, cause);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
