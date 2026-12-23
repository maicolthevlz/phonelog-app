package com.phonelog.core.archive;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.DigestOutputStream;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.zip.GZIPOutputStream;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;

/**
 * Escribe un Life Archive registro a registro, sin tenerlo nunca entero en memoria.
 *
 * <p>Cerrar sin {@link #finish()} deja un archivo <b>inválido</b> a propósito: si la exportación
 * se cancela o falla, lo que quede en disco no puede pasar por una copia completa.
 */
public final class ArchiveWriter implements Closeable {

    private final OutputStream target;
    private final DigestOutputStream hashed;
    private final DataOutputStream records;
    private long count;
    private boolean finished;

    /** @param password {@code null} o vacía para no cifrar. No se retiene. */
    public ArchiveWriter(OutputStream target, char[] password) throws IOException {
        this.target = target;
        try {
            OutputStream body;
            ByteArrayOutputStream header = new ByteArrayOutputStream();
            DataOutputStream fields = new DataOutputStream(header);
            fields.write(ArchiveFormat.MAGIC);
            if (password == null || password.length == 0) {
                fields.writeByte(0);
                target.write(header.toByteArray());
                body = target;
            } else {
                SecureRandom random = new SecureRandom();
                byte[] salt = new byte[ArchiveFormat.SALT_BYTES];
                byte[] prefix = new byte[ArchiveFormat.NONCE_PREFIX_BYTES];
                random.nextBytes(salt);
                random.nextBytes(prefix);
                fields.writeByte(ArchiveFormat.FLAG_ENCRYPTED);
                fields.writeInt(ArchiveFormat.ITERATIONS);
                fields.write(salt);
                fields.write(prefix);
                target.write(header.toByteArray());
                body = new EncryptingStream(
                        target,
                        ArchiveFormat.deriveKey(password, salt, ArchiveFormat.ITERATIONS),
                        prefix,
                        header.toByteArray());
            }
            hashed = new DigestOutputStream(
                    new GZIPOutputStream(body, 32 * 1024), MessageDigest.getInstance("SHA-256"));
            records = new DataOutputStream(hashed);
        } catch (GeneralSecurityException error) {
            throw new IOException("Este teléfono no ofrece el cifrado necesario", error);
        }
    }

    public void write(String record) throws IOException {
        if (finished) {
            throw new IllegalStateException("el archivo ya está cerrado");
        }
        byte[] bytes = record.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > ArchiveFormat.MAX_RECORD_BYTES) {
            throw new IOException("Un registro supera el máximo del formato: " + bytes.length);
        }
        records.writeInt(bytes.length);
        records.write(bytes);
        count++;
    }

    /** Sella el archivo. Solo después de esto es válido. */
    public void finish() throws IOException {
        if (finished) {
            return;
        }
        records.writeInt(ArchiveFormat.END_OF_RECORDS);
        records.writeLong(count);
        records.flush();
        byte[] digest = hashed.getMessageDigest().digest();
        hashed.on(false);
        records.write(digest);
        finished = true;
        records.close(); // cierra gzip, el último bloque cifrado y el destino
    }

    public long count() {
        return count;
    }

    @Override
    public void close() throws IOException {
        if (!finished) {
            finished = true;
            target.close(); // sin vaciar gzip ni sellar: queda reconocible como incompleto
        }
    }

    private static final class EncryptingStream extends OutputStream {
        private final DataOutputStream out;
        private final SecretKey key;
        private final byte[] prefix;
        private final byte[] header;
        private final byte[] buffer = new byte[ArchiveFormat.CHUNK_BYTES];
        private int used;
        private int position;
        private boolean closed;

        EncryptingStream(OutputStream out, SecretKey key, byte[] prefix, byte[] header) {
            this.out = new DataOutputStream(out);
            this.key = key;
            this.prefix = prefix;
            this.header = header;
        }

        @Override
        public void write(int value) throws IOException {
            write(new byte[] {(byte) value}, 0, 1);
        }

        @Override
        public void write(byte[] source, int offset, int length) throws IOException {
            while (length > 0) {
                if (used == buffer.length) {
                    seal(false);
                }
                int copied = Math.min(length, buffer.length - used);
                System.arraycopy(source, offset, buffer, used, copied);
                used += copied;
                offset += copied;
                length -= copied;
            }
        }

        private void seal(boolean last) throws IOException {
            try {
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.ENCRYPT_MODE, key, ArchiveFormat.nonce(prefix, position, last));
                cipher.updateAAD(header);
                byte[] sealed = cipher.doFinal(buffer, 0, used);
                out.writeByte(last ? 1 : 0);
                out.writeInt(sealed.length);
                out.write(sealed);
                used = 0;
                position = Math.incrementExact(position);
            } catch (GeneralSecurityException error) {
                throw new IOException("No se pudo cifrar el archivo", error);
            }
        }

        @Override
        public void flush() throws IOException {
            out.flush();
        }

        @Override
        public void close() throws IOException {
            if (!closed) {
                closed = true;
                seal(true);
                out.close();
            }
        }
    }
}
