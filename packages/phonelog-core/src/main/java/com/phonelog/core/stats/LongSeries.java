package com.phonelog.core.stats;

import java.util.Arrays;

/** Serie creciente de enteros primitivos, para acumular historiales largos sin envolverlos. */
public final class LongSeries {

    private long[] values = new long[16];
    private int size;

    public void add(long value) {
        if (size == values.length) {
            values = Arrays.copyOf(values, size * 2);
        }
        values[size++] = value;
    }

    public int size() {
        return size;
    }

    public long[] toArray() {
        return Arrays.copyOf(values, size);
    }

    public double median() {
        return Stats.median(toArray());
    }

    public long min() {
        requireValues();
        long min = values[0];
        for (int index = 1; index < size; index++) {
            min = Math.min(min, values[index]);
        }
        return min;
    }

    public long max() {
        requireValues();
        long max = values[0];
        for (int index = 1; index < size; index++) {
            max = Math.max(max, values[index]);
        }
        return max;
    }

    private void requireValues() {
        if (size == 0) {
            throw new IllegalStateException("la serie está vacía");
        }
    }
}
