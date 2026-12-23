package com.phonelog.core.archive;

import com.phonelog.core.archive.ArchiveException.Reason;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipException;
import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;

/**
 * Lee un Life Archive registro a registro.
 *
 * <p><b>Nada de lo leído es definitivo hasta que {@link #next()} devuelve {@code null}</b>: es
 * entonces cuando se han comprobado el cierre, el recuento y la huella. Quien importe debe
 * acumular aparte y descartar si esto lanza antes.
 */
public final class ArchiveReader implements Closeable {

    private final InputStream source;
    private final DataInputStream records;
    private final MessageDigest digest;
    private final boolean encrypted;
    private long count;
    private String sha256;

    public ArchiveReader(InputStream source, char[] password) throws IOException {
        this.source = source;
        DataInputStream in = new DataInputStream(source);
        try {
            byte[] magic = new byte[ArchiveFormat.MAGIC.length];
            readHeader(in, magic);
            if (!Arrays.equals(magic, ArchiveFormat.MAGIC)) {
                throw notAnArchive();
            }
            byte[] flags = new byte[1];
            readHeader(in, flags);
            if ((flags[0] & ~ArchiveFormat.FLAG_ENCRYPTED) != 0) {
                throw new ArchiveException(Reason.NOT_AN_ARCHIVE,
                        "El archivo usa opciones que esta versión de PHONELOG no conoce.");
            }
            encrypted = flags[0] == ArchiveFormat.FLAG_ENCRYPTED;
            InputStream body = encrypted ? decrypting(in, password) : in;
            digest = MessageDigest.getInstance("SHA-256");
            records = new DataInputStream(new GZIPInputStream(body, 32 * 1024));
        } catch (ArchiveException error) {
            throw error;
        } catch (EOFException | ZipException error) {
            throw corrupt(error);
        } catch (GeneralSecurityException error) {
            throw new IOException("Este teléfono no ofrece el cifrado necesario", error);
        }
    }

    private static InputStream decrypting(DataInputStream in, char[] password)
            throws IOException, GeneralSecurityException {
        if (password == null || password.length == 0) {
            throw new ArchiveException(
                    Reason.PASSWORD_REQUIRED, "El archivo está cifrado: hace falta su contraseña.");
        }
        int iterations = in.readInt();
        if (iterations < ArchiveFormat.MIN_ITERATIONS || iterations > ArchiveFormat.MAX_ITERATIONS) {
            throw corrupt(null);
        }
        byte[] salt = new byte[ArchiveFormat.SALT_BYTES];
        byte[] prefix = new byte[ArchiveFormat.NONCE_PREFIX_BYTES];
        in.readFully(salt);
        in.readFully(prefix);
        ByteArrayOutputStream header = new ByteArrayOutputStream();
        DataOutputStream fields = new DataOutputStream(header);
        fields.write(ArchiveFormat.MAGIC);
        fields.writeByte(ArchiveFormat.FLAG_ENCRYPTED);
        fields.writeInt(iterations);
        fields.write(salt);
        fields.write(prefix);
        return new DecryptingStream(
                in,
                ArchiveFormat.deriveKey(password, salt, iterations),
                prefix,
                header.toByteArray());
    }

    /** El siguiente registro, o {@code null} cuando el archivo está completo y comprobado. */
    public String next() throws IOException {
        if (sha256 != null) {
            return null;
        }
        try {
            int length = records.readInt();
            digest.update(ByteBuffer.allocate(4).putInt(length).array());
            if (length == ArchiveFormat.END_OF_RECORDS) {
                verifyEnd();
                return null;
            }
            if (length < 0 || length > ArchiveFormat.MAX_RECORD_BYTES) {
                throw corrupt(null);
            }
            byte[] bytes = new byte[length];
            records.readFully(bytes);
            digest.update(bytes);
            count++;
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        } catch (EOFException | ZipException | CharacterCodingException error) {
            throw corrupt(error);
        }
    }

    private void verifyEnd() throws IOException {
        long declared = records.readLong();
        digest.update(ByteBuffer.allocate(8).putLong(declared).array());
        byte[] expected = new byte[32];
        records.readFully(expected);
        byte[] actual = digest.digest();
        // Leer hasta el final obliga a gzip y al último bloque cifrado a comprobarse también.
        if (declared != count || !MessageDigest.isEqual(expected, actual) || records.read() != -1) {
            throw corrupt(null);
        }
        StringBuilder hex = new StringBuilder(64);
        for (byte value : actual) {
            hex.append(Character.forDigit((value >> 4) & 0xF, 16))
                    .append(Character.forDigit(value & 0xF, 16));
        }
        sha256 = hex.toString();
    }

    public boolean encrypted() {
        return encrypted;
    }

    public long count() {
        return count;
    }

    /** Huella del contenido, disponible solo cuando ya se ha comprobado entero. */
    public String sha256() {
        if (sha256 == null) {
            throw new IllegalStateException("el archivo todavía no se ha comprobado entero");
        }
        return sha256;
    }

    @Override
    public void close() throws IOException {
        source.close();
    }

    private static void readHeader(DataInputStream in, byte[] target) throws IOException {
        try {
            in.readFully(target);
        } catch (EOFException error) {
            throw notAnArchive();
        }
    }

    private static ArchiveException notAnArchive() {
        return new ArchiveException(
                Reason.NOT_AN_ARCHIVE, "No es un archivo de historial de PHONELOG.");
    }

    private static ArchiveException corrupt(Throwable cause) {
        return new ArchiveException(
                Reason.CORRUPT, "El archivo está incompleto o dañado. No se ha importado nada.", cause);
    }

    private static final class DecryptingStream extends InputStream {
        private final DataInputStream in;
        private final SecretKey key;
        private final byte[] prefix;
        private final byte[] header;
        private ByteArrayInputStream plain = new ByteArrayInputStream(new byte[0]);
        private int position;
        private boolean last;

        DecryptingStream(DataInputStream in, SecretKey key, byte[] prefix, byte[] header) {
            this.in = in;
            this.key = key;
            this.prefix = prefix;
            this.header = header;
        }

        private boolean fill() throws IOException {
            while (plain.available() == 0) {
                if (last) {
                    return false;
                }
                int marker = in.readUnsignedByte();
                int length = in.readInt();
                if (marker > 1
                        || length < ArchiveFormat.TAG_BYTES
                        || length > ArchiveFormat.CHUNK_BYTES + ArchiveFormat.TAG_BYTES) {
                    throw corrupt(null);
                }
                byte[] sealed = new byte[length];
                in.readFully(sealed);
                try {
                    Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                    cipher.init(Cipher.DECRYPT_MODE, key,
                            ArchiveFormat.nonce(prefix, position, marker == 1));
                    cipher.updateAAD(header);
                    plain = new ByteArrayInputStream(cipher.doFinal(sealed));
                } catch (AEADBadTagException error) {
                    if (position == 0) {
                        throw new ArchiveException(Reason.WRONG_PASSWORD,
                                "La contraseña no es correcta, o el archivo está dañado.", error);
                    }
                    throw corrupt(error);
                } catch (GeneralSecurityException error) {
                    throw new IOException("No se pudo descifrar el archivo", error);
                }
                last = marker == 1;
                if (last && in.read() != -1) {
                    throw corrupt(null); // datos añadidos después del cierre
                }
                position++;
            }
            return true;
        }

        @Override
        public int read() throws IOException {
            return fill() ? plain.read() : -1;
        }

        @Override
        public int read(byte[] target, int offset, int length) throws IOException {
            if (length == 0) {
                return 0;
            }
            return fill() ? plain.read(target, offset, length) : -1;
        }

        @Override
        public int available() {
            return plain.available();
        }
    }
}
