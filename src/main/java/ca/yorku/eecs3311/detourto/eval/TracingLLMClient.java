package ca.yorku.eecs3311.detourto.eval;

import ca.yorku.eecs3311.detourto.agent.LLMClient;
import ca.yorku.eecs3311.detourto.agent.LLMResponse;
import ca.yorku.eecs3311.detourto.agent.Message;
import ca.yorku.eecs3311.detourto.agent.ToolCall;
import ca.yorku.eecs3311.detourto.agent.ToolSpec;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Decorator around any {@link LLMClient}: records each model call as a {@code chat} span with the
 * messages sent, the answer (text and tool calls) and the token counts, then returns the real
 * answer unchanged. Outside an evaluation step it just delegates.
 */
public final class TracingLLMClient implements LLMClient {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final LLMClient inner;
    private final Supplier<StepTrace> current;

    public TracingLLMClient(LLMClient inner, Supplier<StepTrace> current) {
        this.inner = inner;
        this.current = current;
    }

    @Override
    public String describe() {
        return inner.describe();
    }

    @Override
    public LLMResponse complete(List<Message> msgs, List<ToolSpec> tools, String system) {
        StepTrace trace = current.get();
        if (trace == null) {
            return inner.complete(msgs, tools, system);
        }
        String[] provider = providerAndModel(inner.describe());
        SpanRecord span = trace.child("chat " + provider[1], SpanRecord.KIND_CLIENT, StepTrace.now())
                .put("gen_ai.operation.name", "chat")
                .put("gen_ai.system", provider[0])
                .put("gen_ai.provider.name", provider[0])
                .put("gen_ai.request.model", provider[1])
                .put("gen_ai.input.messages", inputMessages(msgs, system));
        try {
            LLMResponse r = inner.complete(msgs, tools, system);
            span.put("gen_ai.output.messages", outputMessages(r))
                    .put("gen_ai.usage.input_tokens", r.inputTokens())
                    .put("gen_ai.usage.output_tokens", r.outputTokens());
            return r;
        } catch (RuntimeException e) {
            span.error = true;
            span.statusMessage = e.getClass().getSimpleName() + ": " + e.getMessage();
            throw e;
        } finally {
            span.endNanos = StepTrace.now();
        }
    }

    static String[] providerAndModel(String described) {
        int slash = described == null ? -1 : described.indexOf('/');
        if (slash < 0) {
            return new String[] {described == null ? "unknown" : described, described == null ? "unknown" : described};
        }
        return new String[] {described.substring(0, slash), described.substring(slash + 1)};
    }

    static String inputMessages(List<Message> msgs, String system) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (system != null && !system.isBlank()) {
            out.add(Map.of("role", "system", "content", system));
        }
        for (Message m : msgs) {
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("role", m.role().name().toLowerCase());
            o.put("content", m.content());
            if (!m.toolCalls().isEmpty()) {
                o.put("tool_calls", toolCalls(m.toolCalls()));
            }
            if (m.toolCallId() != null) {
                o.put("tool_call_id", m.toolCallId());
            }
            if (m.toolName() != null) {
                o.put("name", m.toolName());
            }
            out.add(o);
        }
        return json(out);
    }

    static String outputMessages(LLMResponse r) {
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("role", "assistant");
        o.put("content", r.text());
        if (!r.toolCalls().isEmpty()) {
            o.put("tool_calls", toolCalls(r.toolCalls()));
        }
        return json(List.of(o));
    }

    private static List<Map<String, Object>> toolCalls(List<ToolCall> calls) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (ToolCall c : calls) {
            out.add(Map.of("id", c.id() == null ? "" : c.id(), "type", "function",
                    "function", Map.of("name", c.toolName(), "arguments", json(c.arguments()))));
        }
        return out;
    }

    static String json(Object o) {
        try {
            return JSON.writeValueAsString(o);
        } catch (JsonProcessingException e) {
            return "null";
        }
    }
}
