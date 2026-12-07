package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentAction;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.quality.AgentQualityPolicyRegistry;
import com.mychat.agent.tool.ToolCatalog;
import com.mychat.apps.papertrade.tools.PaperDecisionTools;
import com.mychat.apps.papertrade.tools.PaperDecisionWriteTools;
import com.mychat.apps.papertrade.tools.PaperMarketReadTools;
import com.mychat.apps.papertrade.tools.PaperNoteBatchTools;
import com.mychat.apps.papertrade.tools.PaperResearchNoteTools;
import com.mychat.apps.papertrade.tools.PaperResearchReadTools;
import com.mychat.apps.papertrade.tools.PaperResearchRunTools;
import com.mychat.apps.papertrade.tools.PaperStageSummaryTools;
import com.mychat.apps.papertrade.tools.PaperStrategyReadTools;
import com.mychat.apps.papertrade.tools.PaperTradeExecTools;
import com.mychat.config.AgentApprovalProperties;
import com.mychat.tools.FileTools;
import com.mychat.tools.ShellTool;
import com.mychat.tools.WebSearchTools;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 启动期 8 类引用校验：正向接受 8 个生产 Profile，反向逐个拦截漏改。 */
class AgentProfileConsistencyTest {

    private final AgentRuntimeConfiguration configuration = new AgentRuntimeConfiguration();

    /** 生产 AnswerPolicy / QualityPolicy bean 能解析 8 个 Profile 的策略 id。 */
    @Test
    void shouldResolveRealPolicyBeans() {
        List<AgentScenarioProfile> profiles = allProfiles();
        AnswerPolicyRegistry answers = new AnswerPolicyRegistry(List.of(
                new MainChatAnswerPolicy(),
                new DirectAnswerPolicy(),
                configuration.paperWarehouseAnalystAnswerPolicy(),
                configuration.paperTradeEvaluatorAnswerPolicy(),
                configuration.marketEvidenceAnswerPolicy(),
                configuration.roleplayAnswerPolicy(),
                configuration.interviewScoreAnswerPolicy(),
                configuration.paperResearchAnswerPolicy(),
                configuration.paperTraderAnswerPolicy()));
        AgentQualityPolicyRegistry qualities = new AgentQualityPolicyRegistry(List.of(
                configuration.noneAgentQualityPolicy(),
                configuration.mainChatAgentQualityPolicy(),
                configuration.explicitRubricAgentQualityPolicy(mock(ChatClient.class)),
                configuration.scoreReviewAgentQualityPolicy(mock(ChatClient.class))));

        assertThatCode(() -> checker(profiles, actions(profiles), realToolCatalog(),
                answers, qualities, workflows(true)))
                .doesNotThrowAnyException();
    }

    /** 8 个生产 Profile 必须全部通过。 */
    @Test
    void shouldAcceptAllProductionProfiles() {
        List<AgentScenarioProfile> profiles = allProfiles();

        assertThatCode(() -> checker(profiles, actions(profiles), realToolCatalog(),
                policies(true), quality(true), workflows(true)))
                .doesNotThrowAnyException();
    }

    /** 枚举值没有对应 Profile 时启动失败。 */
    @Test
    void shouldRejectMissingScenarioProfile() {
        List<AgentScenarioProfile> profiles = new ArrayList<>(allProfiles());
        profiles.removeIf(profile -> profile.scenarioId() == AgentScenarioId.MAIN_CHAT);

        assertThatThrownBy(() -> checker(profiles, actions(profiles), realToolCatalog(),
                policies(true), quality(true), workflows(true)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("MAIN_CHAT");
    }

    /** allowedTools 引用未登记工具组时启动失败。 */
    @Test
    void shouldRejectUnknownAllowedTool() {
        List<AgentScenarioProfile> profiles = replaceMainChat(
                profile -> profile.allowedTools(Set.of("bad-tool")));

        assertThatThrownBy(() -> checker(profiles, actions(profiles), realToolCatalog(),
                policies(true), quality(true), workflows(true)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("MAIN_CHAT")
                .hasMessageContaining("bad-tool");
    }

    /** answerPolicy 不可解析时启动失败。 */
    @Test
    void shouldRejectUnknownAnswerPolicy() {
        List<AgentScenarioProfile> profiles = replaceMainChat(
                profile -> profile.answerPolicy("bad-answer"));

        assertThatThrownBy(() -> checker(profiles, actions(profiles), realToolCatalog(),
                policiesRejecting("bad-answer"), quality(true), workflows(true)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("MAIN_CHAT")
                .hasMessageContaining("bad-answer");
    }

    /** qualityPolicy 不可解析时启动失败。 */
    @Test
    void shouldRejectUnknownQualityPolicy() {
        List<AgentScenarioProfile> profiles = replaceMainChat(
                profile -> profile.qualityPolicy("bad-quality"));

        assertThatThrownBy(() -> checker(profiles, actions(profiles), realToolCatalog(),
                policies(true), qualityRejecting("bad-quality"), workflows(true)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("MAIN_CHAT")
                .hasMessageContaining("bad-quality");
    }

    /** workflowStrategy 不可解析时启动失败。 */
    @Test
    void shouldRejectUnknownWorkflowStrategy() {
        List<AgentScenarioProfile> profiles = replaceMainChat(
                profile -> profile.workflowStrategy("bad-workflow"));

        assertThatThrownBy(() -> checker(profiles, actions(profiles), realToolCatalog(),
                policies(true), quality(true), workflowsRejecting("bad-workflow")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("MAIN_CHAT")
                .hasMessageContaining("bad-workflow");
    }

    /** 没有允许动作的场景没有意义，启动失败。 */
    @Test
    void shouldRejectEmptyAllowedActions() {
        List<AgentScenarioProfile> profiles = replaceMainChat(
                profile -> profile.allowedActions(Set.of()));

        assertThatThrownBy(() -> checker(profiles, actions(profiles), realToolCatalog(),
                policies(true), quality(true), workflows(true)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("MAIN_CHAT")
                .hasMessageContaining("allowedActions");
    }

    /** 组装被测校验器。 */
    private AgentProfileConsistencyChecker checker(
            List<AgentScenarioProfile> profiles, List<AgentActionHandler> actions,
            ToolCatalog catalog, AnswerPolicyRegistry answers,
            AgentQualityPolicyRegistry qualities, WorkflowRunner workflows) {
        return new AgentProfileConsistencyChecker(
                new ScenarioProfileRegistry(profiles), new ActionRegistry(actions), catalog,
                new AgentApprovalProperties(), answers, qualities, workflows);
    }

    /** 用给定 Profile 生成覆盖全部 allowedActions 的哑动作。 */
    private static List<AgentActionHandler> actions(List<AgentScenarioProfile> profiles) {
        Map<String, AgentActionHandler> handlers = new LinkedHashMap<>();
        for (AgentScenarioProfile profile : profiles) {
            for (String actionId : profile.allowedActions()) {
                handlers.putIfAbsent(actionId, handler(actionId));
            }
        }
        return List.copyOf(handlers.values());
    }

    /** 用真实 ToolCatalog 的 15 个工具组做正向校验，避免"从 Profile 派生 Catalog"的自洽检查。 */
    private static ToolCatalog realToolCatalog() {
        return new ToolCatalog(
                mock(FileTools.class),
                mock(ShellTool.class),
                mock(WebSearchTools.class),
                mock(PaperStageSummaryTools.class),
                mock(PaperDecisionTools.class),
                mock(PaperResearchRunTools.class),
                mock(PaperResearchNoteTools.class),
                mock(PaperNoteBatchTools.class),
                mock(PaperDecisionWriteTools.class),
                mock(PaperTradeExecTools.class),
                mock(PaperMarketReadTools.class),
                mock(PaperResearchReadTools.class),
                mock(PaperStrategyReadTools.class));
    }

    /** 可指定是否解析成功的 answerPolicy 注册表。 */
    private static AnswerPolicyRegistry policies(boolean resolved) {
        AnswerPolicyRegistry registry = mock(AnswerPolicyRegistry.class);
        when(registry.contains(anyString())).thenReturn(resolved);
        return registry;
    }

    /** 默认全部可解析，只有指定 id 不可解析。 */
    private static AnswerPolicyRegistry policiesRejecting(String id) {
        AnswerPolicyRegistry registry = policies(true);
        when(registry.contains(id)).thenReturn(false);
        return registry;
    }

    /** 可指定是否解析成功的质量策略注册表。 */
    private static AgentQualityPolicyRegistry quality(boolean resolved) {
        AgentQualityPolicyRegistry registry = mock(AgentQualityPolicyRegistry.class);
        when(registry.contains(anyString())).thenReturn(resolved);
        return registry;
    }

    /** 默认全部可解析，只有指定 id 不可解析。 */
    private static AgentQualityPolicyRegistry qualityRejecting(String id) {
        AgentQualityPolicyRegistry registry = quality(true);
        when(registry.contains(id)).thenReturn(false);
        return registry;
    }

    /** 可指定是否解析成功的工作流分发器。 */
    private static WorkflowRunner workflows(boolean resolved) {
        WorkflowRunner runner = mock(WorkflowRunner.class);
        when(runner.supports(anyString())).thenReturn(resolved);
        return runner;
    }

    /** 默认全部可解析，只有指定 id 不可解析。 */
    private static WorkflowRunner workflowsRejecting(String id) {
        WorkflowRunner runner = workflows(true);
        when(runner.supports(id)).thenReturn(false);
        return runner;
    }

    /** 用 MAIN_CHAT 的副本替换列表中同场景元素，保留其余 7 个。 */
    private List<AgentScenarioProfile> replaceMainChat(
            Consumer<AgentScenarioProfile.Builder> customizer) {
        List<AgentScenarioProfile> profiles = new ArrayList<>();
        for (AgentScenarioProfile profile : allProfiles()) {
            profiles.add(profile.scenarioId() == AgentScenarioId.MAIN_CHAT
                    ? copy(profile, customizer) : profile);
        }
        return profiles;
    }

    /** 逐字段复制 Profile 后应用变更。 */
    @SuppressWarnings("deprecation")
    private static AgentScenarioProfile copy(
            AgentScenarioProfile source, Consumer<AgentScenarioProfile.Builder> customizer) {
        AgentScenarioProfile.Builder builder = AgentScenarioProfile.builder(source.scenarioId())
                .version(source.version())
                .allowedActions(source.allowedActions())
                .allowedTools(source.allowedTools())
                .maxSteps(source.maxSteps())
                .maxToolCalls(source.maxToolCalls())
                .outputType(source.outputType())
                .answerPolicy(source.answerPolicy())
                .workflowStrategy(source.workflowStrategy())
                .memoryPolicy(source.memoryPolicy())
                .contextPolicy(source.contextPolicy())
                .qualityPolicy(source.qualityPolicy())
                .systemConstraint(source.systemConstraint())
                .plannerGuidance(source.plannerGuidance())
                .finalOutputLimit(source.finalOutputLimit());
        customizer.accept(builder);
        return builder.build();
    }

    /** 测试用哑动作。 */
    private static AgentActionHandler handler(String id) {
        return new AgentActionHandler() {
            /** 动作描述。 */
            @Override
            public AgentAction action() {
                return new AgentAction(id, id, "{}", "text",
                        AgentAction.SideEffectLevel.READ_ONLY);
            }

            /** 不执行。 */
            @Override
            public AgentStepResult handle(
                    AgentRunRequest request, AgentDecision decision, int stepIndex) {
                throw new UnsupportedOperationException();
            }
        };
    }

    /** 8 个正式场景。 */
    private List<AgentScenarioProfile> allProfiles() {
        return List.of(
                configuration.mainChatRuntimeProfile(),
                configuration.roleplayRuntimeProfile(),
                configuration.marketAnalysisRuntimeProfile(),
                configuration.interviewerRuntimeProfile(),
                configuration.paperResearchRuntimeProfile(),
                configuration.paperTraderRuntimeProfile(),
                configuration.paperWarehouseAnalystRuntimeProfile(),
                configuration.paperTradeEvaluatorRuntimeProfile());
    }
}
