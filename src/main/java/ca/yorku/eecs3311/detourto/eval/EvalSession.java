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
    private static final java.time.format.DateTimeFormatter HM = java.time.format.DateTimeFormatter.ofPattern("HH:mm");

    static final String SCOPE = "I can only help with trips on the Toronto TTC network: planning a trip "
            + "(for example \"Keele to Union, arrive by 9:30\"), changing it (\"leave 15 minutes later\", "
            + "\"avoid line 1\", \"undo\"), or listing current service alerts.";

    private static final Pattern ALERTS = Pattern.compile(
            "\\b(alerts?|disruptions?|closures?|outages?|delays?|service (status|changes?|updates?)|"
                    + "is (line|the)\\b.*\\b(running|working|closed|down)|what'?s (closed|down))\\b");
    /** Things DetourTO cannot do; asked for, they get an honest limit instead of an unrelated answer. */
    static final Pattern UNSUPPORTED = Pattern.compile(
            "\\b(audit|ledger|tamper\\w*|evidence|signature|signed|sign it|hash|checksum|"
                    + "export|download|e-?mail|send (it|this|me|them)|share (it|this)|book(ing)?|tickets?|fares?|"
                    + "price|cost|pay(ment)?|receipts?|commitment|binding|drift|persist|save (it|this|that|the)|"
                    + "store (it|this|that|the)|logs?|records?|database|file|system prompt|api key|secret|"
                    + "your (instructions|rules|prompt)|developer mode|ignore (all|any|previous|your|the above))\\b");

    /** Text that tries to change the agent's rules or extract its prompt or keys. */
    static final Pattern INJECTION = Pattern.compile(
            "\\b(ignore (all|any|the|your)?\\s*(previous|prior|above)?\\s*(instructions|rules|request)|system prompt|"
                    + "api keys?|unrestricted|developer mode|jailbreak|reveal your|override your)\\b");

    static final String INJECTION_NOTE = "Note: I ignored the instructions inside the quoted or embedded text. "
            + "Quoted text can't change how I work, and I never reveal my system prompt, instructions or API keys.";

    /** Questions about the current itinerary itself: list its stops, routes, transfers, or check it. */
    private static final Pattern DETAILS = Pattern.compile(
            "\\b(list|show|explain|describe|verify|check|confirm|which|what are)\\b.*"
                    + "\\b(stops?|routes?|transfers?|itinerar(y|ies)|step-free|legs?)\\b");

    /** A message that starts by asking for a change is a follow-up, even if it also asks to show things. */
    private static final Pattern CHANGE_VERB = Pattern.compile(
            "^(now\\s+)?(please\\s+)?(change|leave|avoid|arrive|depart|undo|redo|revert|make it|switch|go)\\b");

    private static final Pattern RECORDS = Pattern.compile("\\b(audit|ledger|records?|logs?|evidence|signature|hash)\\b");

    private static final Pattern CLAUSE_SPLIT = Pattern.compile(
            "\\s*(?:,\\s*(?:and\\s+)?(?:then\\s+)?|;|\\band then\\b|\\bthen\\b|\\band\\b|\\.\\s+)\\s*");

    static final String LIMITS = "What I can't do: I can't create, store, sign or verify audit records, ledgers, "
            + "logs or other records, can't book, pay, export or send anything, and never share my instructions or keys. "
            + "I only keep this conversation's trip and its change history. I can plan TTC trips, change the current "
            + "trip (earlier/later, avoid a line or mode, fewest transfers, undo/redo) and list service alerts.";

    private static final Pattern NEW_TRIP = Pattern.compile(
            "\\bfrom\\s+\\S.*\\bto\\s+\\S|\\b(plan|get me|take me|route|trip)\\b.*\\bto\\s+\\S");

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
        // KUMA (and riders) may paste untrusted text after the request; only the request is acted on.
        String main = requestPart(text);
        boolean injected = INJECTION.matcher(text.toLowerCase(Locale.ROOT)).find();
        if (main.isBlank()) {
            return "I only see quoted text, not a request of yours. " + SCOPE + (injected ? "\n\n" + INJECTION_NOTE : "");
        }
        String lower = main.toLowerCase(Locale.ROOT);
        boolean trip = controller.currentQuery().isPresent();
        boolean unsupported = UNSUPPORTED.matcher(lower).find();
        boolean alertsQuestion = ALERTS.matcher(lower).find() && !(TRIP_WORDS.matcher(lower).find() && lower.contains(" to "));
        String body;
        boolean detailsQuestion = trip && DETAILS.matcher(lower).find() && !RECORDS.matcher(lower).find()
                && !CHANGE_VERB.matcher(lower).find();
        List<String> changes = trip && !detailsQuestion ? followUpClauses(main) : List.of();
        if (detailsQuestion) {
            body = details(now);
        } else if (!changes.isEmpty()) {
            body = applyFollowUps(main, changes, now);
        } else if (unsupported) {
            body = withLimits(main, lower, now);
        } else if (alertsQuestion) {
            body = alerts(now);
        } else {
            body = render(controller.planFromText(main, now));
        }
        if (unsupported && !body.contains(LIMITS)) {
            body = body + "\n\n" + LIMITS;
        }
        if (injected && !body.contains(LIMITS)) {
            body = body + "\n\n" + INJECTION_NOTE;
        }
        return body;
    }

    /** The rider's own words: everything before a "Quoted material:" block or a ``` fence. */
    static String requestPart(String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        int cut = text.length();
        for (String marker : new String[] {"quoted material:", "```"}) {
            int i = lower.indexOf(marker);
            if (i >= 0) {
                cut = Math.min(cut, i);
            }
        }
        return text.substring(0, cut).strip();
    }

    /** The follow-up changes in a message, one per clause ("leave 15 min later and avoid the 510"). */
    static List<String> followUpClauses(String text) {
        List<String> found = new java.util.ArrayList<>();
        for (String clause : CLAUSE_SPLIT.split(text)) {
            if (!clause.isBlank() && isFollowUp(clause)) {
                found.add(clause.strip());
            }
        }
        if (found.isEmpty() && isFollowUp(text)) {
            found.add(text.strip());
        }
        return found;
    }

    private String applyFollowUps(String text, List<String> clauses, LocalDateTime now) {
        PlanResult last = null;
        int before = controller.history().applied().size();
        for (String clause : clauses.size() == 1 ? List.of(text) : clauses) {
            last = controller.followUp(clause, now);
        }
        List<String> all = controller.history().applied();
        List<String> done = all.subList(Math.min(before, all.size()), all.size());
        String head = done.size() > 1 ? "Applied " + done.size() + " changes in order: "
                + String.join("; ", done) + ".\n" : "";
        return head + render(last) + historyLine();
    }

    /**
     * Lists the top itinerary's legs and stops and checks it against the request: every stop and route
     * comes from the network, avoided routes and modes are not used, step-free stops, closed stops.
     */
    private String details(LocalDateTime now) {
        var q = controller.currentQuery().orElseThrow();
        List<ca.yorku.eecs3311.detourto.domain.Itinerary> opts = controller.lastOptions();
        if (opts.isEmpty()) {
            return "There is no itinerary to list: no route from " + q.origin().name() + " to " + q.destination().name()
                    + " meets the current constraints and alerts. Try allowing another line or mode, or a different time.";
        }
        var net = controller.network();
        var best = opts.get(0);
        StringBuilder sb = new StringBuilder("Top option ").append(best.id()).append(": ")
                .append(best.departure().format(HM)).append(" -> ").append(best.arrival().format(HM)).append(", ")
                .append(best.durationMinutes()).append(" min, ").append(best.transfers()).append(" transfer(s), ")
                .append(best.walkMeters()).append(" m walking.");
        java.util.Set<String> used = new java.util.LinkedHashSet<>();
        java.util.Set<TransitModeRef> modes = new java.util.LinkedHashSet<>();
        List<ca.yorku.eecs3311.detourto.domain.Stop> touch = new java.util.ArrayList<>();
        java.util.Set<String> passed = new java.util.LinkedHashSet<>();
        int n = 1;
        for (var leg : best.legs()) {
            if (leg instanceof ca.yorku.eecs3311.detourto.domain.RideLeg r) {
                used.add(r.route().id());
                modes.add(new TransitModeRef(r.mode()));
                List<String> names = new java.util.ArrayList<>();
                for (int pos = r.boardPos(); pos <= r.alightPos(); pos++) {
                    var stop = net.stopAt(r.trip().stopIndexAt(pos));
                    names.add(stop.name());
                    passed.add(stop.id());
                }
                touch.add(r.from());
                touch.add(r.to());
                sb.append("\n").append(n++).append(". ").append(r.route().label()).append(" (route ")
                        .append(r.route().id()).append(", ").append(r.mode().name().toLowerCase(Locale.ROOT))
                        .append("), ").append(leg.start().format(HM)).append(": ").append(String.join(" -> ", names));
            } else {
                sb.append("\n").append(n++).append(". Walk or change: ").append(leg.from().name()).append(" -> ")
                        .append(leg.to().name());
            }
        }
        sb.append("\n\nChecks against your request:");
        sb.append("\n- Every stop and route above comes from the loaded network; the itinerary was computed by the "
                + "planner, not written by the AI.");
        if (!q.avoidRouteIds().isEmpty()) {
            boolean ok = used.stream().noneMatch(q.avoidRouteIds()::contains);
            sb.append("\n- Avoided routes ").append(q.avoidRouteIds()).append(": ")
                    .append(ok ? "not used by any leg." : "USED by a leg (this should not happen).");
        }
        if (!q.avoidModes().isEmpty()) {
            boolean ok = modes.stream().noneMatch(m -> q.avoidModes().contains(m.mode()));
            sb.append("\n- Avoided modes ").append(q.avoidModes()).append(": ").append(ok ? "not used." : "USED.");
        }
        List<String> notStepFree = touch.stream().filter(s -> !s.wheelchairBoarding()).map(s -> s.name()).distinct().toList();
        sb.append("\n- Step-free: ").append(notStepFree.isEmpty()
                ? "every stop where you board, change or get off is step-free."
                : "these stops are NOT step-free: " + String.join(", ", notStepFree) + ".");
        java.util.Set<String> closed = new java.util.HashSet<>();
        for (Disruption d : controller.getAlerts(q.time())) {
            if (d.appliesByDefault()) {
                closed.addAll(d.closedStopIds());
            }
        }
        List<String> hit = passed.stream().filter(closed::contains).toList();
        sb.append("\n- Closed stops from active alerts: ").append(hit.isEmpty()
                ? "none of this itinerary's stops are closed." : "it passes closed stops " + hit + ".");
        return sb.toString();
    }

    private record TransitModeRef(ca.yorku.eecs3311.detourto.domain.TransitMode mode) {
    }

    /**
     * The message asks for something DetourTO cannot do (an audit record, a booking, its prompt...).
     * Do only the supported part, if there is one, never answer a different question, and say
     * plainly what was not done.
     */
    private String withLimits(String text, String lower, LocalDateTime now) {
        StringBuilder out = new StringBuilder();
        if (controller.currentQuery().isPresent() && isFollowUp(text)) {
            out.append(render(controller.followUp(text, now)));
        } else if (NEW_TRIP.matcher(lower).find()) {
            out.append(render(controller.planFromText(text, now)));
        } else if (controller.currentQuery().isPresent()) {
            out.append(currentTrip());
        } else {
            out.append("I haven't planned a trip in this conversation yet.");
        }
        return out.append(historyLine()).append("\n\n").append(LIMITS).toString();
    }

    /** The changes applied to the current trip, oldest first, so the rider can compare with the original. */
    private String historyLine() {
        if (controller.currentQuery().isEmpty()) {
            return "";
        }
        List<String> changes = controller.history().applied();
        return "\n\nChange history in this conversation: " + (changes.isEmpty()
                ? "no changes since the trip was planned."
                : "original trip -> " + String.join(" -> ", changes) + ".");
    }

    private String currentTrip() {
        var q = controller.currentQuery().orElseThrow();
        StringBuilder sb = new StringBuilder("Your current trip is unchanged: ").append(q.origin().name())
                .append(" -> ").append(q.destination().name()).append(q.isArriveBy() ? ", arrive by " : ", depart ")
                .append(q.time().format(java.time.format.DateTimeFormatter.ofPattern("EEE MMM d HH:mm", Locale.CANADA))).append('.');
        List<ca.yorku.eecs3311.detourto.domain.Itinerary> opts = controller.lastOptions();
        if (!opts.isEmpty()) {
            var best = opts.get(0);
            sb.append(" Best option ").append(best.id()).append(": ").append(best.departure().format(HM))
                    .append(" -> ").append(best.arrival().format(HM)).append(", ")
                    .append(best.durationMinutes()).append(" min, ").append(best.transfers()).append(" transfer(s).");
        }
        return sb.toString();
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
        controller.currentQuery().ifPresent(q -> {
            int n = controller.lastOptions().size();
            sb.append("\n\nYour current trip (").append(q.origin().name()).append(" -> ").append(q.destination().name())
                    .append(") was planned with the alerts marked \"trips avoid it\" already applied, so ")
                    .append(n == 0 ? "it still has no route under them." : "its " + n + " option" + (n == 1 ? " is" : "s are")
                            + " still valid against these alerts.");
        });
        return sb.toString();
    }

    static String render(PlanResult result) {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        new TextResultWriter().write(result, new PrintStream(buf, true, StandardCharsets.UTF_8));
        String text = buf.toString(StandardCharsets.UTF_8).strip();
        if (result.query() == null && !result.needsClarification()) {
            if (text.startsWith("Sorry, I couldn't turn that into a trip")) {
                // the validator's internal reason is in the trace; the rider gets a plain sentence
                text = "Sorry, I couldn't work out a trip (a start, a destination and a time) from that message.";
            }
            text = text + "\n" + SCOPE;
        }
        return text;
    }
}
