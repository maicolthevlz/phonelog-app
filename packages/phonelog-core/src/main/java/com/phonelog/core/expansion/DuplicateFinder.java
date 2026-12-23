package com.phonelog.core.expansion;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import com.phonelog.core.util.Streams;

/**
 * Encuentra copias exactas leyendo lo menos posible.
 *
 * <p>Tres cribas: mismo tamaño, misma huella del principio y el final, y —solo para lo que
 * sobreviva— misma huella completa. Únicamente la tercera permite decir «duplicado»; las otras
 * dos solo sirven para descartar sin leer.
 */
public final class DuplicateFinder {

    public record FileRef(String id, long bytes) {}

    /** Lecturas que hace quien conoce los archivos. Devuelven una huella o lanzan. */
    public interface Reader {
        String quick(FileRef file) throws Exception;

        String full(FileRef file) throws Exception;

        /** Antes de cada lectura; lanza para cancelar. */
        default void checkpoint(int done, int total) {
        }

        default void unreadable(FileRef file, Exception error) {
        }
    }

    /**
     * @param groups archivos idénticos, comprobados enteros; cada grupo tiene al menos dos
     * @param unverified candidatos que no se leyeron por superar el presupuesto
     */
    public record Result(List<List<FileRef>> groups, List<FileRef> unverified, long bytesRead) {}

    public Result find(List<FileRef> files, long budgetBytes, Reader reader) {
        List<List<FileRef>> sameSize = groups(files.stream().filter(f -> f.bytes() > 0).collect(Streams.toList()),
                file -> Long.toString(file.bytes()), reader, 0, 0);
        int total = sameSize.stream().mapToInt(List::size).sum();
        int done = 0;
        long read = 0;
        List<List<FileRef>> verified = new ArrayList<>();
        List<FileRef> unverified = new ArrayList<>();
        for (List<FileRef> candidates : sameSize) {
            for (List<FileRef> alike : groups(candidates, reader::quick, reader, done, total)) {
                long cost = alike.get(0).bytes() * alike.size();
                if (read + cost > budgetBytes) {
                    unverified.addAll(alike);
                    continue;
                }
                read += cost;
                verified.addAll(groups(alike, reader::full, reader, done, total));
            }
            done += candidates.size();
        }
        return new Result(List.copyOf(verified), List.copyOf(unverified), read);
    }

    private interface Key {
        String of(FileRef file) throws Exception;
    }

    private static List<List<FileRef>> groups(
            List<FileRef> files, Key key, Reader reader, int done, int total) {
        Map<String, List<FileRef>> groups = new LinkedHashMap<>();
        for (FileRef file : files) {
            reader.checkpoint(done, total);
            try {
                groups.computeIfAbsent(key.of(file), k -> new ArrayList<>()).add(file);
            } catch (Exception error) {
                reader.unreadable(file, error);
            }
        }
        return groups.values().stream().filter(group -> group.size() > 1).collect(Streams.toList());
    }
}
