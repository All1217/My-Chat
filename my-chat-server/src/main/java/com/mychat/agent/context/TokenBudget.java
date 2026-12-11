package com.mychat.agent.context;

import java.util.Locale;
import java.util.Map;

/**
 * 模型窗口的 token 预算：窗口减去输出预留与安全余量得到输入预算，再按 tier 比例切分。
 *
 * <p>tier 比例为 soft 上限：分配器还会用 {@link #inputBudget()} 兜住总量，
 * 因此比例之和即使超过 1 也不会突破窗口。</p>
 */
public record TokenBudget(
        int windowTokens,
        int outputReserve,
        int safetyMargin,
        Map<String, Double> tierRatios) {

    /** 必保 tier：目标与硬约束。 */
    public static final String TIER_PINNED = "pinned";

    /** 次优 tier：证据、断言、待办、错误。 */
    public static final String TIER_MUST = "must";

    /** 可让位 tier：对话历史。 */
    public static final String TIER_NICE = "nice";

    /** 未配置时的 pinned 比例。 */
    public static final double DEFAULT_PINNED_RATIO = 0.15;

    /** 未配置时的 must 比例。 */
    public static final double DEFAULT_MUST_RATIO = 0.55;

    /** 未配置时的 nice 比例。 */
    public static final double DEFAULT_NICE_RATIO = 0.30;

    /** 校验窗口与比例；比例缺省留空由 {@link #tierTokens(String)} 用默认值。 */
    public TokenBudget {
        if (windowTokens < 1) {
            throw new IllegalArgumentException("windowTokens 必须大于 0");
        }
        if (outputReserve < 0) {
            throw new IllegalArgumentException("outputReserve 不能为负");
        }
        if (safetyMargin < 0) {
            throw new IllegalArgumentException("safetyMargin 不能为负");
        }
        Map<String, Double> normalized = tierRatios == null ? Map.<String, Double>of() : tierRatios;
        for (Map.Entry<String, Double> entry : normalized.entrySet()) {
            if (entry.getKey() == null || entry.getKey().isBlank()) {
                throw new IllegalArgumentException("tierRatios 的 tier 名不能为空");
            }
            Double ratio = entry.getValue();
            if (ratio == null || ratio <= 0 || ratio > 1) {
                throw new IllegalArgumentException(
                        "tierRatios[" + entry.getKey() + "] 必须在 (0, 1] 之间");
            }
        }
        tierRatios = Map.copyOf(normalized);
    }

    /** 可用于输入上下文的 token 预算，必须至少为 1。 */
    public int inputBudget() {
        long budget = (long) windowTokens - outputReserve - safetyMargin;
        if (budget < 1) {
            throw new IllegalArgumentException("输入预算不足: windowTokens=" + windowTokens
                    + ", outputReserve=" + outputReserve + ", safetyMargin=" + safetyMargin);
        }
        return (int) budget;
    }

    /** 指定 tier 的 token 配额；未知 tier 返回 0。 */
    public int tierTokens(String tier) {
        double ratio = ratioFor(tier);
        if (ratio <= 0) {
            return 0;
        }
        return (int) Math.floor(inputBudget() * ratio);
    }

    /** 配置比例 > 默认比例 > 0。 */
    private double ratioFor(String tier) {
        String key = tier == null ? "" : tier.trim().toLowerCase(Locale.ROOT);
        Double configured = tierRatios.get(key);
        if (configured != null) {
            return configured;
        }
        return switch (key) {
            case TIER_PINNED -> DEFAULT_PINNED_RATIO;
            case TIER_MUST -> DEFAULT_MUST_RATIO;
            case TIER_NICE -> DEFAULT_NICE_RATIO;
            default -> 0D;
        };
    }

    /** 常用默认预算：32k 窗口，4k 输出预留，512 安全余量。 */
    public static TokenBudget defaults() {
        return new TokenBudget(32_000, 4_096, 512, Map.of());
    }
}
