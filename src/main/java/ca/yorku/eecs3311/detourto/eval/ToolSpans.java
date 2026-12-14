package ca.yorku.eecs3311.detourto.eval;

import ca.yorku.eecs3311.detourto.agent.ToolCall;
import ca.yorku.eecs3311.detourto.agent.ToolObserver;
import ca.yorku.eecs3311.detourto.agent.ToolResult;
import java.util.function.Supplier;

/** Records each executed tool call (name, arguments, result) as an {@code execute_tool} span. */
final class ToolSpans implements ToolObserver {

    private final Supplier<StepTrace> current;

    ToolSpans(Supplier<StepTrace> current) {
        this.current = current;
    }

    @Override
    public void toolExecuted(ToolCall call, ToolResult result, long startMillis, long endMillis) {
        StepTrace trace = current.get();
        if (trace == null) {
            return;
        }
        SpanRecord span = trace.child("execute_tool " + call.toolName(), SpanRecord.KIND_INTERNAL,
                        StepTrace.millisToNanos(startMillis))
                .put("gen_ai.operation.name", "execute_tool")
                .put("gen_ai.tool.name", call.toolName())
                .put("gen_ai.tool.call.arguments", TracingLLMClient.json(call.arguments()))
                .put("gen_ai.tool.call.result", result.toJson());
        span.endNanos = Math.max(StepTrace.millisToNanos(endMillis), span.startNanos);
        span.error = !result.ok();
    }
}
