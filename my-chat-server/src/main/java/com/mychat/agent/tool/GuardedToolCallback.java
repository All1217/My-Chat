package com.mychat.agent.tool;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.common.ChatStreamEvent;
import com.mychat.utils.TurnStreamContext;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.metadata.ToolMetadata;

import java.util.Map;
import java.util.function.Supplier;

/**
 * 工具级守门：白名单双保险、参数/结果尺寸限制、真实调用计数与耗时。
 * <p>
 * 同时是工具明细事件的唯一合适发射点：这里同时持有工具名、参数、结果与耗时。
 * 只有在主聊天回合内（{@link TurnStreamContext} 存在）才发，后台场景静默跳过。
 */
public final class GuardedToolCallback implements ToolCallback {

    /** 参数解析用的共享 mapper；仅做只读反序列化，线程安全。 */
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final ToolCallback delegate;
    private final String toolGroupId;
    private final AgentScenarioProfile profile;
    private final ToolPolicy toolPolicy;
    private final ToolExecutionGuard guard;

    /** 包装一个真实工具回调。 */
    public GuardedToolCallback(ToolCallback delegate, String toolGroupId,
                               AgentScenarioProfile profile, ToolPolicy toolPolicy,
                               ToolExecutionGuard guard) {
        this.delegate = delegate;
        this.toolGroupId = toolGroupId;
        this.profile = profile;
        this.toolPolicy = toolPolicy;
        this.guard = guard;
    }

    /** 转发工具定义。 */
    @Override
    public ToolDefinition getToolDefinition() {
        return delegate.getToolDefinition();
    }

    /** 转发工具元数据。 */
    @Override
    public ToolMetadata getToolMetadata() {
        return delegate.getToolMetadata();
    }

    /** 无 ToolContext 的调用。 */
    @Override
    public String call(String toolInput) {
        return invoke(toolInput, () -> delegate.call(toolInput));
    }

    /** 带 ToolContext 的调用；必须转发上下文，避免丢失 workDir 等参数。 */
    @Override
    public String call(String toolInput, ToolContext toolContext) {
        return invoke(toolInput, () -> delegate.call(toolInput, toolContext));
    }

    /** 校验后执行，前后各发一条工具明细事件并记录真实调用。 */
    private String invoke(String toolInput, Supplier<String> invocation) {
        toolPolicy.requireAllowed(profile, toolGroupId);
        guard.checkParameters(toolInput);
        String name = getToolDefinition().name();
        TurnStreamContext context = TurnStreamContext.current();
        String stepId = context == null ? null : context.stepId();
        String toolCallId = emitCall(context, stepId, name, toolInput);
        long startedAt = System.nanoTime();
        try {
            String result = guard.limitResult(invocation.get());
            emitResult(context, stepId, toolCallId, name, true, result, elapsedMs(startedAt));
            return result;
        } catch (RuntimeException exception) {
            emitResult(context, stepId, toolCallId, name, false,
                    exception.getMessage(), elapsedMs(startedAt));
            throw exception;
        } finally {
            ToolInvocationContext.record(name, elapsedMs(startedAt));
        }
    }

    /**
     * 发 tool_call；不在回合内返回 {@code null}，后续结果事件据此跳过。
     */
    private String emitCall(TurnStreamContext context, String stepId,
                            String name, String toolInput) {
        if (context == null) {
            return null;
        }
        int index = ToolInvocationContext.nextToolSeq();
        String id = (stepId != null ? stepId : "turn") + "-tool-" + index;
        context.emit(ChatStreamEvent.toolCall(
                context.turnId(), context.seq(), id, name, parseArgs(toolInput), stepId));
        return id;
    }

    /** 发 tool_result；预览统一走截断，避免大文件撑爆客户端。 */
    private void emitResult(TurnStreamContext context, String stepId, String toolCallId,
                            String name, boolean ok, String raw, long elapsedMs) {
        if (context == null || toolCallId == null) {
            return;
        }
        String[] truncated = ChatStreamEvent.truncatePreview(raw);
        context.emit(ChatStreamEvent.toolResult(
                context.turnId(), context.seq(), toolCallId, name, ok,
                truncated[0], Boolean.parseBoolean(truncated[1]), stepId, elapsedMs));
    }

    /** 参数尽量结构化成 Map，失败退化为脱敏原文。 */
    private static Object parseArgs(String toolInput) {
        if (toolInput == null || toolInput.isBlank()) {
            return Map.of();
        }
        try {
            return MAPPER.readValue(toolInput, new TypeReference<Map<String, Object>>() {
            });
        } catch (Exception ignored) {
            return ChatStreamEvent.rawArgs(toolInput);
        }
    }

    /** 纳秒转毫秒。 */
    private static long elapsedMs(long startedAtNanos) {
        return (System.nanoTime() - startedAtNanos) / 1_000_000L;
    }
}
