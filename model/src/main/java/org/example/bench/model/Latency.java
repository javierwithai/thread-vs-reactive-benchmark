package org.example.bench.model;

import org.HdrHistogram.Histogram;

import java.nio.ByteBuffer;
import java.util.Base64;
import java.util.zip.DataFormatException;

/** HdrHistogram helpers. Values are latencies in microseconds. */
public final class Latency {

    public static final long MAX_TRACKABLE_MICROS = 10L * 60 * 1_000_000;
    public static final int SIGNIFICANT_DIGITS = 3;

    private Latency() { }

    public static Histogram newHistogram() {
        return new Histogram(MAX_TRACKABLE_MICROS, SIGNIFICANT_DIGITS);
    }

    public static String encode(Histogram h) {
        ByteBuffer buf = ByteBuffer.allocate(h.getNeededByteBufferCapacity());
        int len = h.encodeIntoCompressedByteBuffer(buf);
        byte[] bytes = new byte[len];
        buf.flip();
        buf.get(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }

    public static Histogram decode(String encoded) {
        try {
            return Histogram.decodeFromCompressedByteBuffer(
                    ByteBuffer.wrap(Base64.getDecoder().decode(encoded)), MAX_TRACKABLE_MICROS);
        } catch (DataFormatException e) {
            throw new IllegalArgumentException("Invalid histogram", e);
        }
    }

    public static double ms(Histogram h, double percentile) {
        return h.getValueAtPercentile(percentile) / 1000.0;
    }
}
