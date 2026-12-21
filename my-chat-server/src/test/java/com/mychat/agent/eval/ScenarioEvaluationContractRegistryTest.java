package com.mychat.agent.eval;

import com.mychat.agent.api.AgentScenarioId;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 场景评估契约：11 个枚举场景有 10 条契约（MARKET_ANALYSIS 暂不接入 Agent 运行），定义均存在。 */
class ScenarioEvaluationContractRegistryTest {

    /** 活跃运行场景全部有契约；契约引用的定义都在代码目录中。 */
    @Test
    void shouldCoverAllAgentScenariosWithKnownDefinitions() {
        ScenarioEvaluationContractRegistry registry = new ScenarioEvaluationContractRegistry();
        List<AgentScenarioId> expected = List.of(
                AgentScenarioId.MAIN_CHAT, AgentScenarioId.ROLEPLAY,
                AgentScenarioId.PAPER_WAREHOUSE_ANALYST, AgentScenarioId.PAPER_TRADER,
                AgentScenarioId.PAPER_RESEARCH, AgentScenarioId.PAPER_TRADE_EVALUATOR,
                AgentScenarioId.PAPER_TRADE_REVIEW, AgentScenarioId.INTERVIEWER,
                AgentScenarioId.CONTRACT_REVIEW, AgentScenarioId.WORKSPACE_AUDIT);
        for (AgentScenarioId scenario : expected) {
            ScenarioEvaluationContractRegistry.Contract contract = registry.find(scenario);
            assertThat(contract).as("契约 " + scenario).isNotNull();
            assertThat(contract.unit()).as(scenario + " unit").isIn("RUN", "SESSION");
            assertThat(contract.definitionIds()).as(scenario + " defs").isNotEmpty();
            for (String defId : contract.definitionIds()) {
                assertThat(EvalDefinitions.exists(defId)).as(scenario + " -> " + defId).isTrue();
                assertThat(EvalDefinitions.require(defId).active()).isTrue();
            }
            for (String rubricId : contract.llmRubricIds()) {
                assertThat(contract.definitionIds()).contains(rubricId);
                assertThat(EvalDefinitions.require(rubricId).active()).isTrue();
            }
            assertThat(contract.sampling()).isNotBlank();
            assertThat(contract.note()).isNotBlank();
        }
        for (EvalDefinitions.Spec spec : EvalDefinitions.active()) {
            assertThat(registry.all().stream()
                    .anyMatch(contract -> contract.definitionIds().contains(spec.id())))
                    .as("定义被至少一个契约引用: " + spec.id()).isTrue();
        }
    }

    /** 角色扮演质量单位是会话，且唯一业务定义是复盘。 */
    @Test
    void shouldUseSessionUnitForRoleplay() {
        ScenarioEvaluationContractRegistry registry = new ScenarioEvaluationContractRegistry();
        var roleplay = registry.find(AgentScenarioId.ROLEPLAY);
        assertThat(roleplay.unit()).isEqualTo("SESSION");
        assertThat(roleplay.definitionIds()).containsExactly(
                EvalDefinitions.QUALITY_DETERMINISTIC, EvalDefinitions.ROLEPLAY_RECAP);
        assertThat(roleplay.llmRubricIds()).isEmpty();
    }
}
