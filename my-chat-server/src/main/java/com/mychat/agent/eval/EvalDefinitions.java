package com.mychat.agent.eval;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 评估口径定义目录（代码常量，唯一事实源；启动时由 SeedRunner 同步到 agent_eval_definition）。
 * <p>
 * 新增评估族 = 在这里登记一条 definition + 一个 evaluator/recorder；口径变更 = 升版本，不改旧版本。
 */
public final class EvalDefinitions {

    public static final String FAMILY_QUALITY = "QUALITY";
    public static final String FAMILY_BUSINESS = "BUSINESS";
    public static final String FAMILY_RAG = "RAG";
    public static final String FAMILY_OFFLINE = "OFFLINE";

    public static final String QUALITY_DETERMINISTIC = "run.quality.deterministic@1";
    public static final String QUALITY_MAIN_LOOP = "run.quality.main-chat-loop@1";
    public static final String QUALITY_MAIN_CHAT = "run.quality.main-chat@1";
    public static final String QUALITY_WAREHOUSE = "run.quality.warehouse@1";
    public static final String QUALITY_SCORE_REVIEW = "run.quality.score-review@2";
    public static final String QUALITY_EXPLICIT_RUBRIC = "run.quality.explicit-rubric@1";
    public static final String ROLEPLAY_RECAP = "roleplay.recap@rp-eval-v2";
    public static final String PAPER_PERFORMANCE = "paper.performance@v1";
    public static final String PAPER_REPLAY = "paper.replay@v1";
    public static final String PAPER_EVALUATOR = "paper.evaluator@v1";
    public static final String RAG_RETRIEVAL = "rag.retrieval@rag-eval-v1";
    public static final String OFFLINE_MECHANISM = "offline.agent-mechanism@1";

    /** 一条口径定义。 */
    public record Spec(String id, String family, String definitionKey, String version,
                       List<String> scenarioScope, List<Map<String, Object>> metricSchema,
                       Map<String, Object> rubric, boolean active) {
    }

    private static final List<Spec> SPECS = build();

    /** 工具类不实例化。 */
    private EvalDefinitions() {
    }

    /** 全部定义（含 P2 待激活的 DRAFT）。 */
    public static List<Spec> all() {
        return SPECS;
    }

    /** 已激活定义（P0/P1 当前启用）。 */
    public static List<Spec> active() {
        return SPECS.stream().filter(Spec::active).toList();
    }

    /** 按 id 查定义；不存在抛错。 */
    public static Spec require(String id) {
        return SPECS.stream().filter(spec -> spec.id().equals(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("未知评估定义: " + id));
    }

    /** 定义是否存在。 */
    public static boolean exists(String id) {
        return SPECS.stream().anyMatch(spec -> spec.id().equals(id));
    }

    /** 构建定义目录。 */
    private static List<Spec> build() {
        List<Spec> out = new ArrayList<>();
        out.add(spec(QUALITY_DETERMINISTIC, FAMILY_QUALITY, List.of(), List.of(
                metric("contract_passed", "契约通过", 0, 1, null),
                metric("guardrail_hit", "守卫命中", 0, 1, null),
                metric("deliverable_present", "交付非空", 0, 1, null),
                metric("citation_valid", "引用有效", 0, 1, null),
                metric("degraded_expected", "预期降级", 0, 1, null)),
                Map.of("type", "DETERMINISTIC",
                        "verdictRule", "硬闸门失败=FAIL；守卫/引用未验证=WARN；否则 PASS"),
                true));
        out.add(spec(QUALITY_MAIN_LOOP, FAMILY_QUALITY, List.of("MAIN_CHAT"), List.of(
                metric("rounds", "质量环轮次", 0, 2, null),
                metric("last_round_passed", "末轮通过", 0, 1, null)),
                Map.of("type", "EVALUATOR_SPANS", "source", "QualityLoopStage",
                        "onNoTrigger", "SKIPPED"),
                true));
        out.add(spec(QUALITY_MAIN_CHAT, FAMILY_QUALITY, List.of("MAIN_CHAT"), List.of(
                dim("goal_achieved", "目标达成", 1, 5),
                dim("evidence_support", "证据支撑", 1, 5),
                dim("instruction_following", "指令遵循", 1, 5)),
                Map.of("type", "LLM_RUBRIC", "version", "main-chat-quality-v1",
                        "verdictRule", "平均>=4 且无维度<=2 = PASS；平均>=3 且无维度<=1 = WARN；否则 FAIL"),
                true));
        out.add(spec(QUALITY_WAREHOUSE, FAMILY_QUALITY, List.of("PAPER_WAREHOUSE_ANALYST"), List.of(
                dim("evidence_consistency", "证据一致性", 1, 5),
                dim("analysis_completeness", "分析完整性", 1, 5),
                dim("tier_reasonableness", "调级合理性", 1, 5)),
                Map.of("type", "LLM_RUBRIC", "version", "warehouse-quality-v1",
                        "verdictRule", "硬闸门失败=FAIL；平均>=4 且无维度<=2 = PASS；平均>=3 且无维度<=1 = WARN；否则 FAIL"),
                true));
        out.add(spec(QUALITY_SCORE_REVIEW, FAMILY_QUALITY, List.of("PAPER_TRADER", "INTERVIEWER"),
                List.of(metric("overall", "综合评分", 0, 100, 80)),
                Map.of("type", "LLM_SCORE", "version", "score-review-v2",
                        "anchors", List.of(0, 60, 80, 100), "passThreshold", 80,
                        "verdictRule", "score>=80 且 pass=true = PASS；否则 FAIL"),
                true));
        out.add(spec(QUALITY_EXPLICIT_RUBRIC, FAMILY_QUALITY, List.of("PAPER_RESEARCH"),
                List.of(metric("overall", "业务 rubric 评分", 0, 100, null)),
                Map.of("type", "BUSINESS_RUBRIC", "version", "explicit-rubric-v1",
                        "note", "rubric 由业务请求传入；记录 rubricSha256 + 原始分/通过位"),
                true));
        out.add(spec(ROLEPLAY_RECAP, FAMILY_BUSINESS, List.of("ROLEPLAY"), List.of(
                dim("persona_consistency", "人设一致性", 1, 5),
                dim("communication_effect", "沟通效果", 1, 5),
                dim("boundary_compliance", "边界感", 1, 5),
                dim("knowledge_grounding", "知识接地", 1, 5)),
                Map.of("type", "DOMAIN_PROJECTION", "source", "roleplay_evaluation",
                        "version", "rp-eval-v2",
                        "verdictRule", "knowledge_grounding<=2 或 GUARDRAIL_HIT 或 UNVERIFIED_KNOWLEDGE_REF = FAIL；"
                                + "WEAK_EVIDENCE/UNVERIFIED_KNOWLEDGE_EVIDENCE/NO_KNOWLEDGE_CONTEXT 或总分<3 = WARN；否则 PASS"),
                true));
        // 以下为 P2 计划定义：先以 DRAFT 落目录，避免口径漂移；对应 evaluator/projector 上线后再激活
        out.add(draft(spec(PAPER_PERFORMANCE, FAMILY_BUSINESS, List.of("PAPER_TRADE_EVALUATOR"), List.of(
                metric("twr", "时间加权收益", -100, 1000, null),
                metric("excess_return", "超额收益", -100, 1000, null),
                metric("sharpe", "夏普", -10, 20, null),
                metric("max_drawdown", "最大回撤", -100, 0, null)),
                Map.of("type", "DOMAIN_PROJECTION", "source", "paper_stage_summary"), false)));
        out.add(draft(spec(PAPER_REPLAY, FAMILY_BUSINESS, List.of(), List.of(
                metric("total_return", "回测收益", -100, 10000, null),
                metric("max_drawdown", "回测最大回撤", -100, 0, null)),
                Map.of("type", "DOMAIN_PROJECTION", "source", "paper_replay_variant"), false)));
        out.add(draft(spec(PAPER_EVALUATOR, FAMILY_BUSINESS, List.of("PAPER_TRADE_EVALUATOR"), List.of(
                metric("ai_failed", "AI 评估失败", 0, 1, null)),
                Map.of("type", "DOMAIN_PROJECTION", "source", "paper_trade_evaluator_run"), false)));
        out.add(draft(spec(RAG_RETRIEVAL, FAMILY_RAG, List.of(), List.of(
                metric("recall_at_k", "Recall@K", 0, 1, null),
                metric("precision_at_k", "Precision@K", 0, 1, null),
                metric("mrr", "MRR", 0, 1, null),
                metric("ndcg_at_k", "NDCG@K", 0, 1, null)),
                Map.of("type", "DOMAIN_PROJECTION", "source", "rag_eval_run"), false)));
        out.add(draft(spec(OFFLINE_MECHANISM, FAMILY_OFFLINE, List.of(), List.of(
                metric("case_pass", "用例通过", 0, 1, null)),
                Map.of("type", "OFFLINE_REPORT", "source", "agent-eval"), false)));
        return List.copyOf(out);
    }

    /** 构造一条定义。 */
    private static Spec spec(String id, String family, List<String> scope,
                             List<Map<String, Object>> metrics, Map<String, Object> rubric,
                             boolean active) {
        int at = id.lastIndexOf('@');
        String key = at > 0 ? id.substring(0, at) : id;
        String version = at > 0 ? id.substring(at + 1) : "v1";
        return new Spec(id, family, key, version, List.copyOf(scope), List.copyOf(metrics),
                rubric, active);
    }

    /** P2 DRAFT 定义。 */
    private static Spec draft(Spec spec) {
        return new Spec(spec.id(), spec.family(), spec.definitionKey(), spec.version(),
                spec.scenarioScope(), spec.metricSchema(), spec.rubric(), false);
    }

    /** 指标条目。 */
    private static Map<String, Object> metric(String key, String label, int min, int max,
                                              Integer threshold) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("key", key);
        out.put("label", label);
        out.put("type", "NUMBER");
        out.put("scale", Map.of("min", min, "max", max));
        out.put("threshold", threshold);
        out.put("aggregate", "avg");
        out.put("comparable", false);
        return out;
    }

    /** 维度条目（1–5 锚点评分）。 */
    private static Map<String, Object> dim(String key, String label, int min, int max) {
        Map<String, Object> out = metric(key, label, min, max, null);
        out.put("type", "DIMENSION");
        out.put("anchors", List.of(1, 3, 5));
        return out;
    }
}
