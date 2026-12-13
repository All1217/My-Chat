package com.mychat.agent.meta;

import java.util.List;
import java.util.Map;

/** 一次元认知自评的结构化结果；模型只给离散判断与缺口清单。 */
public record MetaAssessment(
        String mode,
        double confidence,
        String evidenceSufficiency,
        List<String> claimEvidenceIds,
        List<String> blockingGaps,
        List<PlanItemDraft> planItems,
        String budgetRequest,
        String publicSummary) {

    /** 模型给出的计划项草案；完成判定不在这里。 */
    public record PlanItemDraft(int no, String title, String acceptance, String actionId,
                                boolean noTool) {
    }

    /** 自评失败时的兜底：中性置信度、无缺口、无计划。 */
    public static MetaAssessment failed() {
        return new MetaAssessment("EXECUTE", 0.5, "PARTIAL", List.of(), List.of(),
                List.of(), "NONE", "");
    }

    /** 模型返回载荷；字段名与提示词约定一致。 */
    public record Payload(String mode, Double confidence, String evidenceSufficiency,
                          List<String> claimEvidenceIds, List<String> blockingGaps,
                          List<ItemPayload> planItems, String budgetRequest,
                          String publicSummary) {
    }

    /** 计划项载荷。 */
    public record ItemPayload(Integer no, String title, String acceptance, String actionId,
                              Boolean noTool) {
    }

    /** 载荷转领域对象，空值全部兜底。 */
    static MetaAssessment from(Payload payload) {
        if (payload == null) {
            return failed();
        }
        double confidence = payload.confidence() == null ? 0.5 : payload.confidence();
        return new MetaAssessment(
                text(payload.mode(), "EXECUTE"),
                clamp(confidence),
                text(payload.evidenceSufficiency(), "PARTIAL"),
                payload.claimEvidenceIds() == null ? List.of() : List.copyOf(payload.claimEvidenceIds()),
                payload.blockingGaps() == null ? List.of() : List.copyOf(payload.blockingGaps()),
                drafts(payload.planItems()),
                text(payload.budgetRequest(), "NONE"),
                text(payload.publicSummary(), ""));
    }

    /** 计划项载荷转草案，剔除非法项。 */
    private static List<PlanItemDraft> drafts(List<ItemPayload> items) {
        if (items == null || items.isEmpty()) {
            return List.of();
        }
        return items.stream()
                .filter(item -> item != null && item.title() != null && !item.title().isBlank())
                .map(item -> new PlanItemDraft(
                        item.no() == null ? 0 : item.no(),
                        item.title().trim(),
                        text(item.acceptance(), ""),
                        text(item.actionId(), ""),
                        Boolean.TRUE.equals(item.noTool())))
                .toList();
    }

    /** 计划项视图，便于落库。 */
    public List<Map<String, Object>> planItemView() {
        return planItems.stream()
                .map(item -> Map.<String, Object>of(
                        "no", item.no(),
                        "title", item.title(),
                        "acceptance", item.acceptance(),
                        "actionId", item.actionId(),
                        "noTool", item.noTool()))
                .toList();
    }

    /** 文本兜底。 */
    private static String text(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    /** 置信度截断。 */
    private static double clamp(double value) {
        return Math.max(0, Math.min(1, value));
    }
}
