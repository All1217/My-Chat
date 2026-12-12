package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentFailureCode;
import com.mychat.agent.api.AgentRunResult;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** 终止结论的终态由失败码唯一推导：12 个码逐个锁定，避免状态与码两处各写一份。 */
class TerminationStatusTest {

    /** 每个失败码对应的运行终态。 */
    @Test
    void shouldDeriveStatusFromFailureCode() {
        assertThat(statusOf(AgentFailureCode.DECISION_FINISH))
                .isEqualTo(AgentRunResult.Status.SUCCEEDED);
        assertThat(statusOf(AgentFailureCode.DECISION_ERROR))
                .isEqualTo(AgentRunResult.Status.FAILED);
        assertThat(statusOf(AgentFailureCode.ACTION_NOT_ALLOWED))
                .isEqualTo(AgentRunResult.Status.FAILED);
        assertThat(statusOf(AgentFailureCode.GUARD_PAUSED))
                .isEqualTo(AgentRunResult.Status.PAUSED);
        assertThat(statusOf(AgentFailureCode.PREPARE_BLOCKED))
                .isEqualTo(AgentRunResult.Status.PAUSED);
        assertThat(statusOf(AgentFailureCode.PAUSED_BY_SIGNAL))
                .isEqualTo(AgentRunResult.Status.PAUSED);
        assertThat(statusOf(AgentFailureCode.STEP_BUDGET))
                .isEqualTo(AgentRunResult.Status.BUDGET_EXHAUSTED);
        assertThat(statusOf(AgentFailureCode.TOOL_BUDGET))
                .isEqualTo(AgentRunResult.Status.BUDGET_EXHAUSTED);
        assertThat(statusOf(AgentFailureCode.TOKEN_BUDGET))
                .isEqualTo(AgentRunResult.Status.BUDGET_EXHAUSTED);
        assertThat(statusOf(AgentFailureCode.DURATION_BUDGET))
                .isEqualTo(AgentRunResult.Status.BUDGET_EXHAUSTED);
        assertThat(statusOf(AgentFailureCode.APPROVAL_WAIT))
                .isEqualTo(AgentRunResult.Status.WAITING_APPROVAL);
        assertThat(statusOf(AgentFailureCode.CANCELLED))
                .isEqualTo(AgentRunResult.Status.CANCELLED);
    }

    /** 正常完成码携带答复、无错误文本。 */
    @Test
    void shouldKeepOutputForFinishedRun() {
        Termination termination = Termination.finished("done");

        assertThat(termination.status()).isEqualTo(AgentRunResult.Status.SUCCEEDED);
        assertThat(termination.output()).isEqualTo("done");
        assertThat(termination.error()).isNull();
    }

    /** 由失败码构造终止结论并取其终态。 */
    private AgentRunResult.Status statusOf(AgentFailureCode code) {
        return new Termination(code, "", "reason").status();
    }
}
