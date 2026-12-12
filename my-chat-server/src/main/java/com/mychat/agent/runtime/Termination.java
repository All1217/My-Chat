package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentFailureCode;
import com.mychat.agent.api.AgentRunResult;

/**
 * 一次运行的终止结论：失败码决定终态，答复与错误文本随行。
 * <p>
 * 状态不再由调用方另写一份，统一从 {@link AgentFailureCode#status()} 推导。
 */
record Termination(AgentFailureCode code, String output, String error) {

    /** 对应的运行终态。 */
    AgentRunResult.Status status() {
        return code.status();
    }

    /** 正常完成。 */
    static Termination finished(String output) {
        return new Termination(AgentFailureCode.DECISION_FINISH, output, null);
    }
}
