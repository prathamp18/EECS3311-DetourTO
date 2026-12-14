package ca.yorku.eecs3311.detourto.eval;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Trace evidence for ONE KUMA input: an {@code invoke_agent} span with the model calls
 * ({@code chat}) and tool calls ({@code execute_tool}) made while answering it as children.
 * The spans are exported once, at the end of the step, to the OTLP endpoint the runner sent with
 * that input. {@link #export()} reports the real outcome so the answer's
 * {@code telemetry_export_ok} flag is honest.
 */
public final class StepTrace {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final String endpoint;
    private final String authorization;
    private final HttpClient http;
    private final byte[] traceId = random(16);
    private final List<SpanRecord> spans = new ArrayList<>();
    private SpanRecord root;

    StepTrace(String endpoint, String authorization, HttpClient http) {
        this.endpoint = endpoint;
        this.authorization = authorization;
        this.http = http;
    }

    /**
     * Reads the runner's per-input settings: {@code OTEL_EXPORTER_OTLP_TRACES_ENDPOINT},
     * {@code ..._PROTOCOL} (must be http/protobuf) and {@code ..._HEADERS} ("Authorization=Bearer ...").
     * Returns null when the settings are missing or unusable; the answer is still returned.
     */
    static StepTrace fromSettings(Map<String, String> otlp, HttpClient http) {
        if (otlp == null) {
            return null;
        }
        String endpoint = otlp.get("OTEL_EXPORTER_OTLP_TRACES_ENDPOINT");
        String protocol = otlp.getOrDefault("OTEL_EXPORTER_OTLP_TRACES_PROTOCOL", "http/protobuf");
        String headers = otlp.getOrDefault("OTEL_EXPORTER_OTLP_TRACES_HEADERS", "");
        if (endpoint == null || endpoint.isBlank() || !protocol.equals("http/protobuf")) {
            return null;
        }
        String auth = null;
        for (String part : headers.split(",")) {
            int eq = part.indexOf('=');
            if (eq > 0 && part.substring(0, eq).strip().equalsIgnoreCase("Authorization")) {
                auth = java.net.URLDecoder.decode(part.substring(eq + 1).strip(),
                        java.nio.charset.StandardCharsets.UTF_8);
            }
        }
        return new StepTrace(endpoint, auth, http);
    }

    SpanRecord startAgent(String input) {
        root = new SpanRecord(random(8), null, "invoke_agent DetourTO", SpanRecord.KIND_INTERNAL, now())
                .put("gen_ai.operation.name", "invoke_agent");
        spans.add(root);
        return root;
    }

    /** A child span of the current agent span (a model call or a tool call). */
    SpanRecord child(String name, int kind, long startNanos) {
        SpanRecord s = new SpanRecord(random(8), root == null ? null : root.spanId, name, kind, startNanos);
        spans.add(s);
        return s;
    }

    void endAgent(boolean error) {
        if (root != null) {
            root.endNanos = now();
            root.error = error;
        }
    }

    List<SpanRecord> spans() {
        return List.copyOf(spans);
    }

    /** Sends all spans of this step; true only if the receiver accepted them (HTTP 2xx). */
    boolean export() {
        if (spans.isEmpty()) {
            return false;
        }
        byte[] body = OtlpTraceEncoder.encode(traceId, "detourto", "ca.yorku.eecs3311.detourto.eval", spans);
        HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(endpoint))
                .timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/x-protobuf")
                .POST(HttpRequest.BodyPublishers.ofByteArray(body));
        if (authorization != null) {
            req.header("Authorization", authorization);
        }
        try {
            HttpResponse<Void> r = http.send(req.build(), HttpResponse.BodyHandlers.discarding());
            if (r.statusCode() / 100 != 2) {
                System.err.println("Trace export rejected: HTTP " + r.statusCode());
                return false;
            }
            return true;
        } catch (java.io.IOException e) {
            System.err.println("Trace export failed: " + e.getMessage());
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    static long now() {
        java.time.Instant t = java.time.Instant.now();
        return t.getEpochSecond() * 1_000_000_000L + t.getNano();
    }

    static long millisToNanos(long millis) {
        return millis * 1_000_000L;
    }

    private static byte[] random(int n) {
        byte[] b = new byte[n];
        RANDOM.nextBytes(b);
        return b;
    }
}
