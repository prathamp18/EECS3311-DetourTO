package ca.yorku.eecs3311.detourto.eval;

import java.util.LinkedHashMap;
import java.util.Map;

/** One finished span: identity, timing, attributes and status, ready to be encoded as OTLP. */
final class SpanRecord {

    final byte[] spanId;
    final byte[] parentSpanId;
    final String name;
    final int kind;
    final long startNanos;
    long endNanos;
    final Map<String, Object> attributes = new LinkedHashMap<>();
    boolean error;
    String statusMessage;

    static final int KIND_INTERNAL = 1;
    static final int KIND_CLIENT = 3;

    SpanRecord(byte[] spanId, byte[] parentSpanId, String name, int kind, long startNanos) {
        this.spanId = spanId;
        this.parentSpanId = parentSpanId;
        this.name = name;
        this.kind = kind;
        this.startNanos = startNanos;
        this.endNanos = startNanos;
    }

    SpanRecord put(String key, Object value) {
        if (value != null) {
            attributes.put(key, value);
        }
        return this;
    }
}
