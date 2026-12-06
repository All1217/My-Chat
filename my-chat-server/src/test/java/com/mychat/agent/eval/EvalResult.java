package com.mychat.agent.eval;

import com.mychat.agent.api.AgentRunResult;

/** 一条用例的执行结果。 */
public record EvalResult(EvalCase evalCase, AgentRunResult result, long elapsedMs) {
}
