package com.mychat.config;

import com.mychat.agent.api.AgentScenarioId;
import org.junit.jupiter.api.Test;

import java.util.Set;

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

    /** 合法配置通过。 */
    @Test
    void shouldAcceptKnownScenario() {
        AgentMemoryProperties properties = new AgentMemoryProperties();
        properties.setMode("working-set");
        properties.setScenarios(Set.of(AgentScenarioId.PAPER_RESEARCH.name()));

        properties.validate();
    }
}
