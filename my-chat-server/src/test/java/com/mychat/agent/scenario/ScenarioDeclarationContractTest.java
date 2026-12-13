package com.mychat.agent.scenario;

import com.mychat.agent.api.AgentScenarioDeclaration;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.context.ScenarioContextFactory;
import com.mychat.agent.runtime.ScenarioPlanRules;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 声明产出的 Profile 必须与 plan1 的黄金数据逐字一致。 */
class ScenarioDeclarationContractTest {

    private static final Path DIR = Path.of(
            "src", "test", "resources", "agent-scenario-golden");

    /** 8 个既有场景的 guidance / context / limit 与 plan1 快照逐字相同。 */
    @Test
    void shouldMatchPlan1Golden() throws Exception {
        for (AgentScenarioDeclaration declaration : ScenarioDeclarations.all()) {
            AgentScenarioProfile profile = declaration.profile();
            String scenario = profile.scenarioId().name().toLowerCase();
            if (profile.scenarioId() == com.mychat.agent.api.AgentScenarioId.WORKSPACE_AUDIT
                    || profile.scenarioId() == com.mychat.agent.api.AgentScenarioId.CONTRACT_REVIEW
                    || profile.scenarioId()
                    == com.mychat.agent.api.AgentScenarioId.PAPER_TRADE_REVIEW) {
                continue;
            }
            assertThat(normalize(ScenarioPlanRules.guidance(profile)))
                    .as(scenario + " guidance")
                    .isEqualTo(normalize(Files.readString(
                            DIR.resolve(scenario + ".guidance.txt"), StandardCharsets.UTF_8)));
            assertThat(normalize(new ScenarioContextFactory()
                    .render(profile, "GOAL", "", Map.of())))
                    .as(scenario + " context")
                    .isEqualTo(normalize(Files.readString(
                            DIR.resolve(scenario + ".context.txt"), StandardCharsets.UTF_8)));
            assertThat(ScenarioPlanRules.finalOutputLimit(profile))
                    .as(scenario + " limit")
                    .isEqualTo(expectedLimit(profile));
        }
    }

    /** 两个 plan2 新场景的声明值必须与计划一致。 */
    @Test
    void shouldDeclareNewScenarios() {
        AgentScenarioProfile workspace = ScenarioDeclarations.profile(
                com.mychat.agent.api.AgentScenarioId.WORKSPACE_AUDIT);
        assertThat(workspace.allowedActions())
                .containsExactlyInAnyOrder("general", "file", "recall");
        assertThat(workspace.allowedTools()).containsExactly("file");
        assertThat(workspace.maxSteps()).isEqualTo(3);
        assertThat(workspace.maxToolCalls()).isEqualTo(2);
        assertThat(workspace.systemConstraint()).contains("只读审计工作区");

        AgentScenarioProfile contract = ScenarioDeclarations.profile(
                com.mychat.agent.api.AgentScenarioId.CONTRACT_REVIEW);
        assertThat(contract.allowedActions()).containsExactly("general");
        assertThat(contract.allowedTools()).isEmpty();
        assertThat(contract.maxSteps()).isEqualTo(3);
        assertThat(contract.maxToolCalls()).isEqualTo(2);
        assertThat(contract.systemConstraint()).contains("合同条款");
    }

    /** PAPER 四场景 200，其余不限。 */
    private static int expectedLimit(AgentScenarioProfile profile) {
        return switch (profile.scenarioId()) {
            case PAPER_RESEARCH, PAPER_TRADER, PAPER_WAREHOUSE_ANALYST, PAPER_TRADE_EVALUATOR -> 200;
            default -> 0;
        };
    }

    /** 统一按 LF 比较，避免 Windows 签出 CRLF。 */
    private static String normalize(String value) {
        return value == null ? "" : value.replace("\r\n", "\n");
    }
}
