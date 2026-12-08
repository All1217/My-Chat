package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.context.ScenarioContextFactory;
import com.mychat.agent.scenario.MainChatScenario;
import com.mychat.agent.scenario.PaperTraderScenario;
import com.mychat.agent.scenario.RoleplayScenario;
import com.mychat.agent.scenario.ScenarioDeclarations;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Planner 规则与系统约束全部来自声明，不再有旧逻辑回落。 */
class ScenarioPlanRulesTest {

    /** PAPER 场景读声明里的整段规则。 */
    @Test
    void shouldReadGuidanceFromDeclaration() {
        AgentScenarioProfile trader = new PaperTraderScenario().profile();
        assertThat(ScenarioPlanRules.guidance(trader))
                .contains("【PAPER 强制规则】")
                .contains("paper_trade_review")
                .contains("200");

        AgentScenarioProfile warehouse = ScenarioDeclarations.profile(
                AgentScenarioId.PAPER_WAREHOUSE_ANALYST);
        assertThat(ScenarioPlanRules.guidance(warehouse))
                .contains("updateValueTier")
                .contains("4. 票仓分析");

        assertThat(ScenarioPlanRules.guidance(new MainChatScenario().profile())).isEmpty();
    }

    /** 自定义规则优先于任何默认值。 */
    @Test
    void shouldHonorDeclaredGuidanceAndLimit() {
        AgentScenarioProfile profile = AgentScenarioProfile.builder(AgentScenarioId.MAIN_CHAT)
                .plannerGuidance("CUSTOM")
                .finalOutputLimit(10)
                .build();

        assertThat(ScenarioPlanRules.guidance(profile)).isEqualTo("CUSTOM");
        assertThat(ScenarioPlanRules.finalOutputLimit(profile)).isEqualTo(10);
    }

    /** 输出上限只由声明决定。 */
    @Test
    void shouldReadLimitFromDeclaration() {
        assertThat(ScenarioPlanRules.finalOutputLimit(new PaperTraderScenario().profile()))
                .isEqualTo(200);
        assertThat(ScenarioPlanRules.finalOutputLimit(new MainChatScenario().profile()))
                .isZero();
    }

    /** 系统约束来自声明。 */
    @Test
    void shouldRenderDeclaredConstraint() {
        String rendered = new ScenarioContextFactory().render(
                new PaperTraderScenario().profile(), "GOAL", "", Map.of());

        assertThat(rendered).contains("生成决策后优先 recordAiDecisions");
    }

    /** 未声明约束时回落通用默认句。 */
    @Test
    void shouldUseDefaultConstraintWhenBlank() {
        AgentScenarioProfile profile = AgentScenarioProfile.builder(AgentScenarioId.MAIN_CHAT)
                .build();

        assertThat(new ScenarioContextFactory().render(profile, "GOAL", "", Map.of()))
                .contains("【系统约束】遵守 Profile 白名单。");
        assertThat(new RoleplayScenario().profile().systemConstraint()).isNotBlank();
    }
}
