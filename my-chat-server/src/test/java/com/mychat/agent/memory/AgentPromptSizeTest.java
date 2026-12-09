package com.mychat.agent.memory;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.agent.api.AgentRunContext;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.context.DefaultContextAssembler;
import com.mychat.agent.runtime.AgentDecisionContext;
import com.mychat.agent.runtime.ScenarioCompletionPolicyRegistry;
import com.mychat.agent.runtime.StructuredDecisionEngine;
import com.mychat.agent.scenario.ScenarioDeclarations;
import com.mychat.agent.trace.AgentTracePublisher;
import com.mychat.config.AgentMemoryProperties;
import com.mychat.entity.po.AgentRunMemory;
import com.mychat.mapper.AgentRunMemoryMapper;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 字符口径 before/after 测量：legacy vs working-set，写 target/agent-prompt-size/report.md。 */
class AgentPromptSizeTest {

    /** 长任务与重附件场景必须变短，并落一份可读报告。 */
    @Test
    void shouldReportPromptSizeReduction() throws Exception {
        List<Row> rows = new ArrayList<>();
        rows.add(measure("PAPER_RESEARCH", "研究任务", 700, 2_500, 3));
        rows.add(measure("MAIN_CHAT", "带附件任务", 16_000, 800, 3));
        rows.add(measure("WORKSPACE_AUDIT", "审计任务", 500, 500, 3));

        StringBuilder report = new StringBuilder("# 运行工作集 prompt 字符对比\n\n")
                .append("| 场景 | legacy | working-set | 降幅 |\n")
                .append("| --- | ---: | ---: | ---: |\n");
        for (Row row : rows) {
            report.append("| ").append(row.scenario()).append(" | ")
                    .append(row.legacy()).append(" | ").append(row.working())
                    .append(" | ").append(row.delta()).append("% |\n");
        }
        Path dir = Path.of("target", "agent-prompt-size");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("report.md"), report.toString(), StandardCharsets.UTF_8);

        assertThat(rows.get(0).working()).isLessThan(rows.get(0).legacy());
        assertThat(rows.get(1).working()).isLessThan(rows.get(1).legacy());
    }

    /** 单场景测量：同一份步骤分别用 legacy / working-set 决策一次。 */
    private Row measure(String scenario, String goal, int contextChars, int observationChars,
                        int steps) {
        AgentScenarioProfile profile = ScenarioDeclarations.profile(
                com.mychat.agent.api.AgentScenarioId.valueOf(scenario));
        List<AgentStepResult> completed = new ArrayList<>();
        for (int index = 1; index <= steps; index++) {
            completed.add(new AgentStepResult(index, "general",
                    AgentStepResult.Status.SUCCEEDED, "观察".repeat(observationChars / 2),
                    null, Map.of("toolCalls", 0)));
        }
        String contextText = "背景".repeat(contextChars / 2);
        AgentRunContext context = new AgentRunContext("run-" + scenario,
                profile.scenarioId(), "conv", null, null, null, null, Map.of());
        AgentRunRequest request = new AgentRunRequest(goal, context,
                Map.of("contextText", contextText));
        AgentDecisionContext decisionContext = new AgentDecisionContext(
                request, profile, completed, steps + 1, 0);

        int legacy = promptChars(profile, decisionContext, null);
        int working = promptChars(profile, decisionContext, memory(scenario, completed));
        return new Row(scenario, legacy, working,
                Math.round((legacy - working) * 1000.0 / legacy) / 10.0);
    }

    /** 用给定记忆跑一次决策并返回实际 prompt 字符数。 */
    private int promptChars(AgentScenarioProfile profile, AgentDecisionContext context,
                            WorkingMemoryStore store) {
        PromptCaptureChatModel model = new PromptCaptureChatModel();
        AgentTracePublisher trace = new AgentTracePublisher(List.of());
        StructuredDecisionEngine engine;
        if (store == null) {
            engine = new StructuredDecisionEngine(
                    ChatClient.builder(model).build(), trace, new ObjectMapper(),
                    new ScenarioCompletionPolicyRegistry(List.of()));
        } else {
            AgentMemoryProperties properties = new AgentMemoryProperties();
            properties.setMode("working-set");
            properties.setScenarios(Set.of(profile.scenarioId().name()));
            properties.setMaxTotalChars(2_000);
            engine = new StructuredDecisionEngine(
                    ChatClient.builder(model).build(), trace, new ObjectMapper(),
                    new ScenarioCompletionPolicyRegistry(List.of()), properties, store,
                    new WorkingMemoryAssembler(new DefaultContextAssembler()));
        }
        engine.decide(context);
        return model.lastPrompt().length();
    }

    /** 构造带目标与步骤的记忆。 */
    private WorkingMemoryStore memory(String scenario, List<AgentStepResult> steps) {
        AgentRunMemoryMapper mapper = mock(AgentRunMemoryMapper.class);
        List<AgentRunMemory> rows = new ArrayList<>();
        when(mapper.upsert(any())).thenAnswer(invocation -> {
            rows.add(invocation.getArgument(0));
            return 1;
        });
        when(mapper.selectList(any())).thenAnswer(invocation -> new ArrayList<>(rows));
        PersistentWorkingMemoryStore store = new PersistentWorkingMemoryStore(mapper);
        store.recordGoal("run-" + scenario, "目标");
        ObservationGovernor governor = new ObservationGovernor();
        Map<String, Integer> seen = new java.util.HashMap<>();
        for (AgentStepResult step : steps) {
            ObservationDigest digest = governor.govern(step, seen);
            seen.put(digest.dedupeKey(), step.index());
            store.record("run-" + scenario, step, digest);
        }
        return store;
    }

    /** 一行测量结果。 */
    private record Row(String scenario, int legacy, int working, double delta) {
    }
}
