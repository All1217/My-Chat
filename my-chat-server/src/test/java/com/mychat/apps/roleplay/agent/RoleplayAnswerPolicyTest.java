package com.mychat.apps.roleplay.agent;

import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentRunContext;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.runtime.AgentDecision;
import com.mychat.agent.runtime.RoleplayAnswerPolicy;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 角色扮演答复必须取动作观察，不能被 Planner 的 finalOutput 覆盖。 */
class RoleplayAnswerPolicyTest {

    /** finish 的 finalOutput 是「已回复」时，返回 roleplay 动作正文。 */
    @Test
    void shouldPreferRoleplayObservation() {
        RoleplayAnswerPolicy policy = new RoleplayAnswerPolicy();
        AgentRunRequest request = new AgentRunRequest("你好", context(), Map.of());
        AgentDecision decision = new AgentDecision("finish", "", Map.of(), true, "已回复", "");
        List<AgentStepResult> steps = List.of(
                new AgentStepResult(1, "roleplay", AgentStepResult.Status.SUCCEEDED,
                        "（她抬头看了你一眼）你来了。", null, Map.of()));

        assertThat(policy.answer(request, decision, steps)).isEqualTo("（她抬头看了你一眼）你来了。");
    }

    /** 没有动作观察时才回退 finish 正文。 */
    @Test
    void shouldFallbackToFinalOutput() {
        RoleplayAnswerPolicy policy = new RoleplayAnswerPolicy();
        AgentRunRequest request = new AgentRunRequest("你好", context(), Map.of());
        AgentDecision decision = new AgentDecision("finish", "", Map.of(), true, "兜底", "");

        assertThat(policy.answer(request, decision, List.of())).isEqualTo("兜底");
    }

    /** roleplay 动作成功即终止本回合；其它动作不终止。 */
    @Test
    void shouldTerminateOnlyAfterRoleplayAction() {
        RoleplayAnswerPolicy policy = new RoleplayAnswerPolicy();

        assertThat(policy.terminatesAfterAction("roleplay")).isTrue();
        assertThat(policy.terminatesAfterAction("finish")).isFalse();
        assertThat(policy.terminatesAfterAction("read")).isFalse();
        assertThat(policy.terminatesAfterAction(null)).isFalse();
    }

    /** 没有成功 roleplay 观察时不允许 finish（避免输出占位「已回复」）；有成功观察才允许。 */
    @Test
    void shouldRequireRoleplayObservationBeforeFinish() {
        RoleplayAnswerPolicy policy = new RoleplayAnswerPolicy();
        AgentDecision finish = new AgentDecision("finish", "", Map.of(), true, "已回复", "");
        AgentStepResult ok = new AgentStepResult(1, "roleplay", AgentStepResult.Status.SUCCEEDED,
                "（她抬头看了你一眼）你来了。", null, Map.of());
        AgentStepResult failed = new AgentStepResult(1, "roleplay", AgentStepResult.Status.FAILED,
                "", "simulated", Map.of());

        assertThat(policy.allowsFinish(finish, List.of())).isFalse();
        assertThat(policy.allowsFinish(finish, null)).isFalse();
        assertThat(policy.allowsFinish(finish, List.of(failed))).isFalse();
        assertThat(policy.allowsFinish(finish, List.of(ok))).isTrue();
    }

    /** 最小运行上下文。 */
    private AgentRunContext context() {
        return new AgentRunContext("rp-test", AgentScenarioId.ROLEPLAY, "rps-test",
                null, null, null, "rps-test", Map.of("mode", "roleplay"));
    }
}
