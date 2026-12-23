package com.phonelog.core.expansion;

import static org.junit.jupiter.api.Assertions.*;

import com.phonelog.core.expansion.DuplicateFinder.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class DuplicateFinderTest {
    private final List<String> fullReads = new ArrayList<>();
    private final List<String> failed = new ArrayList<>();

    /** id = "contenido#copia"; la huella rápida es la primera letra. */
    private final Reader reader = new Reader() {
        public String quick(FileRef f) {
            if (f.id().startsWith("!")) throw new IllegalStateException("ilegible");
            return f.id().substring(0, 1);
        }
        public String full(FileRef f) { fullReads.add(f.id()); return f.id().split("#")[0]; }
        public void unreadable(FileRef f, Exception e) { failed.add(f.id()); }
    };

    private static FileRef file(String id, long bytes) { return new FileRef(id, bytes); }

    @Test void onlyReadsWhatCouldBeADuplicate() {
        var r = new DuplicateFinder().find(List.of(file("ab#1", 10), file("ab#2", 10), file("ac#1", 10),
            file("zz#1", 10), file("ab#3", 11), file("e#1", 0), file("e#2", 0)), 1000, reader);
        assertEquals(1, r.groups().size());
        assertEquals(List.of("ab#1", "ab#2"), r.groups().get(0).stream().map(FileRef::id).toList());
        assertEquals(List.of("ab#1", "ab#2", "ac#1"), fullReads, "ni el de otro tamaño ni el que ya difería al principio");
        assertEquals(30, r.bytesRead());
    }

    @Test void overBudgetCandidatesAreDeclaredNotAssumed() {
        var r = new DuplicateFinder().find(List.of(file("ab#1", 100), file("ab#2", 100)), 150, reader);
        assertTrue(r.groups().isEmpty());
        assertEquals(2, r.unverified().size());
        assertTrue(fullReads.isEmpty());
    }

    @Test void oneUnreadableFileDoesNotStopTheRest() {
        var r = new DuplicateFinder().find(List.of(file("!x", 10), file("ab#1", 10), file("ab#2", 10)), 1000, reader);
        assertEquals(1, r.groups().size());
        assertEquals(List.of("!x"), failed);
    }

    @Test void cancellingStops() {
        var cancelling = new Reader() {
            public String quick(FileRef f) { return "a"; }
            public String full(FileRef f) { return "a"; }
            public void checkpoint(int done, int total) { throw new IllegalStateException("cancelado"); }
        };
        assertThrows(IllegalStateException.class,
            () -> new DuplicateFinder().find(List.of(file("a", 1), file("b", 1)), 10, cancelling));
    }
}
