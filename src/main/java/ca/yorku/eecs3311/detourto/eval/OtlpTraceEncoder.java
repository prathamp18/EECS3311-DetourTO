package ca.yorku.eecs3311.detourto.eval;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * Encodes spans as an OTLP {@code ExportTraceServiceRequest} in protobuf wire format, the body
 * that {@code http/protobuf} trace receivers expect. Written by hand (about 100 lines) instead of
 * pulling in the OpenTelemetry SDK, because DetourTO's Gemini client is a plain JDK HttpClient that
 * the SDK's automatic instrumentation cannot see anyway. Field numbers follow
 * opentelemetry/proto/trace/v1/trace.proto and common/v1/common.proto.
 */
final class OtlpTraceEncoder {

    private OtlpTraceEncoder() {
    }

    static byte[] encode(byte[] traceId, String serviceName, String scopeName, List<SpanRecord> spans) {
        Writer scopeSpans = new Writer();
        scopeSpans.message(1, new Writer().string(1, scopeName).string(2, "1.0"));     // InstrumentationScope
        for (SpanRecord s : spans) {
            scopeSpans.message(2, span(traceId, s));
        }
        Writer resource = new Writer();
        resource.message(1, keyValue("service.name", serviceName));
        Writer resourceSpans = new Writer().message(1, resource).message(2, scopeSpans);
        return new Writer().message(1, resourceSpans).bytes();
    }

    private static Writer span(byte[] traceId, SpanRecord s) {
        Writer w = new Writer();
        w.bytesField(1, traceId);
        w.bytesField(2, s.spanId);
        if (s.parentSpanId != null) {
            w.bytesField(4, s.parentSpanId);
        }
        w.string(5, s.name);
        w.varintField(6, s.kind);
        w.fixed64(7, s.startNanos);
        w.fixed64(8, Math.max(s.endNanos, s.startNanos));
        for (Map.Entry<String, Object> a : s.attributes.entrySet()) {
            w.message(9, keyValue(a.getKey(), a.getValue()));
        }
        Writer status = new Writer();
        if (s.statusMessage != null) {
            status.string(2, s.statusMessage);
        }
        status.varintField(3, s.error ? 2 : 1);       // STATUS_CODE_ERROR : STATUS_CODE_OK
        w.message(15, status);
        return w;
    }

    private static Writer keyValue(String key, Object value) {
        Writer any = new Writer();
        if (value instanceof Boolean b) {
            any.varintField(2, b ? 1 : 0);
        } else if (value instanceof Integer || value instanceof Long) {
            any.varintField(3, ((Number) value).longValue());
        } else if (value instanceof Double d) {
            any.fixed64(4, Double.doubleToRawLongBits(d));
        } else {
            any.string(1, String.valueOf(value));
        }
        return new Writer().string(1, key).message(2, any);
    }

    /** Minimal protobuf writer: varints, length-delimited fields and fixed64. */
    static final class Writer {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();

        byte[] bytes() {
            return out.toByteArray();
        }

        private void tag(int field, int wireType) {
            varint(((long) field << 3) | wireType);
        }

        private void varint(long v) {
            while ((v & ~0x7FL) != 0) {
                out.write((int) ((v & 0x7F) | 0x80));
                v >>>= 7;
            }
            out.write((int) v);
        }

        Writer varintField(int field, long v) {
            tag(field, 0);
            varint(v);
            return this;
        }

        Writer fixed64(int field, long v) {
            tag(field, 1);
            for (int i = 0; i < 8; i++) {
                out.write((int) (v >>> (8 * i)) & 0xFF);
            }
            return this;
        }

        Writer bytesField(int field, byte[] b) {
            tag(field, 2);
            varint(b.length);
            out.writeBytes(b);
            return this;
        }

        Writer string(int field, String s) {
            return bytesField(field, s.getBytes(StandardCharsets.UTF_8));
        }

        Writer message(int field, Writer m) {
            return bytesField(field, m.bytes());
        }
    }
}
