package com.mychat.agent.meta;

import com.mychat.agent.api.AgentScenarioProfile;

import java.util.List;

/** 组装交付前评审的验收标准；没有用户 rubric 时由场景约束与账本自动生成。 */
public final class ReflectionRubricBuilder {

    /** 通用底线，任何场景都适用。 */
    private static final String BASELINE = """
            1. 结论必须由本次 Run 的证据支撑，不得把假设写成事实；
            2. 未解决的缺口必须显式写明，不得省略；
            3. 不得引用不存在的证据句柄；
            4. 输出要回应原始目标，不得只描述过程。
            """;

    /** 工具类不实例化。 */
    private ReflectionRubricBuilder() {
    }

    /**
     * 生成 rubric。
     *
     * @param profile 场景声明
     * @param plan    当前账本
     * @param gaps    已知缺口
     */
    public static String build(AgentScenarioProfile profile, PlanLedger.Snapshot plan,
                               List<String> gaps) {
        StringBuilder builder = new StringBuilder("【验收底线】\n").append(BASELINE);
        if (profile.systemConstraint() != null && !profile.systemConstraint().isBlank()) {
            builder.append("\n【场景约束】\n").append(profile.systemConstraint()).append('\n');
        }
        if (plan != null && plan.present()) {
            builder.append("\n【计划项验收】\n");
            plan.items().forEach(item -> builder.append("- ").append(item.title())
                    .append("：").append(item.acceptance()).append('\n'));
        }
        if (gaps != null && !gaps.isEmpty()) {
            builder.append("\n【已知缺口】\n");
            gaps.forEach(gap -> builder.append("- ").append(gap).append('\n'));
        }
        return builder.toString();
    }
}
