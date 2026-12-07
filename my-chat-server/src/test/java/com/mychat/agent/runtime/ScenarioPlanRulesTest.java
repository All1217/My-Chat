package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.context.ScenarioContextFactory;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Planner 规则与系统约束的双源解析：字段为空时必须回落旧逻辑。 */
class ScenarioPlanRulesTest {

    private final AgentRuntimeConfiguration configuration = new AgentRuntimeConfiguration();

    /** PAPER 场景在字段为空时仍渲染旧规则，非 PAPER 为空。 */
    @Test
    void shouldRenderLegacyGuidanceWhenFieldEmpty() {
        assertThat(ScenarioPlanRules.guidance(configuration.paperTraderRuntimeProfile()))
                .contains("【PAPER 强制规则】")
                .contains("paper_trade_review")
                .contains("200");
        assertThat(ScenarioPlanRules.guidance(configuration.paperResearchRuntimeProfile()))
                .contains("paper_research");
        assertThat(ScenarioPlanRules.guidance(configuration.paperWarehouseAnalystRuntimeProfile()))
                .contains("updateValueTier")
                .contains("4. 票仓分析");
        assertThat(ScenarioPlanRules.guidance(configuration.mainChatRuntimeProfile())).isEmpty();
    }

    /** 声明了规则与上限时优先使用声明。 */
    @Test
    void shouldHonorDeclaredGuidanceAndLimit() {
        AgentScenarioProfile profile = AgentScenarioProfile.builder(AgentScenarioId.MAIN_CHAT)
                .plannerGuidance("CUSTOM")
                .finalOutputLimit(10)
                .build();

        assertThat(ScenarioPlanRules.guidance(profile)).isEqualTo("CUSTOM");
        assertThat(ScenarioPlanRules.finalOutputLimit(profile)).isEqualTo(10);
    }

    /** 旧上限只对 PAPER 四场景生效。 */
    @Test
    void shouldDefaultLimitOnlyForPaperScenarios() {
        assertThat(ScenarioPlanRules.finalOutputLimit(configuration.paperTraderRuntimeProfile()))
                .isEqualTo(200);
        assertThat(ScenarioPlanRules.finalOutputLimit(configuration.marketAnalysisRuntimeProfile()))
                .isZero();
        assertThat(ScenarioPlanRules.finalOutputLimit(configuration.mainChatRuntimeProfile()))
                .isZero();
    }

    /** 约束字段为空时沿用旧的内置约束表，渲染结果不变。 */
    @Test
    void shouldKeepLegacyConstraintWhenFieldEmpty() {
        String rendered = new ScenarioContextFactory().render(
                configuration.paperTraderRuntimeProfile(), "GOAL", "", Map.of());

        assertThat(rendered).contains("生成决策后优先 recordAiDecisions");
        assertThat(rendered).doesNotContain("CUSTOM");
    }

    /** 约束字段非空时覆盖内置约束。 */
    @Test
    void shouldUseDeclaredConstraintWhenPresent() {
        AgentScenarioProfile profile = AgentScenarioProfile.builder(AgentScenarioId.MAIN_CHAT)
                .systemConstraint("CUSTOM")
                .build();

        assertThat(new ScenarioContextFactory().render(profile, "GOAL", "", Map.of()))
                .contains("【系统约束】CUSTOM");
    }
}
