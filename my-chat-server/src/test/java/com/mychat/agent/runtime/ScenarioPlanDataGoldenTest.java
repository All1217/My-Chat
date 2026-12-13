package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.context.ScenarioContextFactory;
import com.mychat.agent.eval.RealScenarioProfiles;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Planner 规则、系统约束与输出上限的黄金快照。
 *
 * <p>重新生成：{@code -Dagent.scenario.golden.update=true}，人工看 diff 后再提交。
 */
class ScenarioPlanDataGoldenTest {

    private static final Path DIR = Path.of(
            "src", "test", "resources", "agent-scenario-golden");

    /** 逐场景比对 guidance 与 context 渲染，plan2 搬迁时必须逐字不变。 */
    @Test
    void shouldMatchGoldenData() throws Exception {
        for (AgentScenarioProfile profile : RealScenarioProfiles.all()) {
            String scenario = profile.scenarioId().name();
            // plan2 新增场景没有 plan1 快照；8 个既有场景缺文件必须失败
            if (profile.scenarioId() == AgentScenarioId.WORKSPACE_AUDIT
                    || profile.scenarioId() == AgentScenarioId.CONTRACT_REVIEW
                    || profile.scenarioId() == AgentScenarioId.PAPER_TRADE_REVIEW) {
                continue;
            }
            compareOrWrite(scenario, "guidance", ScenarioPlanRules.guidance(profile));
            compareOrWrite(scenario, "context", new ScenarioContextFactory()
                    .render(profile, "GOAL", "", Map.of()));
            assertThat(ScenarioPlanRules.finalOutputLimit(profile))
                    .as(scenario + " 的输出上限")
                    .isEqualTo(expectedLimit(profile.scenarioId()));
        }
    }

    /** 对比快照；update 模式直接落盘，但内容变化必须显式允许。 */
    private void compareOrWrite(String scenario, String kind, String content) throws Exception {
        Path file = DIR.resolve(scenario.toLowerCase() + "." + kind + ".txt");
        String normalized = normalize(content);
        if (Boolean.getBoolean("agent.scenario.golden.update")) {
            if (Files.exists(file)) {
                String existing = normalize(Files.readString(file, StandardCharsets.UTF_8));
                if (!existing.equals(normalized)
                        && !Boolean.getBoolean("agent.scenario.golden.allowChange")) {
                    throw new IllegalStateException("快照将变化，确认后加 "
                            + "-Dagent.scenario.golden.allowChange=true: " + file);
                }
            }
            Files.createDirectories(DIR);
            Files.writeString(file, normalized, StandardCharsets.UTF_8);
            return;
        }
        assertThat(file).as("缺少快照，先运行 -Dagent.scenario.golden.update=true").exists();
        assertThat(normalize(Files.readString(file, StandardCharsets.UTF_8)))
                .as(scenario + " 的 " + kind)
                .isEqualTo(normalized);
    }

    /** 快照比较统一按 LF 归一，避免 Windows 签出把文件转成 CRLF 后必然失败。 */
    static String normalize(String value) {
        return value == null ? "" : value.replace("\r\n", "\n");
    }

    /** 旧行为下的 finish 输出上限：PAPER 四场景 200，其余不限。 */
    private static int expectedLimit(AgentScenarioId scenarioId) {
        return switch (scenarioId) {
            case PAPER_RESEARCH, PAPER_TRADER, PAPER_WAREHOUSE_ANALYST, PAPER_TRADE_EVALUATOR -> 200;
            default -> 0;
        };
    }
}
