package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentScenarioDeclaration;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 声明入口：plan1 只建立空管线，plan2 才把 8 个场景迁进来。 */
class ScenarioDeclarationRegistryTest {

    /** 声明可以单独提供 Profile。 */
    @Test
    void shouldIndexDeclarations() {
        AgentScenarioDeclaration declaration = () -> profile();

        ScenarioProfileRegistry registry = new ScenarioProfileRegistry(
                List.of(declaration), List.of());

        assertThat(registry.require(AgentScenarioId.MAIN_CHAT).scenarioId())
                .isEqualTo(AgentScenarioId.MAIN_CHAT);
        assertThat(registry.declarations()).containsExactly(declaration);
        assertThat(declaration.smokeCaseId()).isEmpty();
    }

    /** 声明与旧 Profile 同时提供同一场景时必须失败，避免两套真相。 */
    @Test
    void shouldRejectDuplicateAcrossSources() {
        AgentScenarioDeclaration declaration = () -> profile();

        assertThatThrownBy(() -> new ScenarioProfileRegistry(
                List.of(declaration), List.of(profile())))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("MAIN_CHAT");
    }

    /** 最小测试 Profile。 */
    private static AgentScenarioProfile profile() {
        return AgentScenarioProfile.builder(AgentScenarioId.MAIN_CHAT)
                .allowedActions(Set.of("general"))
                .build();
    }
}
