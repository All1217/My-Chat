package com.mychat.agent.eval;

/** 评估判定合成规则；集中一处，避免各 evaluator 各写一套 PASS/WARN/FAIL。 */
public final class AgentEvalVerdict {

    /** 工具类不实例化。 */
    private AgentEvalVerdict() {
    }

    /**
     * 1–5 锚点评分 → 判定。
     *
     * @param average 维度均分（1–5）
     * @param min     最低维度分
     * @param hardFail 确定性硬闸门是否失败
     */
    public static String rubricVerdict(double average, int min, boolean hardFail) {
        if (hardFail) {
            return "FAIL";
        }
        if (average >= 4.0 && min >= 2) {
            return "PASS";
        }
        if (average >= 3.0 && min >= 1) {
            return "WARN";
        }
        return "FAIL";
    }

    /**
     * 0–100 评分 → 判定。
     *
     * @param score 综合分
     * @param threshold 通过线
     * @param passed 评价器返回的通过位
     * @param hardFail 确定性硬闸门是否失败
     */
    public static String scoreVerdict(double score, double threshold, boolean passed,
                                      boolean hardFail) {
        if (hardFail) {
            return "FAIL";
        }
        return passed && score >= threshold ? "PASS" : "FAIL";
    }

    /** 确定性检查 → 判定：硬失败 FAIL，软告警 WARN，否则 PASS。 */
    public static String deterministicVerdict(boolean hardFail, boolean softWarn) {
        if (hardFail) {
            return "FAIL";
        }
        return softWarn ? "WARN" : "PASS";
    }

    /** 是否未通过（FAIL 或 WARN）。 */
    public static boolean needsReview(String verdict) {
        return "FAIL".equals(verdict) || "WARN".equals(verdict);
    }
}
