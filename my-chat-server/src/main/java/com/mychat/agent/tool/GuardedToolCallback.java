package com.mychat.agent.tool;

import com.mychat.agent.api.AgentScenarioProfile;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.metadata.ToolMetadata;

import java.util.function.Supplier;

/** 工具级守门：白名单双保险、参数/结果尺寸限制、真实调用计数与耗时。 */
public final class GuardedToolCallback implements ToolCallback {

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

    /** 校验后执行并记录真实调用。 */
    private String invoke(String toolInput, Supplier<String> invocation) {
        toolPolicy.requireAllowed(profile, toolGroupId);
        guard.checkParameters(toolInput);
        long startedAt = System.nanoTime();
        try {
            return guard.limitResult(invocation.get());
        } finally {
            long elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L;
            ToolInvocationContext.record(getToolDefinition().name(), elapsedMs);
        }
    }
}
