package com.mychat.agent.memory;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.agent.api.AgentAction;
import com.mychat.agent.api.AgentRunContext;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.context.DefaultContextAssembler;
import com.mychat.agent.runtime.ActionExecutionJournal;
import com.mychat.agent.runtime.ActionOutputContractRegistry;
import com.mychat.agent.runtime.ActionRegistry;
import com.mychat.agent.runtime.AgentActionHandler;
import com.mychat.agent.runtime.AgentDecision;
import com.mychat.agent.runtime.AgentLoop;
import com.mychat.agent.runtime.AgentRunControl;
import com.mychat.agent.runtime.AnswerPolicyRegistry;
import com.mychat.agent.runtime.LoopGuard;
import com.mychat.agent.runtime.ObservationAnswerPolicy;
import com.mychat.agent.runtime.PaperBatchAnswerPolicy;
import com.mychat.agent.runtime.ScenarioCompletionPolicyRegistry;
import com.mychat.agent.runtime.StructuredDecisionEngine;
import com.mychat.agent.scenario.ScenarioDeclarations;
import com.mychat.agent.trace.AgentTracePublisher;
import com.mychat.config.AgentApprovalProperties;
import com.mychat.config.AgentMemoryProperties;
import com.mychat.mapper.AgentRunMemoryMapper;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** 真实 AgentLoop + Recorder：第一步 legacy，第二步起发工作集。 */
class WorkingMemoryAgentLoopTest {

    /** 两步 run 成功，第二步 prompt 明显短于第一步。 */
    @Test
    void shouldGovernSecondStepPrompt() {
        AgentRunMemoryMapper mapper = mock(AgentRunMemoryMapper.class);
        List<com.mychat.entity.po.AgentRunMemory> rows = new java.util.ArrayList<>();
        org.mockito.Mockito.when(mapper.upsert(org.mockito.ArgumentMatchers.any()))
                .thenAnswer(invocation -> {
                    rows.add(invocation.getArgument(0));
                    return 1;
                });
        org.mockito.Mockito.when(mapper.selectList(org.mockito.ArgumentMatchers.any()))
                .thenAnswer(invocation -> new java.util.ArrayList<>(rows));
        PersistentWorkingMemoryStore store = new PersistentWorkingMemoryStore(mapper);
        AgentScenarioProfile profile = ScenarioDeclarations.profile(
                com.mychat.agent.api.AgentScenarioId.PAPER_RESEARCH);
        AgentMemoryProperties properties = new AgentMemoryProperties();
        properties.setMode("working-set");
        properties.setScenarios(Set.of("PAPER_RESEARCH"));
        properties.setMaxTotalChars(2_000);

        PromptCaptureChatModel model = new PromptCaptureChatModel(
                "{\"actionId\":\"general\",\"instruction\":\"先查资料\","
                        + "\"parameters\":{},\"finish\":false,\"finalOutput\":\"\","
                        + "\"reason\":\"需要材料\"}",
                "{\"actionId\":\"\",\"instruction\":\"\",\"parameters\":{},"
                        + "\"finish\":true,\"finalOutput\":\"OK\",\"reason\":\"done\"}");
        StructuredDecisionEngine engine = new StructuredDecisionEngine(
                org.springframework.ai.chat.client.ChatClient.builder(model).build(),
                new AgentTracePublisher(List.of()), new ObjectMapper(),
                new ScenarioCompletionPolicyRegistry(List.of()), properties, store,
                new WorkingMemoryAssembler(new DefaultContextAssembler()));
        WorkingMemoryRecorder recorder = new WorkingMemoryRecorder(store,
                new ObservationGovernor());
        AgentLoop loop = new AgentLoop(
                new ActionRegistry(List.of(new LongObservationAction("general"))),
                new AnswerPolicyRegistry(List.of(
                        new PaperBatchAnswerPolicy("paper-research", Set.of("general")))),
                new LoopGuard(), List.of(recorder), new NoopJournal(),
                new NoopControl(), new AgentApprovalProperties(),
                new ActionOutputContractRegistry(List.of()),
                new AgentTracePublisher(List.of()));

        String contextText = "很长的背景材料".repeat(1_000);
        AgentRunContext context = new AgentRunContext("run-loop",
                profile.scenarioId(), "conv", null, null, null, null, Map.of());
        AgentRunRequest request = new AgentRunRequest("整理周报", context,
                new LinkedHashMap<>(Map.of("contextText", contextText)));
        // 第一轮动作，第二轮 finish
        AgentRunResult result = loop.run(request, profile, engine, List.of());

        assertThat(result.status()).isEqualTo(AgentRunResult.Status.SUCCEEDED);
        assertThat(result.output()).isEqualTo("观察内容".repeat(400));
        assertThat(rows).as("持久化行").isNotEmpty();
        assertThat(rows).extracting(com.mychat.entity.po.AgentRunMemory::getKind)
                .as("持久化分区").contains("FACT");
        assertThat(store.load("run-loop").active(MemoryKind.FACT)).isNotEmpty();
        assertThat(store.load("run-loop").active(MemoryKind.ARTIFACT)).isNotEmpty();
        assertThat(model.prompts()).hasSize(2);
        assertThat(model.prompts().get(0)).contains(contextText);
        assertThat(model.prompts().get(1)).contains("运行工作集").doesNotContain(contextText);
        assertThat(model.prompts().get(1).length())
                .isLessThan(model.prompts().get(0).length());
    }

    /** 固定长观察动作。 */
    private record LongObservationAction(String id) implements AgentActionHandler {

        /** 动作描述。 */
        @Override
        public AgentAction action() {
            return new AgentAction(id, id, "{}", "text",
                    AgentAction.SideEffectLevel.READ_ONLY);
        }

        /** 长观察。 */
        @Override
        public AgentStepResult handle(
                AgentRunRequest request, AgentDecision decision, int stepIndex) {
            return new AgentStepResult(stepIndex, id, AgentStepResult.Status.SUCCEEDED,
                    "观察内容".repeat(400), null, Map.of("toolCalls", 0));
        }
    }

    /** 不阻断动作。 */
    private static final class NoopJournal implements ActionExecutionJournal {

        /** 放行。 */
        @Override
        public Preparation prepare(AgentRunRequest request, AgentDecision decision,
                                   AgentAction action, int stepIndex) {
            return new Preparation("key", null, null);
        }

        /** 不审批。 */
        @Override
        public void requestApproval(AgentRunRequest request, AgentDecision decision,
                                    AgentAction action, int stepIndex, String idempotencyKey) {
        }

        /** 不依赖审批。 */
        @Override
        public boolean isApproved(AgentRunRequest request, int stepIndex, String actionId) {
            return false;
        }
    }

    /** 不取消。 */
    private static final class NoopControl implements AgentRunControl {

        /** 永不取消。 */
        @Override
        public boolean isCancelled(String runId) {
            return false;
        }

        /** 无需实现。 */
        @Override
        public void cancel(String runId) {
        }
    }
}
