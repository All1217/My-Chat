package com.mychat.config;

import com.mychat.agent.api.AgentScenarioId;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 配置里的场景名必须可解析，写错启动失败。 */
class AgentMemoryPropertiesTest {

    /** 非法 working-set 场景名启动失败。 */
    @Test
    void shouldRejectUnknownScenario() {
        AgentMemoryProperties properties = new AgentMemoryProperties();
        properties.setMode("working-set");
        properties.setScenarios(Set.of("NOT_A_SCENARIO"));

        assertThatThrownBy(properties::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("NOT_A_SCENARIO");
    }

    /** 非法 mode 启动失败。 */
    @Test
    void shouldRejectUnknownMode() {
        AgentMemoryProperties properties = new AgentMemoryProperties();
        properties.setMode("turbo");

        assertThatThrownBy(properties::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("turbo");
    }

    /** 预算优先级：显式配置 > 影子派生 > 全局默认。 */
    @Test
    void shouldResolveBudgetByPriority() {
        AgentMemoryProperties properties = new AgentMemoryProperties();
        properties.setMaxTotalChars(4_000);
        properties.setScenarioBudgets(java.util.Map.of(
                AgentScenarioId.PAPER_RESEARCH.name(), 3_500));
        properties.putDerivedBudget(AgentScenarioId.MARKET_ANALYSIS.name(), 2_800);

        assertThat(properties.budgetFor(AgentScenarioId.PAPER_RESEARCH)).isEqualTo(3_500);
        assertThat(properties.budgetFor(AgentScenarioId.MARKET_ANALYSIS)).isEqualTo(2_800);
        assertThat(properties.budgetFor(AgentScenarioId.MAIN_CHAT)).isEqualTo(4_000);
    }

    /** 合法配置通过。 */
    @Test
    void shouldAcceptKnownScenario() {
        AgentMemoryProperties properties = new AgentMemoryProperties();
        properties.setMode("working-set");
        properties.setScenarios(Set.of(AgentScenarioId.PAPER_RESEARCH.name()));

        properties.validate();
    }
}
