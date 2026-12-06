package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentAction;
import com.mychat.agent.api.AgentRunContext;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.config.AgentApprovalProperties;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** 动作工具组命中 ask-tools 时的审批前置判定。 */
class AgentLoopToolApprovalTest {

    /** 工具组命中 ask-tools 时应在执行前暂停等待审批。 */
    @Test
    void shouldWaitForApprovalWhenActionDeclaresAskTool() {
        AtomicInteger executed = new AtomicInteger();
        AgentActionHandler handler = handler("paper_research",
                Set.of("paper-note-batch"), AgentAction.SideEffectLevel.READ_ONLY, executed);
        FakeJournal journal = new FakeJournal(false);
        AgentLoop loop = loop(List.of(handler), approval(List.of("paper-note-batch")), journal);

        AgentRunResult result = loop.run(
                request(Map.of()), profile(Set.of("paper_research")),
                context -> AgentDecision.action("paper_research", "落库卡片", Map.of()));

        assertThat(result.status()).isEqualTo(AgentRunResult.Status.WAITING_APPROVAL);
        assertThat(result.metrics()).containsEntry("terminationReason", "APPROVAL_WAIT");
        assertThat(journal.approvalRequests.get()).isEqualTo(1);
        assertThat(executed.get()).isZero();
    }

    /** 已批准时不应再次暂停，动作正常执行。 */
    @Test
    void shouldExecuteWhenApproved() {
        AtomicInteger executed = new AtomicInteger();
        AgentActionHandler handler = handler("paper_research",
                Set.of("paper-note-batch"), AgentAction.SideEffectLevel.READ_ONLY, executed);
        FakeJournal journal = new FakeJournal(true);
        AgentLoop loop = loop(List.of(handler), approval(List.of("paper-note-batch")), journal);

        AgentRunResult result = loop.run(
                request(Map.of()), profile(Set.of("paper_research")),
                context -> context.completedSteps().isEmpty()
                        ? AgentDecision.action("paper_research", "落库卡片", Map.of())
                        : AgentDecision.finish("done"));

        assertThat(result.status()).isEqualTo(AgentRunResult.Status.SUCCEEDED);
        assertThat(executed.get()).isEqualTo(1);
        assertThat(journal.approvalRequests.get()).isZero();
    }

    /** 动作级 HIGH_RISK_WRITE 仍走原有审批路径。 */
    @Test
    void shouldKeepHighRiskActionApproval() {
        AtomicInteger executed = new AtomicInteger();
        AgentActionHandler handler = handler("danger",
                Set.of(), AgentAction.SideEffectLevel.HIGH_RISK_WRITE, executed);
        FakeJournal journal = new FakeJournal(false);
        AgentLoop loop = loop(List.of(handler), approval(List.of()), journal);

        AgentRunResult result = loop.run(
                request(Map.of()), profile(Set.of("danger")),
                context -> AgentDecision.action("danger", "危险动作", Map.of()));

        assertThat(result.status()).isEqualTo(AgentRunResult.Status.WAITING_APPROVAL);
        assertThat(executed.get()).isZero();
    }

    /** 暂停、批准、再次进入同一步时动作只执行一次。 */
    @Test
    void shouldExecuteExactlyOnceAfterApprovalAndResume() {
        AtomicInteger executed = new AtomicInteger();
        AgentActionHandler handler = handler("paper_research",
                Set.of("paper-note-batch"), AgentAction.SideEffectLevel.READ_ONLY, executed);
        MutableJournal journal = new MutableJournal();
        AgentLoop loop = loop(List.of(handler), approval(List.of("paper-note-batch")), journal);

        DecisionEngine engine = context -> context.completedSteps().isEmpty()
                ? AgentDecision.action("paper_research", "落库卡片", Map.of())
                : AgentDecision.finish("done");
        AgentRunResult first = loop.run(
                request(Map.of()), profile(Set.of("paper_research")), engine);
        assertThat(first.status()).isEqualTo(AgentRunResult.Status.WAITING_APPROVAL);
        assertThat(executed.get()).isZero();

        journal.approve();
        AgentRunResult second = loop.run(
                request(Map.of()), profile(Set.of("paper_research")), engine);

        assertThat(second.status()).isEqualTo(AgentRunResult.Status.SUCCEEDED);
        assertThat(executed.get()).isEqualTo(1);
        assertThat(journal.approvalRequests.get()).isEqualTo(1);
    }

    /** 创建审批配置。 */
    private AgentApprovalProperties approval(List<String> askTools) {
        AgentApprovalProperties properties = new AgentApprovalProperties();
        properties.setAskTools(askTools);
        return properties;
    }

    /** 创建待测循环。 */
    private AgentLoop loop(List<AgentActionHandler> handlers, AgentApprovalProperties approval,
                           ActionExecutionJournal journal) {
        return new AgentLoop(
                new ActionRegistry(handlers),
                new AnswerPolicyRegistry(List.of(new DirectAnswerPolicy())),
                new LoopGuard(),
                List.of(),
                journal,
                new NoopRunControl(),
                approval);
    }

    /** 创建带工具组声明的 Fake Action。 */
    private AgentActionHandler handler(String id, Set<String> toolGroups,
                                       AgentAction.SideEffectLevel level, AtomicInteger executed) {
        return new AgentActionHandler() {
            /** 动作描述。 */
            @Override
            public AgentAction action() {
                return new AgentAction(id, id, "{}", "text", level);
            }

            /** 声明的工具组。 */
            @Override
            public Set<String> toolGroups() {
                return toolGroups;
            }

            /** 记录执行次数。 */
            @Override
            public AgentStepResult handle(AgentRunRequest request, AgentDecision decision, int stepIndex) {
                executed.incrementAndGet();
                return new AgentStepResult(stepIndex, id, AgentStepResult.Status.SUCCEEDED,
                        "done", null, Map.of("toolCalls", 1));
            }
        };
    }

    /** 创建测试请求。 */
    private AgentRunRequest request(Map<String, Object> parameters) {
        AgentRunContext context = new AgentRunContext("run", AgentScenarioId.MAIN_CHAT,
                "conversation", null, null, null, null, Map.of());
        return new AgentRunRequest("goal", context, parameters);
    }

    /** 创建测试 Profile。 */
    private AgentScenarioProfile profile(Set<String> actions) {
        return new AgentScenarioProfile(AgentScenarioId.MAIN_CHAT, "test", actions, Set.of(),
                3, 3, "text", "direct");
    }

    /** 可切换批准状态的执行日志。 */
    private static final class FakeJournal implements ActionExecutionJournal {

        private final boolean approved;
        private final AtomicInteger approvalRequests = new AtomicInteger();

        private FakeJournal(boolean approved) {
            this.approved = approved;
        }

        /** 放行准备。 */
        @Override
        public Preparation prepare(AgentRunRequest request, AgentDecision decision,
                                   AgentAction action, int stepIndex) {
            return new Preparation("key", null, null);
        }

        /** 记录审批请求。 */
        @Override
        public void requestApproval(AgentRunRequest request, AgentDecision decision,
                                    AgentAction action, int stepIndex, String idempotencyKey) {
            approvalRequests.incrementAndGet();
        }

        /** 返回配置的批准状态。 */
        @Override
        public boolean isApproved(AgentRunRequest request, int stepIndex, String actionId) {
            return approved;
        }
    }

    /** 可切换批准状态的执行日志。 */
    private static final class MutableJournal implements ActionExecutionJournal {

        private final AtomicInteger approvalRequests = new AtomicInteger();
        private volatile boolean approved;

        /** 模拟人工批准。 */
        private void approve() {
            this.approved = true;
        }

        /** 放行准备。 */
        @Override
        public Preparation prepare(AgentRunRequest request, AgentDecision decision,
                                   AgentAction action, int stepIndex) {
            return new Preparation("key", null, null);
        }

        /** 记录审批请求。 */
        @Override
        public void requestApproval(AgentRunRequest request, AgentDecision decision,
                                    AgentAction action, int stepIndex, String idempotencyKey) {
            approvalRequests.incrementAndGet();
        }

        /** 返回当前批准状态。 */
        @Override
        public boolean isApproved(AgentRunRequest request, int stepIndex, String actionId) {
            return approved;
        }
    }

    /** 不提供取消的控制器。 */
    private static final class NoopRunControl implements AgentRunControl {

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
