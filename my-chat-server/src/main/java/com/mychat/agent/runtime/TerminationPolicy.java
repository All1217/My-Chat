package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentFailureCode;
import com.mychat.agent.api.AgentRunRequest;

/** 预算与外部信号的统一裁决：命中时返回终止结论，否则返回 null。 */
final class TerminationPolicy {

    /** 检查取消、暂停、耗时与 token 预算；判定顺序与历史行为一致。 */
    Termination check(AgentRunRequest request, AgentRunControl runControl, UsageLedger usage,
                      long startedAt) {
        if (Boolean.TRUE.equals(request.parameters().get("cancelled"))
                || runControl.isCancelled(request.context().runId())) {
            return new Termination(AgentFailureCode.CANCELLED, "", "运行已取消");
        }
        if (Boolean.TRUE.equals(request.parameters().get("paused"))) {
            return new Termination(AgentFailureCode.PAUSED_BY_SIGNAL, "", "运行已暂停");
        }
        long elapsed = System.currentTimeMillis() - startedAt;
        if (elapsed > longNumber(request.parameters().get("maxDurationMs"), Long.MAX_VALUE)) {
            return new Termination(AgentFailureCode.DURATION_BUDGET, "", "超过耗时预算");
        }
        if (Boolean.TRUE.equals(request.parameters().get("enforceTokens"))
                && usage.tokens() > longNumber(
                request.parameters().get("maxTokens"), Long.MAX_VALUE)) {
            return new Termination(AgentFailureCode.TOKEN_BUDGET, "", "超过 token 预算");
        }
        return null;
    }

    /** 把配置值安全转换为非负长整数。 */
    private long longNumber(Object value, long fallback) {
        return value instanceof Number number ? Math.max(0, number.longValue()) : fallback;
    }
}
