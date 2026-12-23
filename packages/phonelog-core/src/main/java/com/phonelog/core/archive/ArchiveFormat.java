package com.phonelog.core.archive;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Life Archive, versión 2.
 *
 * <pre>
 * cabecera   "PHLGARC2"  · 1 byte de opciones (bit 0 = cifrado)
 *            si va cifrado: iteraciones (int) · sal (16) · prefijo del nonce (7)
 * cuerpo     gzip( registros )
 * registro   longitud (int) · UTF-8
 * cierre     −1 (int) · número de registros (long) · SHA-256 de todo lo anterior (32)
 * </pre>
 *
 * <p>Si va cifrado, el cuerpo se parte en bloques AES-256-GCM: {@code último (1) · longitud (int) ·
 * texto cifrado}. El nonce de cada bloque lleva su posición y si es el último, y la cabecera va
 * autenticada con todos: reordenar, repetir, quitar o cortar bloques se detecta, no solo alterarlos.
 *
 * <p>El cierre es lo que distingue un archivo completo de uno cortado a mitad de copia. Sin él no
 * hay archivo, por muy bien que se lea lo que hay antes.
 */
final class ArchiveFormat {

    static final byte[] MAGIC = "PHLGARC2".getBytes(StandardCharsets.US_ASCII);
    static final int FLAG_ENCRYPTED = 1;

    static final int SALT_BYTES = 16;
    static final int NONCE_PREFIX_BYTES = 7;
    static final int TAG_BYTES = 16;
    static final int CHUNK_BYTES = 64 * 1024;

    static final int ITERATIONS = 310_000;
    /** Cotas al leer: un archivo ajeno no decide cuánto tiempo se queda el teléfono calculando. */
    static final int MIN_ITERATIONS = 100_000;
    static final int MAX_ITERATIONS = 2_000_000;

    static final int END_OF_RECORDS = -1;
    static final int MAX_RECORD_BYTES = 4 * 1024 * 1024;

    private ArchiveFormat() {
    }

    static SecretKey deriveKey(char[] password, byte[] salt, int iterations)
            throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(password, salt, iterations, 256);
        try {
            byte[] key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(spec)
                    .getEncoded();
            return new SecretKeySpec(key, "AES");
        } finally {
            spec.clearPassword();
        }
    }

    /** Nonce de 12 bytes: prefijo aleatorio (7) · posición (4) · último (1). Nunca se repite. */
    static GCMParameterSpec nonce(byte[] prefix, int position, boolean last) {
        return new GCMParameterSpec(
                TAG_BYTES * 8,
                ByteBuffer.allocate(12)
                        .put(prefix)
                        .putInt(position)
                        .put((byte) (last ? 1 : 0))
                        .array());
    }
}
