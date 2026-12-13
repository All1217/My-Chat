package com.mychat.agent.meta;

import com.mychat.agent.api.AgentMetaPolicy;

import java.util.LinkedHashMap;
import java.util.Map;

/** 停止评分的权重与阈值；可来自 DB（版本化）或内置默认。 */
public record StopScorePolicy(
        double evidenceWeight,
        double planWeight,
        double confidenceWeight,
        double budgetWeight,
        double stallWeight,
        double gapWeight,
        double finishThreshold,
        double cutThreshold,
        String version) {

    /** 置信度权重上限：模型自评只能占一小部分，防止自嗨决定停止。 */
    private static final double MAX_CONFIDENCE_WEIGHT = 0.20;

    /** 内置默认权重（无 ACTIVE 策略时使用）。 */
    public static StopScorePolicy defaults() {
        // 正权重合计 1.0，但预算/停滞/缺口是减项，实测上限约 0.85；
        // 阈值必须留出减项空间，否则永远达不了标（0.70 时纯正向也被判不通过）
        return new StopScorePolicy(0.30, 0.20, 0.20, 0.15, 0.10, 0.05, 0.60, 0.75, "builtin-v1");
    }

    /** 校准档位为 STRICT 时抬高交付门槛。 */
    public StopScorePolicy strict(AgentMetaPolicy.CalibrationProfile profile) {
        if (profile != AgentMetaPolicy.CalibrationProfile.STRICT) {
            return this;
        }
        return new StopScorePolicy(evidenceWeight, planWeight, confidenceWeight, budgetWeight,
                stallWeight, gapWeight, Math.min(0.95, finishThreshold + 0.08),
                cutThreshold, version + "-strict");
    }

    /** 从 DB 的 weights / thresholds 映射构造；缺失键回落默认值。 */
    public static StopScorePolicy from(Map<String, Object> weights,
                                       Map<String, Object> thresholds, String version) {
        StopScorePolicy base = defaults();
        return new StopScorePolicy(
                weight(weights, "evidence", base.evidenceWeight),
                weight(weights, "plan", base.planWeight),
                Math.min(MAX_CONFIDENCE_WEIGHT, weight(weights, "confidence", base.confidenceWeight)),
                weight(weights, "budget", base.budgetWeight),
                weight(weights, "stall", base.stallWeight),
                weight(weights, "gap", base.gapWeight),
                weight(thresholds, "finish", base.finishThreshold),
                weight(thresholds, "cut", base.cutThreshold),
                version == null || version.isBlank() ? base.version : version);
    }

    /** 权重表导出，供复盘展示。 */
    public Map<String, Object> weights() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("evidence", evidenceWeight);
        map.put("plan", planWeight);
        map.put("confidence", confidenceWeight);
        map.put("budget", budgetWeight);
        map.put("stall", stallWeight);
        map.put("gap", gapWeight);
        return map;
    }

    /** 读取一个数值键，缺失或非法时回落。 */
    private static double weight(Map<String, Object> source, String key, double fallback) {
        if (source == null) {
            return fallback;
        }
        Object value = source.get(key);
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        return fallback;
    }
}
