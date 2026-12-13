package com.mychat.agent.meta;

import java.util.LinkedHashMap;
import java.util.Map;

/** 停止评分：线性融合 + 逐项贡献分解，保证"为什么停"可解释。 */
public final class StopScoreModel {

    /** 工具类不实例化。 */
    private StopScoreModel() {
    }

    /**
     * 计算 stopScore。
     * <p>
     * 正向：证据覆盖、计划完成、校准后置信度；负向：预算压力、停滞、未解缺口。
     */
    public static double score(MetaFeatures features, StopScorePolicy policy) {
        if (features == null || policy == null) {
            return 0;
        }
        double value = policy.evidenceWeight() * clamp(features.evidenceCoverage())
                + policy.planWeight() * clamp(features.planCompletion())
                + policy.confidenceWeight() * clamp(features.confidence())
                - policy.budgetWeight() * clamp(features.budgetPressure())
                - policy.stallWeight() * clamp(features.stallPenalty())
                - policy.gapWeight() * clamp(features.openGapPenalty());
        return clamp(value);
    }

    /** 逐项贡献，供 agent_meta_assessment.features 与人工复盘。 */
    public static Map<String, Object> explain(MetaFeatures features, StopScorePolicy policy) {
        Map<String, Object> map = new LinkedHashMap<>();
        if (features == null || policy == null) {
            return map;
        }
        map.put("evidence", policy.evidenceWeight() * clamp(features.evidenceCoverage()));
        map.put("plan", policy.planWeight() * clamp(features.planCompletion()));
        map.put("confidence", policy.confidenceWeight() * clamp(features.confidence()));
        map.put("budget", -policy.budgetWeight() * clamp(features.budgetPressure()));
        map.put("stall", -policy.stallWeight() * clamp(features.stallPenalty()));
        map.put("gap", -policy.gapWeight() * clamp(features.openGapPenalty()));
        return map;
    }

    /** 截断到 [0,1]。 */
    private static double clamp(double value) {
        return Math.max(0, Math.min(1, value));
    }
}
