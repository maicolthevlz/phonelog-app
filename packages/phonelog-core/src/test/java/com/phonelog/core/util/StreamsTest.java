package com.phonelog.core.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class StreamsTest {

    @Test
    void behavesLikeStreamToList() {
        List<String> list = Stream.of("b", null, "a").collect(Streams.toList());
        assertEquals(Arrays.asList("b", null, "a"), list);
        assertThrows(UnsupportedOperationException.class, () -> list.add("c"));
    }

    /**
     * El núcleo corre en Android desde API 26 y {@code Stream.toList()} solo existe desde API 34:
     * en Android 8 a 13 lanza NoSuchMethodError. Ningún archivo del núcleo debe volver a usarlo.
     */
    @Test
    void coreNeverCallsStreamToList() throws IOException {
        Pattern streamToList = Pattern.compile("(?<!Streams|Collectors)\\.toList\\(\\)");
        Path root = Path.of("src/main/java");
        try (Stream<Path> files = Files.walk(root)) {
            List<String> offenders = files
                    .filter(path -> path.toString().endsWith(".java"))
                    // Streams.java documenta la llamada prohibida en su javadoc.
                    .filter(path -> !path.endsWith(Path.of("util", "Streams.java")))
                    .filter(path -> {
                        try {
                            return streamToList.matcher(Files.readString(path)).find();
                        } catch (IOException e) {
                            throw new IllegalStateException(e);
                        }
                    })
                    .map(Path::toString)
                    .collect(Streams.toList());
            assertTrue(offenders.isEmpty(), "Stream.toList() requiere API 34: " + offenders);
        }
    }
}
