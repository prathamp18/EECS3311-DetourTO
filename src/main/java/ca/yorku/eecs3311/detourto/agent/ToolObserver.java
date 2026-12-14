package ca.yorku.eecs3311.detourto.agent;

/** Observer of executed tool calls (arguments, result and wall-clock times in milliseconds). */
@FunctionalInterface
public interface ToolObserver {
    void toolExecuted(ToolCall call, ToolResult result, long startMillis, long endMillis);
}
