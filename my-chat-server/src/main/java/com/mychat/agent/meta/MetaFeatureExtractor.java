package com.mychat.agent.meta;

import com.mychat.agent.api.AgentStepResult;

/**
 * 从运行事实计算确定性特征；纯函数，可单测，不受模型输出影响。
 */
public final class MetaFeatureExtractor {

    /** 达到"证据充分"所需的成功观察条数。 */
    private static final int EVIDENCE_TARGET = 3;

    /** 工具类不实例化。 */
    private MetaFeatureExtractor() {
    }

    /**
     * 计算四个确定性特征；置信度先用 0.5 占位，等自评返回再替换。
     *
     * @param ctx       运行快照
     * @param planDone  账本里已 DONE 的项数
     * @param planTotal 账本总项数
     * @param gapCount  已知未解缺口数
     */
    public static MetaFeatures extract(MetaContext ctx, int planDone, int planTotal, int gapCount) {
        MetaContext.Budget budget = ctx.budget();
        double evidence = Math.min(1.0, (double) meaningfulSteps(ctx) / EVIDENCE_TARGET);
        double plan = planTotal <= 0 ? 0.5 : Math.min(1.0, (double) planDone / planTotal);
        double budgetPressure = budgetPressure(ctx, budget);
        double stall = (ctx.lastStepFailed() || ctx.lastTwoSameAction()) ? 0.6 : 0.0;
        double gap = Math.min(1.0, gapCount / 3.0);
        return new MetaFeatures(evidence, plan, 0.5, budgetPressure, stall, gap);
    }

    /** 有实质观察的成功步数（空观察不计）。 */
    private static int meaningfulSteps(MetaContext ctx) {
        int count = 0;
        for (AgentStepResult step : ctx.steps()) {
            if (step.status() == AgentStepResult.Status.SUCCEEDED
                    && step.observation() != null && !step.observation().isBlank()) {
                count++;
            }
        }
        return count;
    }

    /** 预算压力取 token 与步数两个口径的较大值。 */
    private static double budgetPressure(MetaContext ctx, MetaContext.Budget budget) {
        double tokenPressure = budget.maxTokens() <= 0
                ? 0 : Math.min(1.0, (double) ctx.tokensUsed() / budget.maxTokens());
        double stepPressure = Math.min(1.0, (double) ctx.nextStepIndex()
                / Math.max(1, ctx.profile().maxSteps()));
        return Math.max(tokenPressure, stepPressure);
    }
}
