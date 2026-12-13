package com.mychat.agent.meta;

import com.mychat.agent.api.AgentMetaPolicy;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.runtime.AgentDecision;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** 元认知纯规则测试：预算伸缩、停止裁决、计划校验、证据来源、评分。 */
class MetaCognitionRulesTest {

    /** 辅助：构造一个声明了元认知的场景。 */
    private static AgentScenarioProfile profile(AgentMetaPolicy.BudgetPolicy budgetPolicy) {
        return AgentScenarioProfile.builder(AgentScenarioId.PAPER_TRADER)
                .maxSteps(5)
                .maxToolCalls(8)
                .allowedActions(Set.of("general", "paper_trade_review"))
                .meta(AgentMetaPolicy.builder()
                        .mode(AgentMetaPolicy.Mode.ACTIVE)
                        .budgetPolicy(budgetPolicy)
                        .ceilingSteps(8)
                        .maxMetaCalls(3)
                        .stopAuthority(AgentMetaPolicy.StopAuthority.MODEL_FIRST)
                        .reflectionPolicy(AgentMetaPolicy.ReflectionPolicy.PRE_DELIVERY)
                        .reflectionVetoLimit(1)
                        .build())
                .build();
    }

    /** FIXED 策略下天花板等于 floor，任何扩张都必须被拒。 */
    @Test
    void fixedBudgetNeverExtends() {
        BudgetEnvelope envelope = BudgetEnvelope.of(profile(AgentMetaPolicy.BudgetPolicy.FIXED));
        assertThat(envelope.effectiveMaxSteps()).isEqualTo(5);
        assertThat(envelope.requestExtension(3, 0.75, 120_000, 1_000, 16_000,
                StopScorePolicy.defaults())).isFalse();
    }

    /** ADAPTIVE 下无进展、超次数、分数带外都必须拒绝。 */
    @Test
    void adaptiveExtensionRequiresProgressAndBudget() {
        BudgetEnvelope envelope = BudgetEnvelope.of(profile(AgentMetaPolicy.BudgetPolicy.ADAPTIVE));
        StopScorePolicy policy = StopScorePolicy.defaults();
        assertThat(envelope.requestExtension(0, 0.55, 120_000, 1_000, 16_000, policy)).isFalse();
        assertThat(envelope.requestExtension(2, 0.95, 120_000, 1_000, 16_000, policy)).isFalse();
        assertThat(envelope.requestExtension(2, 0.55, 10_000, 1_000, 16_000, policy)).isFalse();
        assertThat(envelope.requestExtension(2, 0.55, 120_000, 1_000, 16_000, policy)).isTrue();
        assertThat(envelope.effectiveMaxSteps()).isEqualTo(6);
    }

    /** 评审否决只放行一次，用尽后放行但标记原因。 */
    @Test
    void reflectionVetoIsBounded() {
        StopScorePolicy policy = StopScorePolicy.defaults();
        ReflectionOrchestrator.Outcome veto = new ReflectionOrchestrator.Outcome(
                false, "REVISE", "HIGH", "补证据", "MODEL", List.of(), MetaUsage.ZERO, false);
        StopGate.Decision first = StopGate.decide(0.5, policy, true, veto, 0, 1);
        assertThat(first.stop()).isFalse();
        assertThat(first.reason()).isEqualTo("EVAL_VETO");
        StopGate.Decision second = StopGate.decide(0.5, policy, true, veto, 1, 1);
        assertThat(second.stop()).isTrue();
        assertThat(second.reason()).isEqualTo("EVAL_VETO_EXHAUSTED");
    }

    /** 影子模式与低分持仓：影子直接放行，低分继续跑。 */
    @Test
    void scoreGateRespectsThresholdAndShadow() {
        StopScorePolicy policy = StopScorePolicy.defaults();
        assertThat(StopGate.decide(0.1, policy, false, null, 0, 1).stop()).isTrue();
        assertThat(StopGate.decide(0.1, policy, true, null, 0, 1).stop()).isFalse();
        assertThat(StopGate.decide(0.9, policy, true, null, 0, 1).stop()).isTrue();
    }

    /** 计划校验：动作必须在白名单内，且每项要有验收标准。 */
    @Test
    void planValidatorRejectsOutOfScopeItems() {
        AgentScenarioProfile profile = profile(AgentMetaPolicy.BudgetPolicy.FIXED);
        List<MetaAssessment.PlanItemDraft> ok = List.of(
                new MetaAssessment.PlanItemDraft(1, "查数据", "有证据", "general", false),
                new MetaAssessment.PlanItemDraft(2, "给结论", "结论有证据", "", true));
        assertThat(PlanItemValidator.validate(ok, profile)).isEmpty();

        List<MetaAssessment.PlanItemDraft> bad = List.of(
                new MetaAssessment.PlanItemDraft(1, "越权", "有证据", "shell", false),
                new MetaAssessment.PlanItemDraft(2, "无标准", "", "", true));
        assertThat(PlanItemValidator.validate(bad, profile))
                .anyMatch(problem -> problem.contains("白名单"))
                .anyMatch(problem -> problem.contains("验收标准"));
    }

    /** 证据来源：引用超出步骤数的句柄必须被抓出来。 */
    @Test
    void evidenceProvenanceFlagsMissingHandles() {
        List<AgentStepResult> steps = List.of(
                new AgentStepResult(1, "general", AgentStepResult.Status.SUCCEEDED,
                        "观察", "", Map.of()));
        assertThat(EvidenceProvenanceChecker.missing("见 art:s1#general", steps)).isEmpty();
        assertThat(EvidenceProvenanceChecker.missing("见 art:s9#general", steps))
                .containsExactly("art:s9");
    }

    /** 评分：证据充分且计划完成时应该跨过默认阈值。 */
    @Test
    void scoreCrossesThresholdWithEvidence() {
        StopScorePolicy policy = StopScorePolicy.defaults();
        MetaFeatures good = new MetaFeatures(1.0, 1.0, 0.8, 0.2, 0, 0);
        MetaFeatures poor = new MetaFeatures(0, 0, 0.2, 0.9, 0.6, 1.0);
        assertThat(StopScoreModel.score(good, policy)).isGreaterThan(policy.finishThreshold());
        assertThat(StopScoreModel.score(poor, policy)).isLessThan(policy.finishThreshold());
    }

    /** 自主决策：模型 finish 不能绕过证据契约。 */
    @Test
    void evidenceContractBlocksUncitedDraft() {
        ReflectionOrchestrator.Outcome block = new ReflectionOrchestrator.Outcome(
                false, "BLOCK", "BLOCKER", "句柄不存在", "RULE", List.of(), MetaUsage.ZERO, false);
        StopGate.Decision decision = StopGate.decide(0.9, StopScorePolicy.defaults(), true,
                block, 1, 1);
        assertThat(decision.stop()).isFalse();
        assertThat(decision.reason()).isEqualTo("EVIDENCE_REJECTED");
    }

    /** 自检项不能靠"有观察"过关，必须等反思显式置 PASS。 */
    @Test
    void selfCheckOnlyPassesByReflection() {
        List<AgentStepResult> steps = List.of(
                new AgentStepResult(1, "general", AgentStepResult.Status.SUCCEEDED,
                        "观察", "", Map.of()));
        MetaContext ctx = new MetaContext("run-1", null, profile(AgentMetaPolicy.BudgetPolicy.FIXED),
                steps, 2, 1_000, 1, 100);
        PlanLedger.Item pending = new PlanLedger.Item(1, 1, PlanLedger.SELF_CHECK_TITLE,
                "结论有证据", null, true, "PENDING", null, null);
        assertThat(PlanItemVerifier.verify(pending, ctx).verdict()).isEqualTo("UNKNOWN");

        PlanLedger.Item passed = new PlanLedger.Item(1, 1, PlanLedger.SELF_CHECK_TITLE,
                "结论有证据", null, true, "DONE", "PASS", "MODEL");
        assertThat(PlanItemVerifier.verify(passed, ctx).verdict()).isEqualTo("PASS");
    }

    /** 未启用时元认知必须完全短路。 */
    @Test
    void noopCognitionIsInert() {
        NoopMetaCognition noop = NoopMetaCognition.INSTANCE;
        assertThat(noop.active(profile(AgentMetaPolicy.BudgetPolicy.FIXED))).isFalse();
        assertThat(noop.plannerHint("run")).isEmpty();
        assertThat(noop.adjudicate(null, AgentDecision.finish("x")).stop()).isTrue();
    }
}
