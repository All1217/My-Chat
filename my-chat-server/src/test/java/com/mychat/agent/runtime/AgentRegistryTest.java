package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentAction;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.tool.ToolCatalog;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 动态注册表配置错误测试。 */
class AgentRegistryTest {

    /** 验证重复 Action ID 会在启动期失败。 */
    @Test
    void shouldRejectDuplicateActions() {
        AgentActionHandler first = handler("same");
        AgentActionHandler second = handler("same");

        assertThatThrownBy(() -> new ActionRegistry(List.of(first, second)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("same");
    }

    /** 验证 Profile 不可引用未知 Action。 */
    @Test
    void shouldRejectUnknownProfileAction() {
        AgentScenarioProfile profile = new AgentScenarioProfile(
                AgentScenarioId.MAIN_CHAT, "test", Set.of("missing"),
                Set.of(), 2, 0, "text", "direct");
        ScenarioProfileRegistry profiles = ScenarioProfileRegistry.ofProfiles(List.of(profile));

        assertThatThrownBy(() -> new AgentProfileConsistencyChecker(
                profiles, new ActionRegistry(List.of()),
                org.mockito.Mockito.mock(com.mychat.agent.tool.ToolCatalog.class),
                new com.mychat.config.AgentApprovalProperties(),
                answers(), quality(), workflows()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("missing");
    }

    /** 验证动作声明的工具组必须在 ToolCatalog 登记。 */
    @Test
    void shouldRejectUnknownToolGroup() {
        AgentActionHandler handler = new AgentActionHandler() {
            /** 返回动作描述。 */
            @Override
            public AgentAction action() {
                return new AgentAction("paper_research", "", "{}", "text",
                        AgentAction.SideEffectLevel.READ_ONLY);
            }

            /** 声明未登记的工具组。 */
            @Override
            public Set<String> toolGroups() {
                return Set.of("missing-tool");
            }

            /** 测试不执行该方法。 */
            @Override
            public AgentStepResult handle(AgentRunRequest request, AgentDecision decision, int stepIndex) {
                throw new UnsupportedOperationException();
            }
        };
        AgentScenarioProfile profile = new AgentScenarioProfile(
                AgentScenarioId.MAIN_CHAT, "test", Set.of("paper_research"),
                Set.of(), 2, 0, "text", "direct");
        ScenarioProfileRegistry profiles = ScenarioProfileRegistry.ofProfiles(List.of(profile));
        ToolCatalog catalog = mock(ToolCatalog.class);
        when(catalog.ids()).thenReturn(Set.of("paper-note-batch"));

        assertThatThrownBy(() -> new AgentProfileConsistencyChecker(
                profiles, new ActionRegistry(List.of(handler)), catalog,
                new com.mychat.config.AgentApprovalProperties(),
                answers(), quality(), workflows()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("missing-tool");
    }

    /** 验证 ask-tools 中的工具组必须在 ToolCatalog 登记，避免安全开关静默失效。 */
    @Test
    void shouldRejectUnknownAskTool() {
        AgentScenarioProfile profile = new AgentScenarioProfile(
                AgentScenarioId.MAIN_CHAT, "test", Set.of("general"),
                Set.of(), 2, 0, "text", "direct");
        ScenarioProfileRegistry profiles = ScenarioProfileRegistry.ofProfiles(List.of(profile));
        ToolCatalog catalog = mock(ToolCatalog.class);
        when(catalog.ids()).thenReturn(Set.of("paper-note-batch"));
        com.mychat.config.AgentApprovalProperties approval =
                new com.mychat.config.AgentApprovalProperties();
        approval.setAskTools(List.of("missing-ask"));

        assertThatThrownBy(() -> new AgentProfileConsistencyChecker(
                profiles, new ActionRegistry(List.of(handler("general"))), catalog, approval,
                answers(), quality(), workflows()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("missing-ask");
    }

    /** 所有策略 id 都视为可解析，聚焦被测校验项。 */
    private static AnswerPolicyRegistry answers() {
        AnswerPolicyRegistry registry = mock(AnswerPolicyRegistry.class);
        when(registry.contains(anyString())).thenReturn(true);
        return registry;
    }

    /** 所有质量策略 id 都视为可解析。 */
    private static com.mychat.agent.quality.AgentQualityPolicyRegistry quality() {
        com.mychat.agent.quality.AgentQualityPolicyRegistry registry =
                mock(com.mychat.agent.quality.AgentQualityPolicyRegistry.class);
        when(registry.contains(anyString())).thenReturn(true);
        return registry;
    }

    /** 所有工作流策略 id 都视为可解析。 */
    private static WorkflowRunner workflows() {
        WorkflowRunner runner = mock(WorkflowRunner.class);
        when(runner.supports(anyString())).thenReturn(true);
        return runner;
    }

    /** 创建无需执行的 Fake Handler。 */
    private AgentActionHandler handler(String id) {
        return new AgentActionHandler() {
            /** 返回动作描述。 */
            @Override
            public AgentAction action() {
                return new AgentAction(id, "", "{}", "text", AgentAction.SideEffectLevel.READ_ONLY);
            }

            /** 测试不执行该方法。 */
            @Override
            public AgentStepResult handle(AgentRunRequest request, AgentDecision decision, int stepIndex) {
                throw new UnsupportedOperationException();
            }
        };
    }
}
