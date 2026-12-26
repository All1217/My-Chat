package com.mychat.apps.papertrade.research;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.apps.papertrade.agent.ResearchCardBatch;
import com.mychat.apps.papertrade.agent.ResearchCardBatch.ResearchCardDecision;
import com.mychat.apps.papertrade.research.entity.po.PaperResearchNote;
import com.mychat.apps.papertrade.research.mapper.PaperResearchNoteMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;

/** 从已落库的 paper_research_note 重建本轮规范 ResearchCardBatch。 */
@Component
public class PaperResearchBatchReader {

    private static final Logger log = LoggerFactory.getLogger(PaperResearchBatchReader.class);
    private static final int STORY_MAX = 80;

    private final PaperResearchNoteMapper noteMapper;
    private final ObjectMapper objectMapper;

    /** 注入研究卡片 Mapper 与 JSON 解析器。 */
    public PaperResearchBatchReader(PaperResearchNoteMapper noteMapper, ObjectMapper objectMapper) {
        this.noteMapper = noteMapper;
        this.objectMapper = objectMapper;
    }

    /** 按研究 runId 读取本轮落库卡片；没有落库卡片时返回空批次。 */
    public ResearchCardBatch readByRunId(String runId) {
        if (!StringUtils.hasText(runId)) {
            return new ResearchCardBatch(List.of());
        }
        List<PaperResearchNote> notes;
        try {
            notes = noteMapper.selectList(new LambdaQueryWrapper<PaperResearchNote>()
                    .eq(PaperResearchNote::getRunId, runId.trim())
                    .orderByAsc(PaperResearchNote::getSymbol));
        } catch (Exception exception) {
            log.warn("读取已落库研究卡片失败 runId={}: {}", runId, exception.getMessage());
            return new ResearchCardBatch(List.of());
        }
        if (notes == null || notes.isEmpty()) {
            return new ResearchCardBatch(List.of());
        }
        List<ResearchCardDecision> cards = new ArrayList<>();
        for (PaperResearchNote note : notes) {
            if (note == null || !StringUtils.hasText(note.getSymbol())) {
                continue;
            }
            cards.add(toDecision(note));
        }
        return new ResearchCardBatch(cards);
    }

    /** 返回规范 ResearchCardBatch JSON；没有可恢复卡片时返回 null。 */
    public String canonicalJson(String runId) {
        ResearchCardBatch batch = readByRunId(runId);
        if (batch.cards().isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(batch);
        } catch (Exception exception) {
            log.warn("序列化已落库研究卡片失败 runId={}: {}", runId, exception.getMessage());
            return null;
        }
    }

    /** 单条落库记录转输出契约卡片；脆弱字段做防御性降级，避免恢复流程再次失败。 */
    private ResearchCardDecision toDecision(PaperResearchNote note) {
        return new ResearchCardDecision(
                note.getSymbol().trim(),
                note.getName() == null ? "" : note.getName(),
                Boolean.TRUE.equals(note.getKept()),
                clip(note.getStory(), STORY_MAX),
                toTextList(note.getRisks()),
                note.getRejectReason(),
                note.getFitScore() == null ? 0d : note.getFitScore().doubleValue(),
                note.getEvidenceScore() == null ? 0d : note.getEvidenceScore().doubleValue(),
                parseStringArray(note.getSignalTags()),
                evidenceRefs(note.getSourcesJson()),
                note.getValueTier());
    }

    /** 库内 risks 为拼接字符串；非空按单项字符串数组恢复。 */
    private static List<String> toTextList(String text) {
        return StringUtils.hasText(text) ? List.of(text) : List.of();
    }

    /** 库内 signalTags 通常是 JSON 字符串数组；非法时退化为单项字符串，保证契约数组类型。 */
    private List<String> parseStringArray(String text) {
        if (!StringUtils.hasText(text)) {
            return List.of();
        }
        try {
            JsonNode root = objectMapper.readTree(text);
            if (root != null && root.isArray()) {
                List<String> out = new ArrayList<>();
                for (JsonNode item : root) {
                    if (item != null && item.isTextual() && StringUtils.hasText(item.asText())) {
                        out.add(item.asText());
                    }
                }
                return out;
            }
        } catch (Exception ignored) {
            // 非法 JSON 退化为空/单值，不让恢复批次因标签格式失败
        }
        return List.of(text);
    }

    /** 从落库来源 JSON 提取标题/URL 作为 evidenceRefs 字符串数组。 */
    private List<String> evidenceRefs(String sourcesJson) {
        if (!StringUtils.hasText(sourcesJson)) {
            return List.of();
        }
        try {
            JsonNode root = objectMapper.readTree(sourcesJson);
            if (root == null || !root.isArray()) {
                return List.of();
            }
            List<String> out = new ArrayList<>();
            for (JsonNode item : root) {
                if (item == null) {
                    continue;
                }
                String title = item.path("title").asText("");
                String url = item.path("url").asText("");
                String ref = StringUtils.hasText(title) ? title : url;
                if (StringUtils.hasText(ref) && !out.contains(ref)) {
                    out.add(ref);
                }
            }
            return out;
        } catch (Exception exception) {
            log.debug("解析研究卡片来源失败，evidenceRefs 留空: {}", exception.getMessage());
            return List.of();
        }
    }

    /** 与输出契约一致的 story 长度裁剪。 */
    private static String clip(String text, int max) {
        if (text == null) {
            return null;
        }
        return text.length() <= max ? text : text.substring(0, max);
    }
}
