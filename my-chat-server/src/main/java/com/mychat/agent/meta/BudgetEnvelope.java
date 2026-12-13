package com.mychat.agent.meta;

import com.mychat.agent.api.AgentMetaPolicy;
import com.mychat.agent.api.AgentScenarioProfile;

/**
 * 步数包络：把 {@code maxSteps} 从硬天花板降为 floor，代码只守 ceiling。
 * <p>
 * 扩张必须同时满足四条硬条件（次数、有进展、分数带、剩余时间与 token），任一不满足就拒绝。
 */
public final class BudgetEnvelope {

    /** 单 Run 最多扩张次数，写死不开放给 Profile。 */
    private static final int MAX_EXTENSIONS = 2;
    /** 扩张后至少要能再跑一步的时间余量。 */
    private static final long MIN_REMAINING_MS = 40_000L;

    private final int floor;
    private final int ceiling;
    private final AgentMetaPolicy.BudgetPolicy policy;
    private int grants;

    /** 由 Profile 声明与请求预算构造。 */
    private BudgetEnvelope(int floor, int ceiling, AgentMetaPolicy.BudgetPolicy policy) {
        this.floor = Math.max(1, floor);
        this.ceiling = Math.max(this.floor, ceiling);
        this.policy = policy == null ? AgentMetaPolicy.BudgetPolicy.FIXED : policy;
    }

    /** 从 Profile 取 floor 与 ceiling；FIXED 时两者相等。 */
    public static BudgetEnvelope of(AgentScenarioProfile profile) {
        AgentMetaPolicy meta = profile.meta();
        int floor = profile.maxSteps();
        int ceiling = meta == null || meta.budgetPolicy() != AgentMetaPolicy.BudgetPolicy.ADAPTIVE
                ? floor
                : Math.max(floor, Math.min(meta.ceilingSteps(), profile.maxToolCalls()));
        return new BudgetEnvelope(floor, ceiling, meta == null
                ? AgentMetaPolicy.BudgetPolicy.FIXED : meta.budgetPolicy());
    }

    /** 当前生效的步数上限。 */
    public int effectiveMaxSteps() {
        return Math.min(ceiling, floor + grants);
    }

    /** 原始上限（未扩张）。 */
    public int floor() {
        return floor;
    }

    /** 天花板。 */
    public int ceiling() {
        return ceiling;
    }

    /** 已批准扩张次数。 */
    public int grants() {
        return grants;
    }

    /**
     * 申请扩张一步。
     *
     * @param progressDelta 本步新增证据/完成计划项数；必须 &gt; 0
     * @param stopScore     当前停止评分
     * @param remainingMs   剩余时间
     * @param tokensUsed    已用 token
     * @param maxTokens     Run token 预算
     * @param thresholds    停止阈值（含 finish/cut）
     * @return 是否批准
     */
    public boolean requestExtension(int progressDelta, double stopScore, long remainingMs,
                                    long tokensUsed, long maxTokens,
                                    StopScorePolicy thresholds) {
        if (policy != AgentMetaPolicy.BudgetPolicy.ADAPTIVE || grants >= MAX_EXTENSIONS) {
            return false;
        }
        if (progressDelta <= 0) {
            return false;
        }
        // 已经接近可交付就没必要再花预算；分数越低越需要补证据
        if (stopScore >= thresholds.finishThreshold()) {
            return false;
        }
        if (remainingMs < MIN_REMAINING_MS) {
            return false;
        }
        if (maxTokens > 0 && tokensUsed >= maxTokens * 8 / 10) {
            return false;
        }
        grants++;
        return true;
    }
}
