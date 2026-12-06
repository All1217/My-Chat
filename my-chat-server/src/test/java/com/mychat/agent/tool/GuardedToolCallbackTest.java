package com.mychat.agent.tool;

import com.mychat.agent.api.AgentAction;
import com.mychat.agent.api.AgentScenarioProfile;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 工具级守门装饰器：白名单、计数、参数/结果限制与 ToolContext 转发。 */
class GuardedToolCallbackTest {

    /** 正常调用应放行、计数并登记工具名。 */
    @Test
    void shouldDelegateAndCountInvocation() {
        ToolPolicy policy = mock(ToolPolicy.class);
        ToolExecutionGuard guard = new ToolExecutionGuard(policy);
        AgentScenarioProfile profile = profile(Set.of("paper-note-batch"));
        when(policy.requireAllowed(profile, "paper-note-batch"))
                .thenReturn(descriptor("paper-note-batch"));
        GuardedToolCallback callback = new GuardedToolCallback(
                delegate("upsertResearchCards", "ok", new AtomicReference<>()),
                "paper-note-batch", profile, policy, guard);

        ToolInvocationContext.enter("run", 1);
        try {
            assertThat(callback.call("{}")).isEqualTo("ok");
            assertThat(ToolInvocationContext.count()).isEqualTo(1);
            assertThat(ToolInvocationContext.names()).containsExactly("upsertResearchCards");
        } finally {
            ToolInvocationContext.clear();
        }
    }

    /** 不在场景白名单的工具应被拒绝。 */
    @Test
    void shouldRejectToolOutsideProfile() {
        ToolPolicy policy = mock(ToolPolicy.class);
        ToolExecutionGuard guard = new ToolExecutionGuard(policy);
        AgentScenarioProfile profile = profile(Set.of("paper-note-batch"));
        when(policy.requireAllowed(profile, "paper-trade-exec"))
                .thenThrow(new SecurityException("场景不允许工具: paper-trade-exec"));
        GuardedToolCallback callback = new GuardedToolCallback(
                delegate("placePaperOrder", "ok", new AtomicReference<>()),
                "paper-trade-exec", profile, policy, guard);

        assertThatThrownBy(() -> callback.call("{}"))
                .isInstanceOf(SecurityException.class)
                .hasMessageContaining("paper-trade-exec");
    }

    /** 超尺寸参数应在执行前被拒绝。 */
    @Test
    void shouldRejectOversizedParameters() {
        ToolPolicy policy = mock(ToolPolicy.class);
        ToolExecutionGuard guard = new ToolExecutionGuard(policy);
        AgentScenarioProfile profile = profile(Set.of("paper-note-batch"));
        when(policy.requireAllowed(profile, "paper-note-batch"))
                .thenReturn(descriptor("paper-note-batch"));
        GuardedToolCallback callback = new GuardedToolCallback(
                delegate("upsertResearchCards", "ok", new AtomicReference<>()),
                "paper-note-batch", profile, policy, guard);

        assertThatThrownBy(() -> callback.call("x".repeat(32_001)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("尺寸限制");
    }

    /** 超尺寸结果应被截断。 */
    @Test
    void shouldTruncateOversizedResult() {
        ToolPolicy policy = mock(ToolPolicy.class);
        ToolExecutionGuard guard = new ToolExecutionGuard(policy);
        AgentScenarioProfile profile = profile(Set.of("paper-note-batch"));
        when(policy.requireAllowed(profile, "paper-note-batch"))
                .thenReturn(descriptor("paper-note-batch"));
        GuardedToolCallback callback = new GuardedToolCallback(
                delegate("upsertResearchCards", "x".repeat(64_001), new AtomicReference<>()),
                "paper-note-batch", profile, policy, guard);

        assertThat(callback.call("{}")).endsWith("[结果已截断]");
    }

    /** 带 ToolContext 的重载必须转发原始上下文。 */
    @Test
    void shouldForwardToolContext() {
        ToolPolicy policy = mock(ToolPolicy.class);
        ToolExecutionGuard guard = new ToolExecutionGuard(policy);
        AgentScenarioProfile profile = profile(Set.of("file"));
        when(policy.requireAllowed(profile, "file")).thenReturn(descriptor("file"));
        AtomicReference<ToolContext> captured = new AtomicReference<>();
        GuardedToolCallback callback = new GuardedToolCallback(
                delegate("readFile", "ok", captured), "file", profile, policy, guard);

        callback.call("{}", new ToolContext(Map.of("workDir", "D:/workspace")));

        assertThat(captured.get().getContext())
                .containsEntry("workDir", "D:/workspace");
    }

    /** 构造带单个工具组的 Profile。 */
    private AgentScenarioProfile profile(Set<String> tools) {
        return new AgentScenarioProfile(
                com.mychat.agent.api.AgentScenarioId.MAIN_CHAT, "test",
                Set.of("general"), tools, 3, 3, "text", "direct");
    }

    /** 构造工具描述。 */
    private ToolDescriptor descriptor(String id) {
        return new ToolDescriptor(id, "papertrade", AgentAction.SideEffectLevel.READ_ONLY, null);
    }

    /** 构造 Fake ToolCallback；ToolContext 重载记录上下文。 */
    private ToolCallback delegate(String name, String result, AtomicReference<ToolContext> captured) {
        ToolDefinition definition = ToolDefinition.builder()
                .name(name)
                .description("test tool")
                .inputSchema("{}")
                .build();
        return new ToolCallback() {
            /** 返回固定定义。 */
            @Override
            public ToolDefinition getToolDefinition() {
                return definition;
            }

            /** 返回固定结果。 */
            @Override
            public String call(String toolInput) {
                return result;
            }

            /** 记录上下文后再返回结果。 */
            @Override
            public String call(String toolInput, ToolContext toolContext) {
                captured.set(toolContext);
                return result;
            }
        };
    }
}
