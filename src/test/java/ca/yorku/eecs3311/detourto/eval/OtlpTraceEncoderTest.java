package ca.yorku.eecs3311.detourto.eval;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.http.HttpClient;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Protobuf wire format of the OTLP export and the runner settings it is built from. */
class OtlpTraceEncoderTest {

    @Test
    void varintsUseSevenBitGroups() {
        assertArrayEquals(new byte[] {0x08, (byte) 0x96, 0x01},
                new OtlpTraceEncoder.Writer().varintField(1, 150).bytes());
        assertArrayEquals(new byte[] {0x12, 0x02, 'h', 'i'}, new OtlpTraceEncoder.Writer().string(2, "hi").bytes());
    }

    @Test
    void requestNestsResourceScopeAndSpans() {
        SpanRecord s = new SpanRecord(new byte[8], null, "chat gemini", SpanRecord.KIND_CLIENT, 1_000L)
                .put("gen_ai.operation.name", "chat").put("gen_ai.usage.input_tokens", 12);
        s.endNanos = 2_000L;
        byte[] out = OtlpTraceEncoder.encode(new byte[16], "detourto", "scope", List.of(s));
        assertEquals(0x0A, out[0], "field 1 (resource_spans), length-delimited");
        String text = new String(out, java.nio.charset.StandardCharsets.ISO_8859_1);
        assertTrue(text.contains("service.name") && text.contains("detourto"));
        assertTrue(text.contains("chat gemini") && text.contains("gen_ai.operation.name"));
    }

    @Test
    void settingsMustBeHttpProtobufWithAnEndpoint() {
        HttpClient http = HttpClient.newHttpClient();
        assertNull(StepTrace.fromSettings(null, http));
        assertNull(StepTrace.fromSettings(Map.of(), http));
        assertNull(StepTrace.fromSettings(Map.of("OTEL_EXPORTER_OTLP_TRACES_ENDPOINT", "http://x/v1/traces",
                "OTEL_EXPORTER_OTLP_TRACES_PROTOCOL", "grpc"), http));
        assertTrue(StepTrace.fromSettings(Map.of("OTEL_EXPORTER_OTLP_TRACES_ENDPOINT", "http://x/v1/traces",
                "OTEL_EXPORTER_OTLP_TRACES_PROTOCOL", "http/protobuf"), http) != null);
    }

    @Test
    void modelNameIsSplitFromTheProvider() {
        assertArrayEquals(new String[] {"gemini", "gemini-flash-lite-latest"},
                TracingLLMClient.providerAndModel("gemini/gemini-flash-lite-latest"));
        assertArrayEquals(new String[] {"scripted", "scripted"}, TracingLLMClient.providerAndModel("scripted"));
    }
}
