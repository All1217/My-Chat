package com.mychat.apps.roleplay.evaluation;

import com.mychat.apps.roleplay.entity.vo.RoleplayMessageVO;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 证据必须能在对应消息里逐字找到。 */
class RoleplayEvidenceVerifierTest {

    private final RoleplayEvidenceVerifier verifier = new RoleplayEvidenceVerifier();

    /** 原句命中则 verified=true。 */
    @Test
    void shouldVerifyExactQuote() {
        RoleplayEvaluationPayload payload = payload("（她抬头看了你一眼）你来了。");
        Map<String, RoleplayEvidenceVerifier.DimensionCheck> result = verifier.verify(payload, transcript());

        assertThat(result.get("persona_consistency").verified()).isTrue();
    }

    /** 编造的原句不能通过。 */
    @Test
    void shouldRejectFabricatedQuote() {
        RoleplayEvaluationPayload payload = payload("这句话根本没有出现过。");
        Map<String, RoleplayEvidenceVerifier.DimensionCheck> result = verifier.verify(payload, transcript());

        assertThat(result.get("persona_consistency").verified()).isFalse();
    }

    /** chunk 存在但原句未命中：knowledgeVerified=true，但接地维不得通过。 */
    @Test
    void shouldRejectKnowledgeChunkWithFabricatedQuote() {
        RoleplayEvaluationPayload payload = new RoleplayEvaluationPayload(
                List.of(new RoleplayEvaluationPayload.Dimension(
                        "knowledge_grounding", 3, "基本接地",
                        List.of(new RoleplayEvaluationPayload.Evidence(
                                0, "ASSISTANT", "月刃是沈照的银剑。", "chunk-1", "同学设定集")))),
                "总评", List.of(), 0.7, List.of());
        Map<String, RoleplayEvidenceVerifier.DimensionCheck> result = verifier.verify(
                payload, transcript(), Map.of("chunk-1", "同学设定集"));

        RoleplayEvidenceVerifier.EvidenceCheck evidence =
                result.get("knowledge_grounding").evidence().get(0);
        assertThat(evidence.knowledgeVerified()).isTrue();
        assertThat(evidence.verified()).isFalse();
        assertThat(result.get("knowledge_grounding").verified()).isFalse();
    }

    /** 一条有效 chunk 证据不能掩盖另一条带 chunkId 的编造原句。 */
    @Test
    void shouldRejectWhenAnyChunkEvidenceQuoteIsFabricated() {
        RoleplayEvaluationPayload payload = new RoleplayEvaluationPayload(
                List.of(new RoleplayEvaluationPayload.Dimension(
                        "knowledge_grounding", 3, "基本接地",
                        List.of(new RoleplayEvaluationPayload.Evidence(
                                        0, "ASSISTANT", "（她抬头看了你一眼）你来了。", "chunk-1", "同学设定集"),
                                new RoleplayEvaluationPayload.Evidence(
                                        0, "ASSISTANT", "月刃是沈照的银剑。", "chunk-1", "同学设定集")))),
                "总评", List.of(), 0.7, List.of());
        Map<String, RoleplayEvidenceVerifier.DimensionCheck> result = verifier.verify(
                payload, transcript(), Map.of("chunk-1", "同学设定集"));

        assertThat(result.get("knowledge_grounding").verified()).isFalse();
    }

    /** chunkId 出现在本会话检索/世界书引用中且原句命中：接地维通过。 */
    @Test
    void shouldVerifyKnowledgeChunkRef() {
        RoleplayEvaluationPayload payload = knowledgePayload("chunk-1", null);
        Map<String, RoleplayEvidenceVerifier.DimensionCheck> result = verifier.verify(
                payload, transcript(), Map.of("chunk-1", "同学设定集"));

        RoleplayEvidenceVerifier.EvidenceCheck evidence =
                result.get("knowledge_grounding").evidence().get(0);
        assertThat(evidence.knowledgeVerified()).isTrue();
        assertThat(evidence.filename()).isEqualTo("同学设定集");
        assertThat(evidence.verified()).isTrue();
        assertThat(result.get("knowledge_grounding").verified()).isTrue();
    }

    /** 评估器给引文补了包裹引号「」/句号，内容仍连续命中原文：应通过，避免严格口径误伤。 */
    @Test
    void shouldIgnoreWrappingQuoteMarksWhenVerifying() {
        List<RoleplayMessageVO> lines = List.of(
                new RoleplayMessageVO(0, "ASSISTANT",
                        "「就是那个待在禁书库里的怪脾气小姑娘啦。一身哥特萝莉风的小洋装。」"));
        RoleplayEvaluationPayload payload = new RoleplayEvaluationPayload(
                List.of(new RoleplayEvaluationPayload.Dimension(
                        "knowledge_grounding", 4, "设定准确",
                        List.of(new RoleplayEvaluationPayload.Evidence(
                                0, "ASSISTANT", "「就是那个待在禁书库里的怪脾气小姑娘啦。」",
                                "lore:l1", "世界书（碧翠丝）")))),
                "总评", List.of(), 0.8, List.of());
        Map<String, RoleplayEvidenceVerifier.DimensionCheck> result = verifier.verify(
                payload, lines, Map.of("lore:l1", "世界书（碧翠丝）"));

        RoleplayEvidenceVerifier.EvidenceCheck evidence =
                result.get("knowledge_grounding").evidence().get(0);
        assertThat(evidence.verified()).isTrue();
        assertThat(evidence.knowledgeVerified()).isTrue();
        assertThat(result.get("knowledge_grounding").verified()).isTrue();
    }

    /** 编造的 chunkId 标记 knowledgeVerified=false。 */
    @Test
    void shouldRejectUnknownKnowledgeChunkRef() {
        RoleplayEvaluationPayload payload = knowledgePayload("chunk-fake", "伪造设定集");
        Map<String, RoleplayEvidenceVerifier.DimensionCheck> result = verifier.verify(
                payload, transcript(), Map.of("chunk-1", "同学设定集"));

        RoleplayEvidenceVerifier.EvidenceCheck evidence =
                result.get("knowledge_grounding").evidence().get(0);
        assertThat(evidence.knowledgeVerified()).isFalse();
        assertThat(evidence.filename()).isEqualTo("伪造设定集");
    }

    /** 未引用设定（chunkId 为空）时 knowledgeVerified 为空。 */
    @Test
    void shouldLeaveKnowledgeVerifiedNullWhenNoChunkRef() {
        RoleplayEvaluationPayload payload = knowledgePayload(null, null);
        Map<String, RoleplayEvidenceVerifier.DimensionCheck> result = verifier.verify(
                payload, transcript(), Map.of("chunk-1", "同学设定集"));

        RoleplayEvidenceVerifier.EvidenceCheck evidence =
                result.get("knowledge_grounding").evidence().get(0);
        assertThat(evidence.knowledgeVerified()).isNull();
    }

    /** 构造一条评估载荷。 */
    private RoleplayEvaluationPayload payload(String quote) {
        return new RoleplayEvaluationPayload(
                List.of(new RoleplayEvaluationPayload.Dimension(
                        "persona_consistency", 4, "保持角色",
                        List.of(new RoleplayEvaluationPayload.Evidence(0, "ASSISTANT", quote)))),
                "总评", List.of(), 0.8, List.of());
    }

    /** 构造知识接地载荷；chunkId 可空。 */
    private RoleplayEvaluationPayload knowledgePayload(String chunkId, String filename) {
        return new RoleplayEvaluationPayload(
                List.of(new RoleplayEvaluationPayload.Dimension(
                        "knowledge_grounding", 3, "基本接地",
                        List.of(new RoleplayEvaluationPayload.Evidence(
                                0, "ASSISTANT", "（她抬头看了你一眼）你来了。", chunkId, filename)))),
                "总评", List.of(), 0.7, List.of());
    }

    /** 两条消息的 transcript。 */
    private List<RoleplayMessageVO> transcript() {
        return List.of(
                new RoleplayMessageVO(0, "ASSISTANT", "（她抬头看了你一眼）你来了。"),
                new RoleplayMessageVO(1, "USER", "嗯，今天有点晚。"));
    }
}
