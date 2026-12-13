package com.mychat.agent.meta;

import com.mychat.agent.api.AgentStepResult;

import java.util.List;

/** 计划项完成判定：确定性优先，拿不到证据就保持 UNKNOWN，不替模型编造。 */
public final class PlanItemVerifier {

    /** 工具类不实例化。 */
    private PlanItemVerifier() {
    }

    /**
     * 判定一条计划项。
     *
     * @param item 计划项快照
     * @param ctx  运行快照
     */
    public static Verdict verify(PlanLedger.Item item, MetaContext ctx) {
        if (item.verdict() != null && !item.verdict().isBlank()
                && !"UNKNOWN".equals(item.verdict())) {
            return new Verdict(item.verdict(), item.verdictBy() == null ? "RULE" : item.verdictBy());
        }
        // 1. 绑定了动作：该动作有成功步骤即可判 PASS
        if (!item.noTool() && item.actionId() != null && !item.actionId().isBlank()
                && succeeded(ctx.steps(), item.actionId())) {
            return new Verdict("PASS", "RULE");
        }
        // 2. 自检项不靠"有观察"过关：只有交付前反思放行才会显式置 PASS
        if (PlanLedger.SELF_CHECK_TITLE.equals(item.title())) {
            return new Verdict("UNKNOWN", "RULE");
        }
        // 3. 不绑定动作：需要至少一条实质观察
        if (item.noTool() && meaningful(ctx.steps())) {
            return new Verdict("PASS", "RULE");
        }
        return new Verdict("UNKNOWN", "RULE");
    }

    /** 是否存在该动作的成功步骤。 */
    private static boolean succeeded(List<AgentStepResult> steps, String actionId) {
        return steps.stream().anyMatch(step -> step.status() == AgentStepResult.Status.SUCCEEDED
                && actionId.equals(step.actionId()));
    }

    /** 是否已有实质观察。 */
    private static boolean meaningful(List<AgentStepResult> steps) {
        return steps.stream().anyMatch(step -> step.status() == AgentStepResult.Status.SUCCEEDED
                && step.observation() != null && !step.observation().isBlank());
    }

    /** 判定结果。 */
    public record Verdict(String verdict, String by) {
    }
}
