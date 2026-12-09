package com.mychat.agent.memory;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.agent.api.AgentRunContext;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.context.DefaultContextAssembler;
import com.mychat.agent.runtime.AgentDecision;
import com.mychat.agent.runtime.AgentDecisionContext;
import com.mychat.agent.runtime.ScenarioCompletionPolicyRegistry;
import com.mychat.agent.runtime.StructuredDecisionEngine;
import com.mychat.agent.scenario.ScenarioDeclarations;
import com.mychat.agent.trace.AgentTracePublisher;
import com.mychat.config.AgentMemoryProperties;
import com.mychat.mapper.AgentRunMemoryMapper;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 引擎接入：工作集应显著缩短 prompt，legacy 逐字不变，装配异常 fail-open。 */
class StructuredDecisionEngineMemoryTest {

    private final AgentScenarioProfile profile = ScenarioDeclarations.profile(
            com.mychat.agent.api.AgentScenarioId.PAPER_RESEARCH);
    private final String longContext = "背景材料".repeat(1_000);

    /** 同一输入下，工作集 prompt 明显短于 legacy。 */
    @Test
    void shouldReducePromptInWorkingSetMode() {
        String legacyPrompt = decide(properties("legacy", Set.of(), Set.of()), false);
        String workingPrompt = decide(properties("working-set",
                Set.of("PAPER_RESEARCH"), Set.of()), false);

        assertThat(legacyPrompt).contains(longContext);
        assertThat(workingPrompt)
                .contains("运行工作集")
                .contains("目标与约束")
                .doesNotContain(longContext);
        assertThat(workingPrompt.length()).isLessThan(legacyPrompt.length());
    }

    /** shadow 模式仍发 legacy，prompt 与 legacy 相同。 */
    @Test
    void shouldSendLegacyInShadowMode() {
        String legacyPrompt = decide(properties("legacy", Set.of(), Set.of()), false);
        String shadowPrompt = decide(properties("working-set", Set.of(),
                Set.of("PAPER_RESEARCH")), false);

        assertThat(shadowPrompt).isEqualTo(legacyPrompt);
    }

    /** 存储异常时回落 legacy，不抛错。 */
    @Test
    void shouldFailOpenWhenStoreBroken() {
        String prompt = decide(properties("working-set",
                Set.of("PAPER_RESEARCH"), Set.of()), true);

        assertThat(prompt).contains(longContext);
    }

    /** 恢复/驱逐后 recent 为空，必须用 completedSteps 重建最近窗口。 */
    @Test
    void shouldRebuildRecentOnResume() {
        WorkingMemoryStore store = mock(WorkingMemoryStore.class);
        RunWorkingMemory memory = new RunWorkingMemory("run-memory");
        memory.add(new MemoryItem(MemoryKind.GOAL, "goal", 0, MemoryStatus.ACTIVE,
                "整理周报", Map.of(), 10));
        when(store.load("run-memory")).thenReturn(memory);

        PromptCaptureChatModel model = new PromptCaptureChatModel();
        AgentMemoryProperties properties = properties("working-set",
                Set.of("PAPER_RESEARCH"), Set.of());
        StructuredDecisionEngine engine = new StructuredDecisionEngine(
                ChatClient.builder(model).build(), new AgentTracePublisher(List.of()),
                new ObjectMapper(), new ScenarioCompletionPolicyRegistry(List.of()),
                properties, store, new WorkingMemoryAssembler(new DefaultContextAssembler()));

        engine.decide(context());

        assertThat(model.lastPrompt())
                .contains("最近步骤")
                .contains("s2 [file/SUCCEEDED]");
    }

    /** 工作集模式下动作决策附带 Worker 摘要，供 Worker 替代完整 contextText。 */
    @Test
    void shouldAttachWorkerBriefToActionDecision() {
        PromptCaptureChatModel model = new PromptCaptureChatModel(
                "{\"actionId\":\"paper_research\",\"instruction\":\"继续\",\"parameters\":{},"
                        + "\"finish\":false,\"finalOutput\":\"\",\"reason\":\"需要材料\"}");
        StructuredDecisionEngine engine = new StructuredDecisionEngine(
                ChatClient.builder(model).build(), new AgentTracePublisher(List.of()),
                new ObjectMapper(), new ScenarioCompletionPolicyRegistry(List.of()),
                properties("working-set", Set.of("PAPER_RESEARCH"), Set.of()),
                store(false), new WorkingMemoryAssembler(new DefaultContextAssembler()));

        AgentDecision decision = engine.decide(context());

        assertThat(decision.parameters().get("workerBrief")).isNotNull();
        assertThat(String.valueOf(decision.parameters().get("workerBrief")))
                .contains("运行工作集");
    }

    /** 执行一次决策并返回实际发送的 prompt。 */
    private String decide(AgentMemoryProperties properties, boolean brokenStore) {
        PromptCaptureChatModel model = new PromptCaptureChatModel();
        ChatClient chatClient = ChatClient.builder(model).build();
        WorkingMemoryStore store = store(brokenStore);
        AgentMemoryProperties props = properties;
        StructuredDecisionEngine engine = new StructuredDecisionEngine(
                chatClient, new AgentTracePublisher(List.of()), new ObjectMapper(),
                new ScenarioCompletionPolicyRegistry(List.of()), props, store,
                new WorkingMemoryAssembler(new DefaultContextAssembler()));
        AgentDecision decision = engine.decide(context());
        assertThat(decision.finish()).isTrue();
        return model.lastPrompt();
    }

    /** 有记忆的存储；broken 时 load 抛错。 */
    private WorkingMemoryStore store(boolean broken) {
        if (broken) {
            WorkingMemoryStore brokenStore = mock(WorkingMemoryStore.class);
            when(brokenStore.load("run-memory")).thenThrow(new IllegalStateException("db down"));
            return brokenStore;
        }
        AgentRunMemoryMapper mapper = mock(AgentRunMemoryMapper.class);
        PersistentWorkingMemoryStore store = new PersistentWorkingMemoryStore(mapper);
        store.recordGoal("run-memory", "整理周报");
        store.recordPlan("run-memory", 1, "补齐年度数据", "缺少对比");
        AgentStepResult first = new AgentStepResult(1, "search",
                AgentStepResult.Status.SUCCEEDED, "搜索结果".repeat(200), null, Map.of());
        store.record("run-memory", first,
                new ObservationGovernor().govern(first, Map.of()));
        AgentStepResult second = new AgentStepResult(2, "file",
                AgentStepResult.Status.SUCCEEDED, "文件内容".repeat(200), null, Map.of());
        store.record("run-memory", second,
                new ObservationGovernor().govern(second, Map.of()));
        return store;
    }

    /** 两步已完成、第三步决策。 */
    private AgentDecisionContext context() {
        AgentRunContext runContext = new AgentRunContext("run-memory",
                profile.scenarioId(), "conv", null, null, null, null, Map.of());
        AgentRunRequest request = new AgentRunRequest("整理周报", runContext,
                Map.of("contextText", longContext));
        List<AgentStepResult> steps = List.of(
                new AgentStepResult(1, "search", AgentStepResult.Status.SUCCEEDED,
                        "搜索结果".repeat(200), null, Map.of()),
                new AgentStepResult(2, "file", AgentStepResult.Status.SUCCEEDED,
                        "文件内容".repeat(200), null, Map.of()));
        return new AgentDecisionContext(request, profile, steps, 3, 0);
    }

    /** 配置。 */
    private static AgentMemoryProperties properties(String mode, Set<String> scenarios,
                                                    Set<String> shadow) {
        AgentMemoryProperties properties = new AgentMemoryProperties();
        properties.setMode(mode);
        properties.setScenarios(scenarios);
        properties.setShadowScenarios(shadow);
        properties.setMaxTotalChars(2_000);
        properties.setTailSteps(2);
        return properties;
    }
}
