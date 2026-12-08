package com.mychat.agent.scenario;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.agent.api.AgentScenarioDeclaration;
import com.mychat.agent.api.AgentScenarioId;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 收口闸门：枚举、声明、smoke 用例三向齐全且一一对应。 */
class ScenarioDeclarationCoverageTest {

    private static final Path CASES = Path.of(
            "src", "test", "resources", "agent-eval", "cases");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** 每个枚举值有且仅有一个声明。 */
    @Test
    void shouldCoverEveryScenarioExactlyOnce() {
        Map<AgentScenarioId, Integer> counts = new EnumMap<>(AgentScenarioId.class);
        for (AgentScenarioDeclaration declaration : ScenarioDeclarations.all()) {
            counts.merge(declaration.profile().scenarioId(), 1, Integer::sum);
        }
        for (AgentScenarioId scenarioId : AgentScenarioId.values()) {
            assertThat(counts.get(scenarioId)).as(scenarioId + " 的声明数").isEqualTo(1);
        }
        assertThat(counts).hasSize(AgentScenarioId.values().length);
    }

    /** 每个声明的 smokeCaseId 都必须指向存在的用例，且用例 scenario 与声明一致。 */
    @Test
    void shouldHaveMatchingSmokeCase() throws Exception {
        for (AgentScenarioDeclaration declaration : ScenarioDeclarations.all()) {
            String caseId = declaration.smokeCaseId();
            assertThat(caseId).as(declaration.profile().scenarioId() + " 的 smokeCaseId")
                    .isNotBlank();
            Path file = CASES.resolve(caseId + ".json");
            assertThat(file).as(caseId + " 用例文件").exists();
            JsonNode node = MAPPER.readTree(Files.readString(file));
            assertThat(node.path("scenario").asText())
                    .as(caseId + " 的 scenario")
                    .isEqualTo(declaration.profile().scenarioId().name());
            assertThat(node.path("id").asText()).isEqualTo(caseId);
        }
    }
}
