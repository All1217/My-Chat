package com.mychat.agent.api;

import com.mychat.agent.scenario.ScenarioDeclarations;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** plan2 的 Profile 契约快照：旧 12 字段与 plan1 一致，新 3 字段等于声明值。 */
class ScenarioProfileContractTest {

    /**
     * 8 个既有场景的旧字段必须与改造前逐字一致（含 plan2 前的预算值）；
     * MAIN_CHAT 在 Phase B 新增证据读取/检索动作（recall 暂时保留，由后续阶段再收口）。
     *
     * <p>2026-12-12：四个同义策略类合并为 {@code OrchestratorWorkersStrategy} 后，
     * 所有场景的 {@code workflowStrategy} 统一为 {@code orchestrator-workers}，
     * 其余字段逐字不变；该字段此后只作声明与启动期校验，不再表示不同执行器。
     */
    @Test
    void shouldKeepLegacyFieldsUnchanged() {
        assertThat(legacy(profile(AgentScenarioId.MAIN_CHAT))).isEqualTo(
                "MAIN_CHAT|phase4-v1|file,general,read_artifact,recall,retrieve_kb,search,search_evidence,shell|file,mcp,shell,web-search|6|8|text|main-chat|orchestrator-workers|main-conversation|main-chat|main-chat");
        assertThat(legacy(profile(AgentScenarioId.ROLEPLAY))).isEqualTo(
                "ROLEPLAY|phase5-v1|roleplay||4|1|text|roleplay|orchestrator-workers|isolated-conversation|roleplay|none");
        assertThat(legacy(profile(AgentScenarioId.MARKET_ANALYSIS))).isEqualTo(
                "MARKET_ANALYSIS|phase5-v1|general,market_research,recall|web-search|6|6|market_analysis|market-evidence|orchestrator-workers|ephemeral|market-analysis|explicit-rubric");
        assertThat(legacy(profile(AgentScenarioId.INTERVIEWER))).isEqualTo(
                "INTERVIEWER|phase5-v1|interview||5|4|interview_assessment|interview-score|orchestrator-workers|isolated-conversation|interviewer|score-review");
        assertThat(legacy(profile(AgentScenarioId.PAPER_RESEARCH))).isEqualTo(
                "PAPER_RESEARCH|phase5-v1|general,paper_research,recall|mcp-crawler,paper-market,paper-note-batch,paper-research-feed,paper-strategy,web-search|8|10|research_card_batch|paper-research|orchestrator-workers|ephemeral|paper-research|explicit-rubric");
        assertThat(legacy(profile(AgentScenarioId.PAPER_TRADER))).isEqualTo(
                "PAPER_TRADER|phase5-v1|general,paper_trade_review,recall|paper-decision,paper-decision-write,paper-market,paper-run,paper-strategy,paper-trade-exec|5|8|trade_decision_batch|paper-trader|orchestrator-workers|ephemeral|paper-trader|score-review");
        assertThat(legacy(profile(AgentScenarioId.PAPER_WAREHOUSE_ANALYST))).isEqualTo(
                "PAPER_WAREHOUSE_ANALYST|phase5-v1|general,paper_warehouse_analyze,recall|paper-market,paper-note,paper-research-feed,paper-strategy,web-search|4|8|text|paper-warehouse-analyst|orchestrator-workers|ephemeral|paper-warehouse-analyst|none");
        assertThat(legacy(profile(AgentScenarioId.PAPER_TRADE_EVALUATOR))).isEqualTo(
                "PAPER_TRADE_EVALUATOR|phase5-v1|general,paper_trade_evaluate,recall|mcp-crawler,paper-decision,paper-market,paper-note,paper-research-feed,paper-run,paper-strategy,web-search|6|10|stage_eval_batch|paper-trade-evaluator|orchestrator-workers|ephemeral|paper-trade-evaluator|none");
    }

    /** 新字段：主聊天空值走默认，PAPER 场景带规则与上限。 */
    @Test
    void shouldExposeDeclaredPlanFields() {
        AgentScenarioProfile main = profile(AgentScenarioId.MAIN_CHAT);
        assertThat(main.systemConstraint()).isEmpty();
        assertThat(main.plannerGuidance()).isEmpty();
        assertThat(main.finalOutputLimit()).isZero();

        AgentScenarioProfile trader = profile(AgentScenarioId.PAPER_TRADER);
        assertThat(trader.systemConstraint()).contains("recordAiDecisions");
        assertThat(trader.plannerGuidance())
                .contains("【PAPER 强制规则】")
                .contains("paper_trade_review");
        assertThat(trader.finalOutputLimit()).isEqualTo(200);

        assertThat(profile(AgentScenarioId.ROLEPLAY).systemConstraint())
                .contains("严格保持角色设定");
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

    /** 从声明取 Profile。 */
    private static AgentScenarioProfile profile(AgentScenarioId scenarioId) {
        return ScenarioDeclarations.profile(scenarioId);
    }
}
