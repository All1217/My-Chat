package com.mychat.agent.eval;

import com.mychat.agent.api.AgentRunResult;

import java.util.List;

/** 一条用例的执行结果；guardRules 记录命中的 LoopGuard 规则。 */
public record EvalResult(EvalCase evalCase, AgentRunResult result, long elapsedMs,
                         List<String> guardRules) {

    /** 固化规则集合。 */
    public EvalResult {
        guardRules = guardRules == null ? List.of() : List.copyOf(guardRules);
    }
}
