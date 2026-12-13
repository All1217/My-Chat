package com.mychat.agent.meta;

/**
 * 停止评分用到的六类输入。
 * <p>
 * 前三个是"可以停"的正向证据，后三个是"还不该停"的惩罚项。
 */
public record MetaFeatures(
        double evidenceCoverage,
        double planCompletion,
        double confidence,
        double budgetPressure,
        double stallPenalty,
        double openGapPenalty) {

    /** 全零特征，用于未启用或降级时。 */
    public static MetaFeatures empty() {
        return new MetaFeatures(0, 0, 0, 0, 0, 0);
    }

    /** 四个确定性特征导出，供落库复盘。 */
    public java.util.Map<String, Object> deterministicView() {
        java.util.Map<String, Object> map = new java.util.LinkedHashMap<>();
        map.put("evidenceCoverage", evidenceCoverage);
        map.put("planCompletion", planCompletion);
        map.put("budgetPressure", budgetPressure);
        map.put("stallPenalty", stallPenalty);
        map.put("openGapPenalty", openGapPenalty);
        return map;
    }

    /** 用自评置信度替换模型无关的默认值。 */
    public MetaFeatures withConfidence(double value) {
        return new MetaFeatures(evidenceCoverage, planCompletion, clamp(value),
                budgetPressure, stallPenalty, openGapPenalty);
    }

    /** 用自评给出的缺口数替换惩罚项。 */
    public MetaFeatures withOpenGaps(int gapCount) {
        return new MetaFeatures(evidenceCoverage, planCompletion, confidence,
                budgetPressure, stallPenalty, clamp(gapCount / 3.0));
    }

    /** 用计划完成度替换。 */
    public MetaFeatures withPlanCompletion(double value) {
        return new MetaFeatures(evidenceCoverage, clamp(value), confidence,
                budgetPressure, stallPenalty, openGapPenalty);
    }

    /** 截断到 [0,1]。 */
    private static double clamp(double value) {
        return Math.max(0, Math.min(1, value));
    }
}
