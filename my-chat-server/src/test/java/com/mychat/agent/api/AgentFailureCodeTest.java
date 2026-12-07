package com.mychat.agent.api;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** 失败码契约测试：名称、可降级集合与历史字符串兼容。 */
class AgentFailureCodeTest {

    /** 固化 12 个终止原因，避免新增/改名破坏 papertrade 的重试判断。 */
    @Test
    void shouldKeepHistoricalTerminationNamesStable() {
        assertThat(Arrays.stream(AgentFailureCode.values()).map(Enum::name).collect(Collectors.toSet()))
                .containsExactlyInAnyOrder(
                        "DECISION_FINISH", "DECISION_ERROR", "GUARD_PAUSED",
                        "STEP_BUDGET", "TOOL_BUDGET", "TOKEN_BUDGET", "DURATION_BUDGET",
                        "ACTION_NOT_ALLOWED", "PREPARE_BLOCKED", "APPROVAL_WAIT",
                        "CANCELLED", "PAUSED_BY_SIGNAL");
    }

    /** 主链路只对 6 种非成功且可收束的失败产出降级答复。 */
    @Test
    void shouldExposeDegradableFailureCodes() {
        Set<AgentFailureCode> degradable = Arrays.stream(AgentFailureCode.values())
                .filter(AgentFailureCode::degradable)
                .collect(Collectors.toSet());
        assertThat(degradable).containsExactlyInAnyOrder(
                AgentFailureCode.DECISION_ERROR,
                AgentFailureCode.GUARD_PAUSED,
                AgentFailureCode.STEP_BUDGET,
                AgentFailureCode.TOOL_BUDGET,
                AgentFailureCode.TOKEN_BUDGET,
                AgentFailureCode.DURATION_BUDGET);
    }

    /** 只有决策失败允许上层做有界重试。 */
    @Test
    void shouldMarkOnlyDecisionErrorRetryable() {
        assertThat(AgentFailureCode.DECISION_ERROR.retryable()).isTrue();
        assertThat(Arrays.stream(AgentFailureCode.values())
                .filter(code -> code != AgentFailureCode.DECISION_ERROR)
                .noneMatch(AgentFailureCode::retryable)).isTrue();
    }

    /** 历史上出现过的字符串仍可安全解析。 */
    @Test
    void shouldParseHistoricalNames() {
        assertThat(AgentFailureCode.fromName("STEP_BUDGET")).isEqualTo(AgentFailureCode.STEP_BUDGET);
        assertThat(AgentFailureCode.fromName("NOT_A_CODE")).isNull();
        assertThat(AgentFailureCode.fromName(null)).isNull();
    }
}
