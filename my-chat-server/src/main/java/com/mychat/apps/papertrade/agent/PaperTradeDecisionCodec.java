package com.mychat.apps.papertrade.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.apps.papertrade.trader.entity.po.PaperAiDecision;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** 交易员决策的唯一编解码入口：非空批次 / 显式空批次 / DB 行 / 无法判定四态。 */
@Component
public class PaperTradeDecisionCodec {

    private final ObjectMapper objectMapper;

    /** 注入 JSON 编解码器。 */
    public PaperTradeDecisionCodec(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /** 从模型/工具文本解析；显式空数组合法，无法判定返回 null。 */
    public Batch parseRaw(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        String text = PartialJsonSalvage.unwrapNestedJson(raw);
        try {
            JsonNode root = objectMapper.readTree(text);
            if (root.isObject() && root.has("decisions")) {
                return fromNode(root);
            }
            if (root.isArray()) {
                return fromNode(objectMapper.createObjectNode().set("decisions", root));
            }
        } catch (Exception ignored) {
            // 继续尝试截断抢救与显式空数组
        }
        if (text.matches("(?s).*\"decisions\"\\s*:\\s*\\[\\s*\\].*")) {
            return empty();
        }
        TradeDecisionBatch salvaged = PartialJsonSalvage.salvageDecisions(text, objectMapper);
        return salvaged == null ? null : fromBatch(salvaged);
    }

    /** 已经反序列化的批次转为 canonical JSON。 */
    public Batch fromBatch(TradeDecisionBatch batch) {
        if (batch == null) {
            return null;
        }
        try {
            return new Batch(objectMapper.writeValueAsString(batch), batch.decisions().size());
        } catch (Exception exception) {
            return null;
        }
    }

    /** 用本轮已落库的 AI 决策还原 canonical 批次；空行返回 null。 */
    public Batch fromRows(List<PaperAiDecision> rows) {
        if (rows == null || rows.isEmpty()) {
            return null;
        }
        List<TradeDecisionBatch.TradeDecisionProposal> proposals = new ArrayList<>();
        for (PaperAiDecision row : rows) {
            proposals.add(new TradeDecisionBatch.TradeDecisionProposal(
                    row.getAction(),
                    row.getSymbol(),
                    row.getName(),
                    row.getQty(),
                    null,
                    row.getRefPrice(),
                    row.getTakeProfitPct(),
                    row.getStopLossPct(),
                    row.getMaxHoldDays(),
                    row.getCooldownDays(),
                    decimal(row.getConfidence()),
                    row.getRationale(),
                    readRiskFlags(row.getRisksJson()),
                    Boolean.TRUE.equals(row.getNeedsHumanReview()),
                    List.of()));
        }
        return fromBatch(new TradeDecisionBatch(proposals));
    }

    /** 合法空批次。 */
    public Batch empty() {
        return new Batch("{\"decisions\":[]}", 0);
    }

    /** 从 JSON 节点解析批次；空数组也会得到 count=0。 */
    private Batch fromNode(JsonNode root) {
        try {
            return fromBatch(objectMapper.treeToValue(root, TradeDecisionBatch.class));
        } catch (Exception exception) {
            return null;
        }
    }

    /** 风险标签 JSON 读不成时当空列表。 */
    private List<String> readRiskFlags(String json) {
        if (!StringUtils.hasText(json)) {
            return List.of();
        }
        try {
            List<String> values = objectMapper.readValue(json, new com.fasterxml.jackson.core.type.TypeReference<List<String>>() {
            });
            return values == null ? List.of() : List.copyOf(values);
        } catch (Exception exception) {
            return List.of();
        }
    }

    /** 置信度缺省为 0。 */
    private static double decimal(BigDecimal value) {
        return value == null ? 0d : value.doubleValue();
    }

    /** canonical 批次与决策数。 */
    public record Batch(String json, int decisionCount) {
    }
}
