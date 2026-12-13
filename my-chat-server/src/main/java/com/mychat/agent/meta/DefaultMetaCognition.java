package com.mychat.agent.meta;

import com.mychat.agent.api.AgentMetaPolicy;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.runtime.AgentDecision;
import com.mychat.config.AgentMetaProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 元认知主实现：把「要不要规划 / 要不要反思 / 还能不能跑 / 是否该停」收成一处判断。
 * <p>
 * 只读运行事实、只写自己的表；任何内部异常都降级，不改变 {@code AgentLoop} 的既有路径。
 */
@Component
public class DefaultMetaCognition implements MetaCognition {

    private static final Logger log = LoggerFactory.getLogger(DefaultMetaCognition.class);
    /** 证据覆盖达到该值时可视为"证据够用"。 */
    private static final int EVIDENCE_FOR_EXTEND = 2;

    private final MetaPolicyResolver resolver;
    private final MetaPolicyRepository policyRepository;
    private final MetaAssessmentClient client;
    private final ReflectionOrchestrator reflection;
    private final PlanLedger ledger;
    private final MetaTraceWriter writer;
    private final AgentMetaProperties properties;
    private final Map<String, RunMeta> runs = new ConcurrentHashMap<>();

    /** 注入元认知各组件。 */
    public DefaultMetaCognition(MetaPolicyResolver resolver,
                                MetaPolicyRepository policyRepository,
                                MetaAssessmentClient client,
                                ReflectionOrchestrator reflection,
                                PlanLedger ledger,
                                MetaTraceWriter writer,
                                AgentMetaProperties properties) {
        this.resolver = resolver;
        this.policyRepository = policyRepository;
        this.client = client;
        this.reflection = reflection;
        this.ledger = ledger;
        this.writer = writer;
        this.properties = properties;
    }

    /** 该场景这一轮是否启用。 */
    @Override
    public boolean active(AgentScenarioProfile profile) {
        return resolver.active(profile);
    }

    /** 建立包络；只有该场景真正启用时才登记内存状态，否则所有接缝短路。 */
    @Override
    public BudgetEnvelope envelope(AgentRunRequest request, AgentScenarioProfile profile) {
        BudgetEnvelope envelope = BudgetEnvelope.of(profile);
        if (resolver.active(profile)) {
            runs.computeIfAbsent(request.context().runId(), id -> new RunMeta(envelope));
        }
        return envelope;
    }

    /** 决策前：首次生成账本、刷新评分、按需扩张预算。 */
    @Override
    public void beforeStep(MetaContext ctx) {
        RunMeta state = state(ctx);
        if (state == null) {
            return;
        }
        try {
            state.adjudicating = resolver.adjudicating(ctx.profile());
            String mode = state.adjudicating ? "ACTIVE" : "SHADOW";
            writer.ensureRun(ctx, state.envelope, mode, policyRepository
                    .policyFor(ctx.profile()).version());
            if (!state.plan.present()) {
                assess(ctx, state, "PLAN");
            }
            refresh(ctx, state);
            requestExtension(ctx, state);
            state.hint = hint(state);
        } catch (RuntimeException exception) {
            log.warn("元认知 beforeStep 降级 runId={}: {}", ctx.runId(), exception.getMessage());
        }
    }

    /** 动作后：更新计划项判定与特征，必要时补一次自评。 */
    @Override
    public void afterStep(MetaContext ctx, AgentStepResult step) {
        RunMeta state = state(ctx);
        if (state == null) {
            return;
        }
        try {
            verifyPlanItems(ctx, state);
            refresh(ctx, state);
            if (shouldAssess(ctx, state)) {
                assess(ctx, state, "STEP");
                refresh(ctx, state);
            }
        } catch (RuntimeException exception) {
            log.warn("元认知 afterStep 降级 runId={}: {}", ctx.runId(), exception.getMessage());
        }
    }

    /** 模型提出 finish 时的三方裁决。 */
    @Override
    public StopGate.Decision adjudicate(MetaContext ctx, AgentDecision decision) {
        RunMeta state = state(ctx);
        if (state == null || !state.adjudicating) {
            return new StopGate.Decision(true, "MODEL_FINISH", "");
        }
        try {
            StopScorePolicy policy = policyRepository.policyFor(ctx.profile());
            ReflectionOrchestrator.Outcome outcome = null;
            if (ctx.profile().meta().reflectionPolicy()
                    == AgentMetaPolicy.ReflectionPolicy.PRE_DELIVERY) {
                outcome = runReflection(ctx, state, decision);
            }
            int used = state.vetoes;
            StopGate.Decision result = StopGate.decide(state.stopScore, policy, true,
                    outcome, used, ctx.profile().meta().reflectionVetoLimit());
            if (!result.stop() && outcome != null && !outcome.pass()
                    && !outcome.ruleDecided()) {
                state.vetoes = used + 1;
            }
            if ("EVAL_VETO_EXHAUSTED".equals(result.reason())) {
                state.manualReview = true;
            }
            state.stopReason = result.reason();
            if (result.hasFeedback()) {
                state.feedback = result.feedback();
            }
            return result;
        } catch (RuntimeException exception) {
            log.warn("元认知裁决降级 runId={}: {}", ctx.runId(), exception.getMessage());
            return new StopGate.Decision(true, "META_DEGRADED", "");
        }
    }

    /** Planner 提示里的元认知提示。 */
    @Override
    public String plannerHint(String runId) {
        RunMeta state = runs.get(runId);
        return state == null ? "" : state.hint;
    }

    /** 上一轮评审的修订要求。 */
    @Override
    public String reflectionFeedback(String runId) {
        RunMeta state = runs.get(runId);
        return state == null ? "" : state.feedback;
    }

    /** 取出并清零 token 用量。 */
    @Override
    public MetaUsage drainUsage(String runId) {
        RunMeta state = runs.get(runId);
        if (state == null) {
            return MetaUsage.ZERO;
        }
        MetaUsage usage = state.usage;
        state.usage = MetaUsage.ZERO;
        return usage;
    }

    /** 账本渲染文本。 */
    @Override
    public String planRender(String runId) {
        RunMeta state = runs.get(runId);
        return state == null ? "" : state.plan.render();
    }

    /** 本次 Run 的停止原因。 */
    @Override
    public String stopReason(String runId) {
        RunMeta state = runs.get(runId);
        return state == null || !state.adjudicating ? "" : state.stopReason;
    }

    /** Run 结束：回写总结并清内存。 */
    @Override
    public void forget(String runId) {
        RunMeta state = runs.remove(runId);
        if (state == null) {
            return;
        }
        writer.complete(runId, new MetaTraceWriter.MetaSummary(
                state.stopReason, state.stopScore, state.confidence, state.confidence,
                state.plan.version(), state.metaCalls, state.reflectionRounds,
                state.vetoes, state.extensions, state.stepsUsed,
                state.degraded, state.manualReview, "MODEL_FINISH".equals(state.stopReason)));
    }

    /** 跑一次交付前反思并落库。 */
    private ReflectionOrchestrator.Outcome runReflection(MetaContext ctx, RunMeta state,
                                                         AgentDecision decision) {
        DeliverySubjectResolver.Subject subject = DeliverySubjectResolver.resolve(
                ctx.profile(), ctx.steps(), decision.finalOutput());
        state.reflectionRounds++;
        ReflectionOrchestrator.Outcome outcome = reflection.reflect(ctx, decision.finalOutput(),
                subject, state.plan, state.gaps, ctx.profile().meta());
        state.usage = state.usage.plus(outcome.usage());
        state.degraded = state.degraded || outcome.degraded();
        state.manualReview = state.manualReview || outcome.degraded();
        if (!outcome.pass() && !outcome.ruleDecided()) {
            state.feedback = outcome.hint();
        }
        writer.reflection(ctx, state.plan.version(), state.reflectionRounds, "PRE_DELIVERY",
                subject.kind().name(), outcome);
        // 反思放行才把代码强制的自检项置 PASS；否则它保持 UNKNOWN，计划完成度上不去
        if (outcome.pass()) {
            markSelfCheckPassed(ctx, state);
        }
        return outcome;
    }

    /** 给 SELF_CHECK 项置 PASS；这是"自检通过"的唯一入口。 */
    private void markSelfCheckPassed(MetaContext ctx, RunMeta state) {
        for (PlanLedger.Item item : state.plan.items()) {
            if (PlanLedger.SELF_CHECK_TITLE.equals(item.title())) {
                ledger.applyVerdict(ctx.runId(), item, new PlanItemVerifier.Verdict("PASS", "MODEL"));
            }
        }
        state.plan = ledger.load(ctx.runId());
    }

    /** 调一次自评并按需落账本。 */
    private void assess(MetaContext ctx, RunMeta state, String source) {
        if (state.metaCalls >= Math.max(1, properties.getMaxAssessmentPerRun())) {
            return;
        }
        state.metaCalls++;
        MetaAssessmentClient.Result result = client.assess(ctx, state.hint);
        if (result == null) {
            state.degraded = true;
            return;
        }
        MetaAssessment assessment = result.assessment();
        state.usage = state.usage.plus(result.usage());
        state.confidence = assessment.confidence();
        state.gaps = assessment.blockingGaps();
        state.wantExtend = "EXTEND".equalsIgnoreCase(assessment.budgetRequest());
        savePlan(ctx, state, assessment);
        MetaFeatures features = MetaFeatureExtractor.extract(ctx, state.plan.done(),
                state.plan.total(), state.gaps.size()).withConfidence(state.confidence);
        state.stopScore = StopScoreModel.score(features, policyRepository.policyFor(ctx.profile()));
        writer.assessment(ctx, features, state.stopScore, assessment, result.usage(), source);
    }

    /** 计划为空或要求重规划时落新版本账本。 */
    private void savePlan(MetaContext ctx, RunMeta state, MetaAssessment assessment) {
        boolean replan = !state.plan.present() || "REPLAN".equalsIgnoreCase(assessment.mode());
        if (!replan || assessment.planItems().isEmpty()) {
            return;
        }
        List<MetaAssessment.PlanItemDraft> drafts = assessment.planItems();
        if (!PlanItemValidator.validate(drafts, ctx.profile()).isEmpty()) {
            drafts = PlanItemValidator.fallback();
        }
        int oldVersion = state.plan.version();
        int version = ledger.save(ctx.runId(), drafts);
        if (version <= 0) {
            return;
        }
        if (oldVersion > 0) {
            ledger.supersede(ctx.runId(), oldVersion, version);
        }
        state.plan = ledger.load(ctx.runId());
        writer.plan(ctx.runId(), state.plan);
    }

    /** 逐项判定账本项并回写。 */
    private void verifyPlanItems(MetaContext ctx, RunMeta state) {
        if (!state.plan.present()) {
            return;
        }
        for (PlanLedger.Item item : state.plan.items()) {
            PlanItemVerifier.Verdict verdict = PlanItemVerifier.verify(item, ctx);
            ledger.applyVerdict(ctx.runId(), item, verdict);
        }
        state.plan = ledger.load(ctx.runId());
    }

    /** 刷新特征与评分。 */
    private void refresh(MetaContext ctx, RunMeta state) {
        MetaFeatures features = MetaFeatureExtractor.extract(ctx, state.plan.done(),
                state.plan.total(), state.gaps.size()).withConfidence(state.confidence);
        state.stopScore = StopScoreModel.score(features, policyRepository.policyFor(ctx.profile()));
        state.stepsUsed = ctx.nextStepIndex() - 1;
    }

    /** 按自评的预算请求尝试扩张；四条闸门都在 BudgetEnvelope 里。 */
    private void requestExtension(MetaContext ctx, RunMeta state) {
        if (!state.wantExtend) {
            return;
        }
        state.wantExtend = false;
        MetaContext.Budget budget = ctx.budget();
        int from = state.envelope.effectiveMaxSteps();
        int progress = (int) Math.min(Integer.MAX_VALUE, ctx.succeededSteps())
                - EVIDENCE_FOR_EXTEND;
        boolean granted = state.envelope.requestExtension(
                Math.max(0, progress), state.stopScore,
                Math.max(0, budget.maxDurationMs() - ctx.elapsedMs()),
                ctx.tokensUsed(), budget.maxTokens(),
                policyRepository.policyFor(ctx.profile()));
        if (granted) {
            state.extensions++;
            writer.budget(ctx.runId(), from, state.envelope.effectiveMaxSteps());
        }
    }

    /** 是否值得再花一次自评：失败步或临近上限时补一次，总数受配置限制。 */
    private boolean shouldAssess(MetaContext ctx, RunMeta state) {
        if (state.metaCalls >= Math.max(1, properties.getMaxAssessmentPerRun())) {
            return false;
        }
        return ctx.lastStepFailed() || ctx.nextStepIndex() > ctx.profile().maxSteps();
    }

    /** 生成注入 Planner 的短提示。 */
    private String hint(RunMeta state) {
        if (state.gaps.isEmpty()) {
            return state.plan.present()
                    ? "计划完成度 " + Math.round(state.plan.completion() * 100) + "%。"
                    : "";
        }
        return "未解决缺口：" + String.join("；", state.gaps);
    }

    /** 取本 Run 的元认知状态；未登记返回 null。 */
    private RunMeta state(MetaContext ctx) {
        return ctx == null ? null : runs.get(ctx.runId());
    }

    /** 单 Run 的元认知内存状态。 */
    private static final class RunMeta {

        private final BudgetEnvelope envelope;
        private PlanLedger.Snapshot plan = PlanLedger.Snapshot.empty();
        private List<String> gaps = List.of();
        private double stopScore;
        private double confidence = 0.5;
        private String hint = "";
        private String feedback = "";
        private String stopReason = "";
        private int metaCalls;
        private int vetoes;
        private int reflectionRounds;
        private int extensions;
        private int stepsUsed;
        private boolean degraded;
        private boolean manualReview;
        private boolean adjudicating;
        private boolean wantExtend;
        private MetaUsage usage = MetaUsage.ZERO;

        /** 固定包络。 */
        private RunMeta(BudgetEnvelope envelope) {
            this.envelope = envelope;
        }
    }
}
