package ca.yorku.eecs3311.detourto.eval;

import ca.yorku.eecs3311.detourto.agent.FollowUpRules;
import ca.yorku.eecs3311.detourto.agent.IntentKind;
import ca.yorku.eecs3311.detourto.application.PlanResult;
import ca.yorku.eecs3311.detourto.application.TripController;
import ca.yorku.eecs3311.detourto.domain.Disruption;
import ca.yorku.eecs3311.detourto.infrastructure.AppConfig;
import ca.yorku.eecs3311.detourto.presentation.TextResultWriter;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * KUMA evaluation mode: {@code java -jar detourto.jar --eval-session}.
 *
 * <p>One process = one KUMA Case = one {@link TripController}, created once before the input loop,
 * so the current trip, follow-up history (undo/redo) and conversation carry across every input.
 * Each stdin line is {@code {"id","input","otlp"}}; each answer is exactly one stdout line
 * {@code {"id","output","telemetry_export_ok"}}. Diagnostics go to stderr only.
 */
public final class EvalSession {

    static final ZoneId TORONTO = ZoneId.of("America/Toronto");

    static final String SCOPE = "I can only help with trips on the Toronto TTC network: planning a trip "
            + "(for example \"Keele to Union, arrive by 9:30\"), changing it (\"leave 15 minutes later\", "
            + "\"avoid line 1\", \"undo\"), or listing current service alerts.";

    private static final Pattern ALERTS = Pattern.compile(
            "\\b(alerts?|disruptions?|closures?|outages?|delays?|service (status|changes?|updates?)|"
                    + "is (line|the)\\b.*\\b(running|working|closed|down)|what'?s (closed|down))\\b");
    private static final Pattern TRIP_WORDS = Pattern.compile("\\b(from|to|get to|go to|route|trip)\\b");

    private final TripController controller;
    private final Supplier<LocalDateTime> clock;
    private final AtomicReference<StepTrace> current;
    private final HttpClient http;
    private final ObjectMapper json = new ObjectMapper();

    EvalSession(TripController controller, Supplier<LocalDateTime> clock, AtomicReference<StepTrace> current,
                HttpClient http) {
        this.controller = controller;
        this.clock = clock;
        this.current = current;
        this.http = http;
        controller.observeTools(new ToolSpans(current::get));
    }

    /** Builds the real agent from .env / environment variables, with model and tool tracing. */
    public static EvalSession fromConfig(AppConfig config) throws IOException {
        AtomicReference<StepTrace> current = new AtomicReference<>();
        TripController c = TripController.fromConfig(config, llm -> new TracingLLMClient(llm, current::get));
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
        return new EvalSession(c, () -> LocalDateTime.now(TORONTO), current, http);
    }

    /** Entry point used by Main. Returns the process exit code. */
    public static int runStdio() {
        EvalSession session;
        try {
            session = fromConfig(AppConfig.load());
        } catch (IOException | RuntimeException e) {
            System.err.println("DetourTO evaluation session could not start: " + e.getMessage());
            return 1;
        }
        try {
            session.run(System.in, new PrintWriter(System.out, true, StandardCharsets.UTF_8));
            return 0;
        } catch (IOException e) {
            System.err.println("Evaluation stream failed: " + e.getMessage());
            return 1;
        }
    }

    /** Reads JSON lines until EOF and answers each one on its own line. */
    void run(InputStream in, PrintWriter out) throws IOException {
        BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        String line;
        while ((line = reader.readLine()) != null) {
            if (line.isBlank()) {
                continue;
            }
            out.println(handleLine(line));
            out.flush();
            if (out.checkError()) {
                throw new IOException("response pipe closed");
            }
        }
    }

    /** One request line in, one response line out. Never throws for a bad input. */
    String handleLine(String line) {
        String id = "";
        String output;
        boolean exported = false;
        try {
            JsonNode req = json.readTree(line);
            id = req.path("id").asText("");
            String input = req.path("input").asText("");
            StepTrace trace = StepTrace.fromSettings(otlp(req.path("otlp")), http);
            current.set(trace);
            boolean failed = false;
            if (trace != null) {
                trace.startAgent(input);
            }
            try {
                output = answer(input);
            } catch (RuntimeException e) {
                failed = true;
                System.err.println("Input " + id + " failed: " + e);
                output = "Sorry, something went wrong while planning that: " + e.getMessage();
            } finally {
                current.set(null);
            }
            if (trace != null) {
                trace.endAgent(failed);
                exported = trace.export();
            }
        } catch (IOException e) {
            System.err.println("Bad request line: " + e.getMessage());
            output = "I could not read that request.";
        }
        ObjectNode reply = json.createObjectNode();
        reply.put("id", id);
        reply.put("output", output);
        reply.put("telemetry_export_ok", exported);
        return reply.toString();
    }

    private static Map<String, String> otlp(JsonNode node) {
        if (node == null || !node.isObject()) {
            return null;
        }
        Map<String, String> m = new LinkedHashMap<>();
        node.fields().forEachRemaining(e -> m.put(e.getKey(), e.getValue().asText()));
        return m;
    }

    /**
     * Routes one rider message: alert questions to the alert service, follow-ups to the current
     * trip (as undoable commands), and everything else to the plain-English trip agent.
     */
    String answer(String input) {
        String text = input == null ? "" : input.strip();
        if (text.isEmpty()) {
            return "Please tell me where you want to go, for example \"York U to Union by 10\".";
        }
        LocalDateTime now = clock.get();
        String lower = text.toLowerCase(Locale.ROOT);
        if (ALERTS.matcher(lower).find() && !(TRIP_WORDS.matcher(lower).find() && lower.contains(" to "))) {
            return alerts(now);
        }
        PlanResult result;
        if (controller.currentQuery().isPresent() && isFollowUp(text)) {
            result = controller.followUp(text, now);
        } else {
            result = controller.planFromText(text, now);
        }
        return render(result);
    }

    private static boolean isFollowUp(String text) {
        return FollowUpRules.parse(text).kind() != IntentKind.UNKNOWN;
    }

    private String alerts(LocalDateTime now) {
        List<Disruption> ds = controller.getAlerts(now);
        if (ds.isEmpty()) {
            return "There are no active service alerts right now.";
        }
        StringBuilder sb = new StringBuilder(ds.size() + " active service alert" + (ds.size() == 1 ? "" : "s") + ":");
        for (Disruption d : ds) {
            sb.append("\n- ").append(d.summary()).append(" (").append(d.kind().name().toLowerCase(Locale.ROOT)
                    .replace('_', ' '));
            if (d.llmDerived()) {
                sb.append(String.format(", interpreted by AI, confidence %.0f%%", d.confidence() * 100));
            }
            sb.append(d.appliesByDefault() ? ", trips avoid it)" : ", not used for routing)");
        }
        return sb.toString();
    }

    static String render(PlanResult result) {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        new TextResultWriter().write(result, new PrintStream(buf, true, StandardCharsets.UTF_8));
        String text = buf.toString(StandardCharsets.UTF_8).strip();
        if (result.query() == null && !result.needsClarification()) {
            text = text + "\n" + SCOPE;
        }
        return text;
    }
}
