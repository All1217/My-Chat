package com.mychat.agent.eval;

import com.mychat.agent.api.AgentRunContext;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.config.AgentEvalProperties;
import com.mychat.entity.po.AgentRun;
import com.mychat.entity.po.AgentRunStep;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** 评估规则：证据回验、判定合成、rubric 与目标装配（脱敏/截断/契约/接地）。 */
class AgentEvalRulesTest {

    private final AgentEvalEvidenceVerifier verifier = new AgentEvalEvidenceVerifier();
    private final AgentEvalRubric rubric = new AgentEvalRubric();

    /** 证据原句可回验；编造证据标 unverified 并加 EVIDENCE_UNVERIFIED。 */
    @Test
    void shouldVerifyEvidenceQuotesAgainstMaterial() {
        String material = "【最终输出】结论：贵州茅台值得关注。证据：营收增长 15%。";
        JudgePayload payload = new JudgePayload("PASS", List.of(
                new JudgePayload.JudgeDimension("evidence_consistency", 5, "一致",
                        List.of(new JudgePayload.JudgeEvidence("结论：贵州茅台值得关注", "step-1", null, null))),
                new JudgePayload.JudgeDimension("analysis_completeness", 4, "完整",
                        List.of(new JudgePayload.JudgeEvidence("营收增长 15%", "step-1", null, null))),
                new JudgePayload.JudgeDimension("tier_reasonableness", 4, "合理",
                        List.of(new JudgePayload.JudgeEvidence("编造的收入数据", "step-1", null, null)))),
                List.of(), "整体不错", 0.9);

        AgentEvalEvidenceVerifier.Result result = verifier.verify(payload,
                rubric.dimensions(EvalDefinitions.QUALITY_WAREHOUSE), material);

        assertThat(result.average()).isEqualTo(4.33);
        assertThat(result.minScore()).isEqualTo(4);
        assertThat(result.anyUnverified()).isTrue();
        assertThat(result.anyVerified()).isTrue();
        assertThat(result.flags()).contains("EVIDENCE_UNVERIFIED");
        assertThat(result.dimensions()).hasSize(3);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> thirdEvidence = (List<Map<String, Object>>)
                result.dimensions().get(2).get("evidence");
        assertThat(thirdEvidence.get(0)).containsEntry("verified", false);
        assertThat(result.dimensions().get(2)).containsEntry("verified", false);
    }

    /** 缺失维度按 1 分记；低置信度加 LOW_CONFIDENCE。 */
    @Test
    void shouldPenalizeMissingDimensionsAndLowConfidence() {
        JudgePayload payload = new JudgePayload(null, List.of(), List.of(), "", 0.3);

        AgentEvalEvidenceVerifier.Result result = verifier.verify(payload,
                rubric.dimensions(EvalDefinitions.QUALITY_MAIN_CHAT), "材料");

        assertThat(result.average()).isEqualTo(1.0);
        assertThat(result.minScore()).isEqualTo(1);
        assertThat(result.flags()).contains("LOW_CONFIDENCE");
        assertThat(result.dimensions()).allSatisfy(dim ->
                assertThat(dim).containsEntry("score", 1).containsEntry("verified", false));
    }

    /** 判定合成规则：1–5 均分、0–100 阈值与确定性硬/软闸门。 */
    @Test
    void shouldComposeVerdictsFromRubricsAndScores() {
        assertThat(AgentEvalVerdict.rubricVerdict(4.0, 2, false)).isEqualTo("PASS");
        assertThat(AgentEvalVerdict.rubricVerdict(4.5, 2, true)).isEqualTo("FAIL");
        assertThat(AgentEvalVerdict.rubricVerdict(3.2, 1, false)).isEqualTo("WARN");
        assertThat(AgentEvalVerdict.rubricVerdict(4.2, 1, false)).isEqualTo("WARN");
        assertThat(AgentEvalVerdict.rubricVerdict(2.9, 2, false)).isEqualTo("FAIL");
        assertThat(AgentEvalVerdict.scoreVerdict(80, 80, true, false)).isEqualTo("PASS");
        assertThat(AgentEvalVerdict.scoreVerdict(79, 80, true, false)).isEqualTo("FAIL");
        assertThat(AgentEvalVerdict.scoreVerdict(85, 80, false, false)).isEqualTo("FAIL");
        assertThat(AgentEvalVerdict.scoreVerdict(90, 80, true, true)).isEqualTo("FAIL");
        assertThat(AgentEvalVerdict.deterministicVerdict(false, false)).isEqualTo("PASS");
        assertThat(AgentEvalVerdict.deterministicVerdict(false, true)).isEqualTo("WARN");
        assertThat(AgentEvalVerdict.deterministicVerdict(true, false)).isEqualTo("FAIL");
        assertThat(AgentEvalVerdict.needsReview("WARN")).isTrue();
        assertThat(AgentEvalVerdict.needsReview("PASS")).isFalse();
    }

    /** rubric 只覆盖软质量定义且有版本与锚点。 */
    @Test
    void shouldExposeRubricOnlyForJudgeDefinitions() {
        assertThat(rubric.dimensions(EvalDefinitions.QUALITY_WAREHOUSE)).hasSize(3);
        assertThat(rubric.dimensions(EvalDefinitions.QUALITY_MAIN_CHAT)).hasSize(3);
        assertThat(rubric.dimensions(EvalDefinitions.QUALITY_DETERMINISTIC)).isEmpty();
        assertThat(rubric.version(EvalDefinitions.QUALITY_WAREHOUSE))
                .isEqualTo("warehouse-quality-v1");
        String prompt = rubric.userPrompt(EvalDefinitions.QUALITY_WAREHOUSE, "待评材料");
        assertThat(prompt).contains("evidence_consistency", "1 分", "5 分", "待评材料");
        assertThat(rubric.schemaRules(EvalDefinitions.QUALITY_WAREHOUSE))
                .contains("evidence_consistency", "tier_reasonableness");
    }

    /** 目标装配：包含目标/输出/观察/引用/契约/守卫并脱敏；DB 装配走摘要与步骤。 */
    @Test
    void shouldAssembleSanitizedEvaluationTarget() {
        EvaluationTargetAssembler assembler = new EvaluationTargetAssembler(new AgentEvalProperties());
        AgentRunContext context = new AgentRunContext("run-1", AgentScenarioId.MAIN_CHAT,
                "conv", "user", null, null, null, Map.of());
        AgentRunRequest request = new AgentRunRequest("请分析 000001，api_key=sk-secret-123",
                context, Map.of());
        AgentStepResult step = new AgentStepResult(1, "analyze", AgentStepResult.Status.SUCCEEDED,
                "观察内容：营收增长", null, Map.of(
                "citations", List.of(Map.of("filename", "report.md")),
                "outputContract", "PASSED",
                "guardrailRule", "SPAM"));
        AgentRunResult result = new AgentRunResult(AgentRunResult.Status.SUCCEEDED, "结论：关注",
                List.of(step), null, Map.of());
        AgentScenarioProfile profile = new AgentScenarioProfile(AgentScenarioId.MAIN_CHAT, "test",
                Set.of("analyze"), Set.of(), 4, 4, "text", "direct");

        EvaluationTargetAssembler.Target target = assembler.assemble(request, profile, result,
                EvalDefinitions.QUALITY_MAIN_CHAT);

        assertThat(target.text()).contains("【用户目标】", "【最终输出】", "【动作观察摘要】",
                "观察内容：营收增长", "report.md", "契约：PASSED", "守卫命中：SPAM");
        assertThat(target.text()).doesNotContain("sk-secret-123");
        assertThat(target.text()).contains("[REDACTED]");
        assertThat(target.chars()).isEqualTo(target.text().length());

        AgentRun run = new AgentRun();
        run.setScenario("MAIN_CHAT");
        run.setInputSummary("目标摘要");
        run.setOutputSummary("输出摘要");
        AgentRunStep dbStep = new AgentRunStep();
        dbStep.setActionId("analyze");
        dbStep.setOutputSummary("步骤摘要");
        dbStep.setCitations(List.of(Map.of("filename", "report.md")));
        dbStep.setMetadata(Map.of("outputContract", "VIOLATED"));
        EvaluationTargetAssembler.Target fromDb = assembler.assembleFromDb(run, List.of(dbStep),
                EvalDefinitions.QUALITY_MAIN_CHAT);
        assertThat(fromDb.text()).contains("目标摘要", "输出摘要", "步骤摘要", "report.md",
                "契约：VIOLATED");
    }
}
