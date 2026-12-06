package com.mychat.config;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Agent 预算配置的默认值与覆盖行为。 */
class AgentBudgetPropertiesTest {

    /** 默认预算应与现有硬编码值一致，且默认不熔断。 */
    @Test
    void shouldExposeSafeDefaults() {
        AgentBudgetProperties properties = new AgentBudgetProperties();

        assertThat(properties.getMaxDurationMs()).isEqualTo(180_000L);
        assertThat(properties.getMaxTokens()).isEqualTo(16_000L);
        assertThat(properties.isEnforceTokens()).isFalse();
    }

    /** 配置绑定后应覆盖默认值。 */
    @Test
    void shouldAllowOverrides() {
        AgentBudgetProperties properties = new AgentBudgetProperties();
        properties.setMaxDurationMs(90_000L);
        properties.setMaxTokens(8_000L);
        properties.setEnforceTokens(true);

        assertThat(properties.getMaxDurationMs()).isEqualTo(90_000L);
        assertThat(properties.getMaxTokens()).isEqualTo(8_000L);
        assertThat(properties.isEnforceTokens()).isTrue();
    }
}
