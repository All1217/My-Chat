package com.mychat.apps.roleplay.evaluation;

import com.mychat.apps.roleplay.entity.vo.RoleplayMessageVO;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 评估证据逐字校验：quote 必须命中原文；知识接地证据还校验 chunkId 是否来自本会话检索/世界书。 */
@Component
public class RoleplayEvidenceVerifier {

    /** 知识接地维度 key。 */
    private static final String KNOWLEDGE_GROUNDING = "knowledge_grounding";

    /** 兼容旧三维校验：不提供会话设定引用，chunkId 非空会被标为未校验。 */
    public Map<String, DimensionCheck> verify(RoleplayEvaluationPayload payload,
                                              List<RoleplayMessageVO> transcript) {
        return verify(payload, transcript, Map.of());
    }

    /** 校验全部维度；sessionHits 为 chunkId/lore:entryId → 来源文件名。 */
    public Map<String, DimensionCheck> verify(RoleplayEvaluationPayload payload,
                                              List<RoleplayMessageVO> transcript,
                                              Map<String, String> sessionHits) {
        Map<String, DimensionCheck> result = new LinkedHashMap<>();
        if (payload == null || payload.dimensions() == null) {
            return result;
        }
        Map<String, String> safeHits = sessionHits == null ? Map.of() : sessionHits;
        for (RoleplayEvaluationPayload.Dimension dimension : payload.dimensions()) {
            if (dimension == null || !StringUtils.hasText(dimension.key())) {
                continue;
            }
            List<EvidenceCheck> checks = new ArrayList<>();
            if (dimension.evidence() != null) {
                for (RoleplayEvaluationPayload.Evidence evidence : dimension.evidence()) {
                    checks.add(check(evidence, transcript, safeHits));
                }
            }
            boolean verified = checks.stream().anyMatch(EvidenceCheck::verified);
            // 知识接地更严格：带 chunkId 的引用必须原句命中且 chunk 来自本会话；
            // 任一 chunk 引用无效时，其它有效证据不能掩盖该维度通过。
            if (KNOWLEDGE_GROUNDING.equals(dimension.key())) {
                boolean invalidChunkClaim = checks.stream().anyMatch(item -> item.chunkId() != null
                        && (!item.verified() || !Boolean.TRUE.equals(item.knowledgeVerified())));
                boolean validKnowledgeEvidence = checks.stream().anyMatch(item -> item.verified()
                        && (item.chunkId() == null || Boolean.TRUE.equals(item.knowledgeVerified())));
                verified = validKnowledgeEvidence && !invalidChunkClaim;
            }
            result.put(dimension.key(), new DimensionCheck(verified, checks));
        }
        return result;
    }

    /** 单条证据：原句校验 + 设定引用校验；找不到 index 时全量搜索原句。 */
    private EvidenceCheck check(RoleplayEvaluationPayload.Evidence evidence,
                                List<RoleplayMessageVO> transcript,
                                Map<String, String> sessionHits) {
        if (evidence == null) {
            return new EvidenceCheck(-1, "", "", false, null, null, null);
        }
        String quote = evidence.quote();
        int index = evidence.messageIndex() == null ? -1 : evidence.messageIndex();
        int resolvedIndex = -1;
        String resolvedRole = evidence.role() == null ? "" : evidence.role();
        boolean quoteVerified = false;
        if (StringUtils.hasText(quote)) {
            String normalizedQuote = normalize(quote);
            if (index >= 0 && index < transcript.size()) {
                RoleplayMessageVO message = transcript.get(index);
                boolean roleOk = !StringUtils.hasText(evidence.role())
                        || evidence.role().equalsIgnoreCase(message.role());
                if (roleOk && normalize(message.text()).contains(normalizedQuote)) {
                    quoteVerified = true;
                    resolvedIndex = index;
                    resolvedRole = message.role();
                }
            }
            if (!quoteVerified) {
                for (RoleplayMessageVO message : transcript) {
                    if (normalize(message.text()).contains(normalizedQuote)) {
                        quoteVerified = true;
                        resolvedIndex = message.index();
                        resolvedRole = message.role();
                        break;
                    }
                }
            }
        }

        // 知识引用：chunkId 为空表示未引用设定；非空时必须在会话检索/世界书命中里出现
        String chunkId = StringUtils.hasText(evidence.chunkId()) ? evidence.chunkId().trim() : null;
        String filename = StringUtils.hasText(evidence.filename()) ? evidence.filename().trim() : null;
        Boolean knowledgeVerified = null;
        if (chunkId != null) {
            if (sessionHits.containsKey(chunkId)) {
                knowledgeVerified = true;
                if (filename == null) {
                    filename = sessionHits.get(chunkId);
                }
            } else {
                knowledgeVerified = false;
            }
        }
        return new EvidenceCheck(resolvedIndex, resolvedRole, quote == null ? "" : quote,
                quoteVerified, chunkId, filename, knowledgeVerified);
    }

    /**
     * 去空白、常见标点与引号包裹（含「」『』），降低模型改写/补引号造成的假阴性；
     * 仍要求内容连续出现在原消息中，编造原句无法通过。
     */
    private String normalize(String value) {
        return value == null ? "" : value.replaceAll("[\\s，。！？、；：“”‘’\"'（）()\\[\\]【】「」『』…—\\-]", "")
                .toLowerCase(Locale.ROOT);
    }

    /** 单维证据校验结果。 */
    public record DimensionCheck(boolean verified, List<EvidenceCheck> evidence) {
    }

    /** 单条证据校验结果；knowledgeVerified 为空表示未引用设定。 */
    public record EvidenceCheck(int messageIndex, String role, String quote, boolean verified,
                                String chunkId, String filename, Boolean knowledgeVerified) {
    }
}
