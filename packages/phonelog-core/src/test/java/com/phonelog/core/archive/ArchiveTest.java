package com.phonelog.core.archive;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.phonelog.core.archive.ArchiveException.Reason;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ArchiveTest {

    private static final List<String> RECORDS = List.of(
            "{\"t\":\"meta\"}", "", "Ñandú · 日本語 · 🔋", "x".repeat(200_000));

    private static char[] password(String value) {
        return value == null ? null : value.toCharArray();
    }

    private static byte[] archive(List<String> records, String password) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ArchiveWriter writer = new ArchiveWriter(out, password(password))) {
            for (String record : records) {
                writer.write(record);
            }
            writer.finish();
        }
        return out.toByteArray();
    }

    private static List<String> read(byte[] archive, String password) throws IOException {
        List<String> records = new ArrayList<>();
        try (ArchiveReader reader =
                new ArchiveReader(new ByteArrayInputStream(archive), password(password))) {
            for (String record = reader.next(); record != null; record = reader.next()) {
                records.add(record);
            }
            assertEquals(64, reader.sha256().length());
        }
        return records;
    }

    private static Reason failure(byte[] archive, String password) {
        return assertThrows(ArchiveException.class, () -> read(archive, password)).reason();
    }

    /** Texto que gzip no puede reducir a nada, para que haya varios bloques cifrados. */
    private static List<String> noisy(int records) {
        Random random = new Random(4);
        List<String> list = new ArrayList<>();
        for (int i = 0; i < records; i++) {
            StringBuilder text = new StringBuilder();
            for (int j = 0; j < 2_000; j++) {
                text.append((char) ('!' + random.nextInt(90)));
            }
            list.add(text.toString());
        }
        return list;
    }

    @Test
    void roundTripWithAndWithoutPassword() throws IOException {
        assertEquals(RECORDS, read(archive(RECORDS, null), null));
        assertEquals(RECORDS, read(archive(RECORDS, "clave segura"), "clave segura"));
        assertEquals(List.of(), read(archive(List.of(), null), null));
        List<String> several = noisy(200);
        assertEquals(several, read(archive(several, "varios bloques"), "varios bloques"));
    }

    @Test
    void passwordProblemsAreNamed() throws IOException {
        byte[] encrypted = archive(RECORDS, "correcta");
        assertEquals(Reason.PASSWORD_REQUIRED, failure(encrypted, null));
        assertEquals(Reason.PASSWORD_REQUIRED, failure(encrypted, ""));
        assertEquals(Reason.WRONG_PASSWORD, failure(encrypted, "Correcta"));
        assertFalse(new String(encrypted, java.nio.charset.StandardCharsets.ISO_8859_1).contains("meta"));
        // Dos exportaciones iguales no producen el mismo cifrado.
        assertNotEquals(Arrays.hashCode(encrypted), Arrays.hashCode(archive(RECORDS, "correcta")));
    }

    @Test
    void anyTruncationIsRejected() throws IOException {
        byte[] plain = archive(RECORDS, null);
        for (int length = 0; length < plain.length; length += 1 + length / 40) {
            int cut = length;
            assertThrows(ArchiveException.class, () -> read(Arrays.copyOf(plain, cut), null),
                    "cortado en " + cut);
        }
        assertThrows(ArchiveException.class, () -> read(Arrays.copyOf(plain, plain.length - 1), null));
        byte[] encrypted = archive(noisy(150), "clave");
        for (int cut : new int[] {9, 20, 36, 40, 65_000, encrypted.length / 2, encrypted.length - 1}) {
            assertThrows(ArchiveException.class, () -> read(Arrays.copyOf(encrypted, cut), "clave"),
                    "cifrado cortado en " + cut);
        }
    }

    @Test
    void alteredContentIsRejected() throws IOException {
        List<String> records = noisy(20);
        byte[] plain = archive(records, null);
        // La cabecera de gzip tiene campos sin significado (fecha, sistema): se altera lo demás.
        for (int at = 20; at < plain.length; at += 997) {
            byte[] altered = plain.clone();
            altered[at] ^= 0x10;
            assertThrows(IOException.class, () -> read(altered, null), "alterado en " + at);
        }
        byte[] encrypted = archive(records, "clave");
        for (int at : new int[] {14, 30, 36, 37, 500, encrypted.length - 1}) {
            byte[] altered = encrypted.clone();
            altered[at] ^= 0x10;
            assertThrows(IOException.class, () -> read(altered, "clave"), "cifrado alterado en " + at);
        }
        byte[] appended = Arrays.copyOf(encrypted, encrypted.length + 5);
        assertEquals(Reason.CORRUPT, failure(appended, "clave"));
    }

    @Test
    void reorderedEncryptedBlocksAreRejected() throws IOException {
        byte[] original = archive(noisy(150), "clave");
        int header = 9 + 4 + ArchiveFormat.SALT_BYTES + ArchiveFormat.NONCE_PREFIX_BYTES;
        int block = 5 + ArchiveFormat.CHUNK_BYTES + ArchiveFormat.TAG_BYTES;
        assertTrue(original.length > header + 3 * block);
        byte[] swapped = original.clone();
        System.arraycopy(original, header + block, swapped, header + 2 * block, block);
        System.arraycopy(original, header + 2 * block, swapped, header + block, block);
        assertEquals(Reason.CORRUPT, failure(swapped, "clave"));
    }

    @Test
    void aCancelledExportCannotPassAsACompleteOne() throws IOException {
        for (String password : new String[] {null, "clave"}) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (ArchiveWriter writer = new ArchiveWriter(out, password(password))) {
                for (String record : noisy(100)) {
                    writer.write(record);
                }
            }
            assertThrows(ArchiveException.class, () -> read(out.toByteArray(), password));
        }
    }

    @Test
    void foreignFilesAreNotArchives() {
        assertEquals(Reason.NOT_AN_ARCHIVE, failure(new byte[0], null));
        assertEquals(Reason.NOT_AN_ARCHIVE, failure("{\"format\":\"phonelog-life-archive\"}".getBytes(), null));
        assertEquals(Reason.NOT_AN_ARCHIVE, failure("PHLGARC2\u0007".getBytes(), null));
    }

    /** 400 MB de contenido con un proceso que no puede retenerlos: si algo acumula, no termina. */
    @Test
    void aHugeArchiveIsStreamed(@TempDir Path folder) throws IOException {
        Path file = folder.resolve("grande.phonelog");
        String record = "{\"captura\":" + "0123456789".repeat(10_000) + "}";
        int records = 4_000;
        try (ArchiveWriter writer = new ArchiveWriter(
                new BufferedOutputStream(Files.newOutputStream(file)), password("clave"))) {
            for (int i = 0; i < records; i++) {
                writer.write(record);
            }
            writer.finish();
        }
        try (ArchiveReader reader = new ArchiveReader(
                new BufferedInputStream(Files.newInputStream(file)), password("clave"))) {
            while (reader.next() != null) {
                // nada se guarda
            }
            assertEquals(records, reader.count());
        }
        assertTrue(Files.size(file) < 10_000_000);
    }
}
