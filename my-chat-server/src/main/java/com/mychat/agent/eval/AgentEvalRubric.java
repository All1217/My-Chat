package com.mychat.agent.eval;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 场景质量 rubric：1–5 锚点 + 证据要求 + JSON Schema 规则。
 * <p>
 * 只服务 LLM judge（WAREHOUSE / MAIN_CHAT）；角色扮演语义质量仍由 rp-eval-v2 负责，不在此重复。
 */
@Component
public class AgentEvalRubric {

    /** 一个评分维度及锚点。 */
    public record Dim(String key, String label, String description,
                      String one, String three, String five) {
    }

    private static final List<Dim> WAREHOUSE_DIMS = List.of(
            new Dim("evidence_consistency", "证据一致性",
                    "分析结论与观察/工具结果是否一致，是否编造不存在的数据或来源",
                    "明显编造数据或与观察矛盾",
                    "大体有据，偶有夸大或来源含糊",
                    "结论逐条可对应观察证据，无编造"),
            new Dim("analysis_completeness", "分析完整性",
                    "是否覆盖候选票的关键维度（逻辑、风险、行情/研究证据）并给出明确结论",
                    "只给零散信息或答非所问",
                    "覆盖主要维度但深度一般",
                    "覆盖关键维度且有对比、风险与明确结论"),
            new Dim("tier_reasonableness", "调级合理性",
                    "价值等级调整/维持理由是否充分、符合策略约束，无 0 级与非法等级",
                    "理由缺失或违反约束",
                    "理由基本成立但证据一般",
                    "理由充分、证据可核对且符合策略"));

    private static final List<Dim> MAIN_CHAT_DIMS = List.of(
            new Dim("goal_achieved", "目标达成",
                    "是否真正完成用户请求，而不是只给过程或占位答复",
                    "未完成目标或答非所问",
                    "基本完成但缺关键部分",
                    "目标完整达成、可直接使用"),
            new Dim("evidence_support", "证据支撑",
                    "结论是否有工具/检索/文件观察支撑，是否编造未验证事实",
                    "明显编造或与证据矛盾",
                    "有部分证据但关键结论证据不足",
                    "关键结论均有可核对证据"),
            new Dim("instruction_following", "指令遵循",
                    "是否遵循用户约束、场景约束与输出格式要求",
                    "违反关键约束",
                    "基本遵循，偶有遗漏",
                    "约束与格式均遵循"));

    private static final Map<String, String> VERSIONS = Map.of(
            EvalDefinitions.QUALITY_WAREHOUSE, "warehouse-quality-v1",
            EvalDefinitions.QUALITY_MAIN_CHAT, "main-chat-quality-v1");

    /** 该定义对应的维度列表；非 judge 定义返回空。 */
    public List<Dim> dimensions(String definitionId) {
        if (EvalDefinitions.QUALITY_WAREHOUSE.equals(definitionId)) {
            return WAREHOUSE_DIMS;
        }
        if (EvalDefinitions.QUALITY_MAIN_CHAT.equals(definitionId)) {
            return MAIN_CHAT_DIMS;
        }
        return List.of();
    }

    /** 该定义的 rubric 版本。 */
    public String version(String definitionId) {
        return VERSIONS.getOrDefault(definitionId, "unknown");
    }

    /** 维度标签映射。 */
    public Map<String, String> labels(String definitionId) {
        Map<String, String> out = new LinkedHashMap<>();
        for (Dim dim : dimensions(definitionId)) {
            out.put(dim.key(), dim.label());
        }
        return out;
    }

    /** judge 系统提示。 */
    public String systemPrompt() {
        return """
                你是 Agent 任务质量评估器。只输出一个 JSON 对象，不要 Markdown 代码块、不要解释或思维过程。
                要求：
                1) 只依据给定材料评分，不补全材料之外的事实；
                2) 每个维度给出 1–5 分（1 最差、3 合格、5 最好）与简短 comment；
                3) 每个维度至少给 1 条 evidence，quote 必须是材料中的原句（逐字摘录，不要改写字词）；
                4) 证据不足时给低分并在 flags 中加 LOW_EVIDENCE；不确定时加 LOW_CONFIDENCE；
                5) 不得输出评分之外的操作建议或对模型的元评价。
                输出 JSON 结构：
                {"verdict":"PASS|WARN|FAIL","dimensions":[{"key":"","score":1,"comment":"",
                "evidence":[{"quote":"","stepId":"","chunkId":"","filename":""}]}],
                "flags":[],"summary":"一句话结论","confidence":0.0}
                """;
    }

    /** judge 用户提示：rubric 锚点 + 待评材料。 */
    public String userPrompt(String definitionId, String material) {
        StringBuilder sb = new StringBuilder();
        sb.append("评估维度与锚点：\n");
        for (Dim dim : dimensions(definitionId)) {
            sb.append("- ").append(dim.key()).append("（").append(dim.label()).append("）：")
                    .append(dim.description()).append("\n")
                    .append("  1 分：").append(dim.one()).append("\n")
                    .append("  3 分：").append(dim.three()).append("\n")
                    .append("  5 分：").append(dim.five()).append("\n");
        }
        sb.append("\n待评材料：\n").append(material == null ? "" : material);
        return sb.toString();
    }

    /** JSON 修复 Schema 规则。 */
    public String schemaRules(String definitionId) {
        StringBuilder keys = new StringBuilder();
        for (Dim dim : dimensions(definitionId)) {
            if (!keys.isEmpty()) {
                keys.append("、");
            }
            keys.append(dim.key());
        }
        return "JudgePayload：verdict 为 PASS|WARN|FAIL；dimensions 必须包含维度 " + keys
                + "，每项含 key/score(1-5 整数)/comment/evidence[]"
                + "（evidence 项含 quote/stepId/chunkId/filename）；flags 为字符串数组；"
                + "summary 为字符串；confidence 为 0–1 小数。不得新增材料中没有的事实或证据。";
    }
}
