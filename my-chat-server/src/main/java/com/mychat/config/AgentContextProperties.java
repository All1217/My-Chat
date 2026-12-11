package com.mychat.config;

import com.mychat.agent.context.TokenBudget;
import jakarta.annotation.PostConstruct;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** 运行时上下文 token 预算配置；默认 legacy，不配置即零行为变化。 */
@Data
@Component
@ConfigurationProperties(prefix = "agent.context")
public class AgentContextProperties {

    /** legacy | shadow | working-set。 */
    private String mode = "legacy";

    /** tokenizer 名称，当前实现固定 CL100K_BASE，仅留作配置与诊断。 */
    private String tokenizer = "cl100k_base";

    /** 模型窗口 token 总数。 */
    private int windowTokens = 32_000;

    /** 输出预留 token 数。 */
    private int outputReserve = 4_096;

    /** 安全余量 token 数。 */
    private int safetyMargin = 512;

    /** tier 比例覆盖；空则用 TokenBudget 默认 0.15/0.55/0.30。 */
    private Map<String, Double> tiers = new LinkedHashMap<>();

    /** 按场景覆盖输入预算 token；空则用 window-output-safety。 */
    private Map<String, Integer> scenarioBudgets = new LinkedHashMap<>();

    /** 启用 token 管线的场景枚举名；空表示全部场景（建议只放 MAIN_CHAT）。 */
    private Set<String> scenarios = new java.util.LinkedHashSet<>();

    /** 构造分配器可直接使用的预算对象。 */
    public TokenBudget toTokenBudget() {
        return new TokenBudget(windowTokens, outputReserve, safetyMargin, tiers);
    }

    /** 启动期校验模式与数值，写错直接启动失败。 */
    @PostConstruct
    public void validate() {
        if (mode == null
                || !Set.of("legacy", "shadow", "working-set").contains(mode.toLowerCase(Locale.ROOT))) {
            throw new IllegalStateException("agent.context.mode 非法: " + mode);
        }
        if (tokenizer == null || tokenizer.isBlank()) {
            throw new IllegalStateException("agent.context.tokenizer 不能为空");
        }
        if (windowTokens <= 0 || outputReserve <= 0 || safetyMargin <= 0) {
            throw new IllegalStateException("agent.context 的 window-tokens/output-reserve/safety-margin 必须大于 0");
        }
        if ((long) windowTokens - outputReserve - safetyMargin < 1) {
            throw new IllegalStateException("agent.context 输入预算不足，请调小 output-reserve/safety-margin");
        }
        if (tiers != null) {
            for (Map.Entry<String, Double> entry : tiers.entrySet()) {
                Double ratio = entry.getValue();
                if (entry.getKey() == null || entry.getKey().isBlank()
                        || ratio == null || ratio <= 0 || ratio > 1) {
                    throw new IllegalStateException("agent.context.tiers 非法: " + entry.getKey());
                }
            }
        }
        if (scenarioBudgets != null) {
            for (Map.Entry<String, Integer> entry : scenarioBudgets.entrySet()) {
                if (entry.getKey() == null || entry.getKey().isBlank()
                        || entry.getValue() == null || entry.getValue() <= 0) {
                    throw new IllegalStateException("agent.context.scenario-budgets 非法: " + entry.getKey());
                }
            }
        }
    }
}
