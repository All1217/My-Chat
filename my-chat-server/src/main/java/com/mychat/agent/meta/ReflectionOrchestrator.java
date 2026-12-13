package com.mychat.agent.meta;

import com.mychat.agent.api.AgentMetaPolicy;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.List;

/**
 * 交付前反思：先跑确定性硬规则，再交给评审。
 * <p>
 * 评审有两种形态：Profile 声明了独立审单场景时走真实 Run（换模型、只读工具）；
 * 否则退回单次结构化评审。确定性规则能拦住的（空交付、证据句柄不存在）不花模型调用。
 */
@Component
public class ReflectionOrchestrator {

    private final MetaAssessmentClient client;
    private final ObjectProvider<ReviewerAgentClient> reviewer;

    /** 注入单次评审客户端与可选审单 Agent。 */
    @org.springframework.beans.factory.annotation.Autowired
    public ReflectionOrchestrator(MetaAssessmentClient client,
                                  ObjectProvider<ReviewerAgentClient> reviewer) {
        this.client = client;
        this.reviewer = reviewer;
    }

    /** 兼容既有测试装配：无审单 Agent 时退回单次评审。 */
    public ReflectionOrchestrator(MetaAssessmentClient client) {
        this(client, null);
    }

    /**
     * 评审候选交付。
     *
     * @param ctx     运行快照
     * @param draft   候选交付正文
     * @param subject 评审对象
     * @param plan    当前账本
     * @param gaps    已知缺口
     * @param meta    场景声明
     */
    public Outcome reflect(MetaContext ctx, String draft,
                           DeliverySubjectResolver.Subject subject,
                           PlanLedger.Snapshot plan, List<String> gaps, AgentMetaPolicy meta) {
        // 1. 空交付直接驳回，不调模型
        if (draft == null || draft.isBlank()) {
            return Outcome.rule(false, "REVISE", "HIGH", "交付内容为空，请补充结论");
        }
        if (subject != null && subject.content() != null && subject.content().isBlank()) {
            return Outcome.rule(false, "REVISE", "HIGH", "评审对象为空，请先产出" + subject.kind());
        }
        // 2. 证据契约：引用了不存在的句柄，硬驳回且不计评审否决次数
        if (meta.evidenceContract() == AgentMetaPolicy.EvidenceContract.CLAIM_CITED) {
            List<String> missing = EvidenceProvenanceChecker.missing(draft, ctx.steps());
            if (!missing.isEmpty()) {
                return Outcome.rule(false, "BLOCK", "BLOCKER",
                        "引用了不存在的证据句柄: " + String.join(", ", missing));
            }
        }
        // 3. 语义评审：优先走独立审单场景，不可用时回落单次评审
        String subjectText = subject == null ? draft : subject.content();
        String kind = subject == null ? "TEXT_ANSWER" : subject.kind().name();
        String rubric = ReflectionRubricBuilder.build(ctx.profile(), plan, gaps);
        ReviewerAgentClient reviewerAgent = reviewer == null ? null : reviewer.getIfAvailable();
        if (reviewerAgent != null && StringUtils.hasText(meta.reviewerScenario())) {
            Outcome outcome = reviewerAgent.review(meta.reviewerScenario(), subjectText,
                    rubric, ctx);
            if (outcome != null) {
                return outcome;
            }
        }
        MetaAssessmentClient.ReviewResult reviewed = client.evaluate(
                rubric, kind, subjectText, evidenceDigest(ctx));
        if (reviewed == null) {
            // 评审不可用时放行但标记人工复核，避免把 Run 卡死
            return new Outcome(true, "PASS", "LOW", "", "RULE", List.of(),
                    MetaUsage.ZERO, true);
        }
        MetaAssessmentClient.Review review = reviewed.review();
        boolean pass = review.pass();
        return new Outcome(pass, review.verdict(), review.severity(),
                review.rewriteHint(), "MODEL", review.findings(),
                reviewed.usage(), false);
    }

    /** 证据摘要：只给最近成功步骤的观察片段与句柄，避免超长。 */
    private static String evidenceDigest(MetaContext ctx) {
        StringBuilder builder = new StringBuilder();
        int from = Math.max(0, ctx.steps().size() - 4);
        for (int i = from; i < ctx.steps().size(); i++) {
            var step = ctx.steps().get(i);
            if (step.status() != com.mychat.agent.api.AgentStepResult.Status.SUCCEEDED) {
                continue;
            }
            String text = step.observation() == null ? "" : step.observation().trim();
            builder.append("- art:s").append(step.index()).append('#').append(step.actionId())
                    .append(": ")
                    .append(text.length() <= 400 ? text : text.substring(0, 400) + "…")
                    .append('\n');
        }
        return builder.toString();
    }

    /** 一次反思的结论。 */
    public record Outcome(boolean pass, String verdict, String severity, String hint,
                          String decidedBy, List<String> findings, MetaUsage usage,
                          boolean degraded) {

        /** 确定性规则给出的结论：不消耗评审否决次数。 */
        static Outcome rule(boolean pass, String verdict, String severity, String hint) {
            return new Outcome(pass, verdict, severity, hint, "RULE",
                    List.of(), MetaUsage.ZERO, false);
        }

        /** 是否由确定性规则判定。 */
        public boolean ruleDecided() {
            return "RULE".equals(decidedBy);
        }

        /** 是否阻断级别。 */
        public boolean blocking() {
            return !pass && ("BLOCKER".equals(severity) || "BLOCK".equals(verdict));
        }
    }
}
