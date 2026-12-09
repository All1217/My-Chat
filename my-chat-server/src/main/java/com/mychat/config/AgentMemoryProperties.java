package com.mychat.config;

import com.mychat.agent.api.AgentScenarioId;
import jakarta.annotation.PostConstruct;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** 运行工作记忆配置；默认 legacy，不配置即零行为变化。 */
@Data
@Component
@ConfigurationProperties(prefix = "agent.memory")
public class AgentMemoryProperties {

    /** legacy | shadow | working-set。 */
    private String mode = "legacy";

    /** 允许切到 working-set 的场景枚举名。 */
    private Set<String> scenarios = Set.of();

    /** 只做影子记账、仍发 legacy 的场景枚举名。 */
    private Set<String> shadowScenarios = Set.of();

    /** 工作集总预算（字符）。 */
    private int maxTotalChars = 4_000;

    /** 最近步骤窗口保留步数。 */
    private int tailSteps = 2;

    /** 第 1 步是否仍发全量回合上下文。 */
    private boolean firstStepFull = true;

    /** legacy 模式是否仍记账；默认 false，避免默认配置新增 DB 写放大。 */
    private boolean recordInLegacy = false;

    /** 按场景覆盖预算；空则用 max-total-chars。 */
    private Map<String, Integer> scenarioBudgets = new LinkedHashMap<>();

    /** 影子账本派生预算（进程内，不写配置）。 */
    private final Map<String, Integer> derivedBudgets = new ConcurrentHashMap<>();

    /** 该场景是否真发工作集。 */
    public boolean useWorkingSet(AgentScenarioId scenarioId) {
        return scenarioId != null && "working-set".equalsIgnoreCase(mode)
                && scenarios != null && scenarios.contains(scenarioId.name());
    }

    /** 该场景是否只做影子记账。 */
    public boolean useShadow(AgentScenarioId scenarioId) {
        if (scenarioId == null) {
            return false;
        }
        if (shadowScenarios != null && shadowScenarios.contains(scenarioId.name())) {
            return true;
        }
        return "shadow".equalsIgnoreCase(mode) && !useWorkingSet(scenarioId);
    }

    /** 该场景的工作集预算：显式配置 > 影子派生 > 全局默认。 */
    public int budgetFor(AgentScenarioId scenarioId) {
        if (scenarioId == null) {
            return maxTotalChars;
        }
        Integer explicit = scenarioBudgets == null ? null : scenarioBudgets.get(scenarioId.name());
        if (explicit != null && explicit > 0) {
            return explicit;
        }
        Integer derived = derivedBudgets.get(scenarioId.name());
        return derived != null && derived > 0 ? derived : maxTotalChars;
    }

    /** 写入影子账本派生值。 */
    public void putDerivedBudget(String scenario, int chars) {
        if (scenario != null && chars > 0) {
            derivedBudgets.put(scenario, chars);
        }
    }

    /** 启动期校验场景名与模式，写错直接启动失败。 */
    @PostConstruct
    public void validate() {
        if (mode == null || !Set.of("legacy", "shadow", "working-set")
                .contains(mode.toLowerCase())) {
            throw new IllegalStateException("agent.memory.mode 非法: " + mode);
        }
        validateNames(scenarios);
        validateNames(shadowScenarios);
        validateNames(scenarioBudgets == null ? null : scenarioBudgets.keySet());
    }

    /** 逐个解析枚举名。 */
    private static void validateNames(Set<String> names) {
        if (names == null) {
            return;
        }
        for (String name : names) {
            try {
                AgentScenarioId.valueOf(name);
            } catch (RuntimeException exception) {
                throw new IllegalStateException("agent.memory 配置了未知场景: " + name);
            }
        }
    }
}
