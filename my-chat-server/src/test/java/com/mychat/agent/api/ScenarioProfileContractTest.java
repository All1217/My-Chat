package com.mychat.agent.api;

import com.mychat.agent.runtime.AgentRuntimeConfiguration;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** plan1 的 Profile 契约快照：旧 12 字段逐字不变，新 3 字段以空值接入。 */
class ScenarioProfileContractTest {

    private final AgentRuntimeConfiguration configuration = new AgentRuntimeConfiguration();

    /** 8 个既有 Profile 的旧字段必须与改造前逐字一致。 */
    @Test
    void shouldKeepLegacyFieldsUnchanged() {
        assertThat(legacy(configuration.mainChatRuntimeProfile())).isEqualTo(
                "MAIN_CHAT|phase4-v1|file,general,retrieve_kb,search,shell|file,mcp,shell,web-search|6|8|text|main-chat|orchestrator-workers|main-conversation|main-chat|main-chat");
        assertThat(legacy(configuration.roleplayRuntimeProfile())).isEqualTo(
                "ROLEPLAY|phase5-v1|roleplay||4|0|text|roleplay|chain|isolated-conversation|roleplay|none");
        assertThat(legacy(configuration.marketAnalysisRuntimeProfile())).isEqualTo(
                "MARKET_ANALYSIS|phase5-v1|general,market_research|web-search|6|6|market_analysis|market-evidence|orchestrator-workers|ephemeral|market-analysis|explicit-rubric");
        assertThat(legacy(configuration.interviewerRuntimeProfile())).isEqualTo(
                "INTERVIEWER|phase5-v1|interview||5|0|interview_assessment|interview-score|chain|isolated-conversation|interviewer|score-review");
        assertThat(legacy(configuration.paperResearchRuntimeProfile())).isEqualTo(
                "PAPER_RESEARCH|phase5-v1|general,paper_research|mcp-crawler,paper-market,paper-note-batch,paper-research-feed,paper-strategy,web-search|8|10|research_card_batch|paper-research|orchestrator-workers|ephemeral|paper-research|explicit-rubric");
        assertThat(legacy(configuration.paperTraderRuntimeProfile())).isEqualTo(
                "PAPER_TRADER|phase5-v1|general,paper_trade_review|paper-decision,paper-decision-write,paper-market,paper-run,paper-strategy,paper-trade-exec|5|8|trade_decision_batch|paper-trader|chain|ephemeral|paper-trader|score-review");
        assertThat(legacy(configuration.paperWarehouseAnalystRuntimeProfile())).isEqualTo(
                "PAPER_WAREHOUSE_ANALYST|phase5-v1|general,paper_warehouse_analyze|paper-market,paper-note,paper-research-feed,paper-strategy,web-search|4|8|text|paper-warehouse-analyst|chain|ephemeral|paper-warehouse-analyst|none");
        assertThat(legacy(configuration.paperTradeEvaluatorRuntimeProfile())).isEqualTo(
                "PAPER_TRADE_EVALUATOR|phase5-v1|general,paper_trade_evaluate|mcp-crawler,paper-decision,paper-market,paper-note,paper-research-feed,paper-run,paper-strategy,web-search|6|10|stage_eval_batch|paper-trade-evaluator|chain|ephemeral|paper-trade-evaluator|none");
    }

    /** 新字段必须存在，且既有 Profile 默认空串/0，保证行为不变。 */
    @Test
    void shouldExposePlanFieldsWithEmptyDefaults() throws Exception {
        List<String> components = Arrays.stream(AgentScenarioProfile.class.getRecordComponents())
                .map(java.lang.reflect.RecordComponent::getName)
                .collect(Collectors.toList());
        assertThat(components).contains("systemConstraint", "plannerGuidance", "finalOutputLimit");

        for (AgentScenarioProfile profile : allProfiles()) {
            assertThat(text(profile, "systemConstraint")).isEmpty();
            assertThat(text(profile, "plannerGuidance")).isEmpty();
            assertThat(number(profile, "finalOutputLimit")).isZero();
        }
    }

    /** 拼出只含旧 12 字段的可比对字符串；集合排序后比较，避免 Set 顺序影响。 */
    @SuppressWarnings("deprecation")
    private static String legacy(AgentScenarioProfile profile) {
        return String.join("|",
                profile.scenarioId().name(),
                profile.version(),
                sorted(profile.allowedActions()),
                sorted(profile.allowedTools()),
                String.valueOf(profile.maxSteps()),
                String.valueOf(profile.maxToolCalls()),
                profile.outputType(),
                profile.answerPolicy(),
                profile.workflowStrategy(),
                profile.memoryPolicy(),
                profile.contextPolicy(),
                profile.qualityPolicy());
    }

    /** 集合排序后逗号拼接。 */
    private static String sorted(java.util.Set<String> values) {
        return values.stream().sorted().collect(Collectors.joining(","));
    }

    /** 反射读取新增字段，避免测试在字段存在前无法编译。 */
    private static String text(AgentScenarioProfile profile, String accessor) throws Exception {
        Method method = AgentScenarioProfile.class.getMethod(accessor);
        Object value = method.invoke(profile);
        return value == null ? "" : String.valueOf(value);
    }

    /** 反射读取整型新字段。 */
    private static int number(AgentScenarioProfile profile, String accessor) throws Exception {
        Method method = AgentScenarioProfile.class.getMethod(accessor);
        return ((Number) method.invoke(profile)).intValue();
    }

    /** 8 个正式场景的 Profile 列表。 */
    private List<AgentScenarioProfile> allProfiles() {
        return List.of(
                configuration.mainChatRuntimeProfile(),
                configuration.roleplayRuntimeProfile(),
                configuration.marketAnalysisRuntimeProfile(),
                configuration.interviewerRuntimeProfile(),
                configuration.paperResearchRuntimeProfile(),
                configuration.paperTraderRuntimeProfile(),
                configuration.paperWarehouseAnalystRuntimeProfile(),
                configuration.paperTradeEvaluatorRuntimeProfile());
    }
}
