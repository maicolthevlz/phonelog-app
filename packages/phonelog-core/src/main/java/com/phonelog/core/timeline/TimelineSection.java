package com.phonelog.core.timeline;

import com.phonelog.core.diff.ChangeEvent;
import com.phonelog.core.diff.TimeBucket;

import java.util.List;
import java.util.Objects;

/**
 * Una bandeja temporal con sus eventos, ya ordenados.
 *
 * @param label etiqueta visible de la bandeja ({@code HOY}, {@code ESTA SEMANA})
 * @param events eventos de esta bandeja presentes en la página actual
 */
public record TimelineSection(TimeBucket bucket, String label, List<ChangeEvent> events) {

    public TimelineSection {
        Objects.requireNonNull(bucket, "bucket");
        label = label == null ? bucket.wire() : label;
        events = events == null ? List.of() : List.copyOf(events);
    }

    public int size() {
        return events.size();
    }
}
