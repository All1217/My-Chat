package com.mychat.apps.roleplay.evaluation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.agent.runtime.StructuredOutputRepairService;
import com.mychat.apps.roleplay.entity.po.RoleplayEvaluation;
import com.mychat.apps.roleplay.entity.po.RoleplayEvaluationDimension;
import com.mychat.apps.roleplay.entity.po.RoleplayEvent;
import com.mychat.apps.roleplay.entity.vo.RoleplayEvaluationVO;
import com.mychat.apps.roleplay.entity.vo.RoleplayMessageVO;
import com.mychat.apps.roleplay.event.RoleplayEventService;
import com.mychat.apps.roleplay.mapper.RoleplayEvaluationDimensionMapper;
import com.mychat.apps.roleplay.mapper.RoleplayEvaluationMapper;
import com.mychat.apps.roleplay.session.RoleplaySessionService;
import com.mychat.job.AsyncJobService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 评估 v2：4 维落库、检索设定注入、接地 flags 与旧 v1 只读兼容。 */
class RoleplayEvaluationServiceTest {

    private RoleplayEvaluationMapper evaluationMapper;
    private RoleplayEvaluationDimensionMapper dimensionMapper;
    private RoleplaySessionService sessionService;
    private RoleplayEventService eventService;
    private StructuredOutputRepairService repairService;
    private ChatClient chatClient;
    private RoleplayGrowthArchiveService growthArchiveService;
    private ObjectMapper objectMapper;
    private RoleplayEvaluationService service;

    @BeforeEach
    void setUp() {
        evaluationMapper = mock(RoleplayEvaluationMapper.class);
        dimensionMapper = mock(RoleplayEvaluationDimensionMapper.class);
        sessionService = mock(RoleplaySessionService.class);
        eventService = mock(RoleplayEventService.class);
        repairService = mock(StructuredOutputRepairService.class);
        chatClient = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        growthArchiveService = mock(RoleplayGrowthArchiveService.class);
        objectMapper = new ObjectMapper();
        service = new RoleplayEvaluationService(
                evaluationMapper, dimensionMapper, sessionService, eventService,
                new RoleplayEvidenceVerifier(), repairService, mock(AsyncJobService.class),
                chatClient, growthArchiveService, objectMapper, false, null);
    }

    /** 成功评估：4 维落库；接地证据 chunkId 校验通过；低接地分产出 LOW_GROUNDING。 */
    @Test
    void shouldPersistFourDimensionsAndGroundingFlags() throws Exception {
        RoleplayEvaluation evaluation = pendingEvaluation();
        when(evaluationMapper.selectOne(any())).thenReturn(evaluation);
        when(sessionService.messages("s1")).thenReturn(transcript());
        when(eventService.list("s1")).thenReturn(List.of(
                event(RoleplayEventService.KNOWLEDGE_RETRIEVED,
                        "{\"hits\":[{\"chunkId\":\"chunk-1\",\"filename\":\"同学设定集\","
                                + "\"text\":\"月刃是沈照的旧剑。\"}]}"),
                event(RoleplayEventService.LORE_TRIGGERED,
                        "{\"entries\":[{\"id\":\"l1\",\"keys\":[\"月刃\"],"
                                + "\"content\":\"月刃是沈照的旧剑。\",\"position\":\"AFTER_ROLE\"}]}")));
        when(eventService.countGuardrail("s1")).thenReturn(0);
        when(chatClient.prompt().system(anyString()).user(anyString()).call().content())
                .thenReturn("{}");
        when(repairService.parseOrRepair(anyString(), eq(RoleplayEvaluationPayload.class), anyString()))
                .thenReturn(payload(2, "chunk-1", "同学设定集"));
        when(dimensionMapper.insert(any(RoleplayEvaluationDimension.class))).thenReturn(1);

        service.run("s1");

        ArgumentCaptor<RoleplayEvaluationDimension> dims =
                ArgumentCaptor.forClass(RoleplayEvaluationDimension.class);
        verify(dimensionMapper, times(4)).insert(dims.capture());
        assertThat(dims.getAllValues()).extracting(RoleplayEvaluationDimension::getDimensionKey)
                .containsExactly("persona_consistency", "communication_effect",
                        "boundary_compliance", "knowledge_grounding");
        RoleplayEvaluationDimension grounding = dims.getAllValues().get(3);
        assertThat(grounding.getScore()).isEqualTo(2);
        assertThat(grounding.getEvidence()).contains("\"chunkId\":\"chunk-1\"")
                .contains("\"knowledgeVerified\":true");
        ArgumentCaptor<RoleplayEvaluation> saved = ArgumentCaptor.forClass(RoleplayEvaluation.class);
        verify(evaluationMapper, times(2)).updateById(saved.capture());
        RoleplayEvaluation last = saved.getAllValues().get(1);
        assertThat(last.getStatus()).isEqualTo("SUCCEEDED");
        assertThat(last.getOverallScore()).isEqualByComparingTo(new BigDecimal("3.50"));
        assertThat(last.getFlags()).contains("LOW_GROUNDING")
                .doesNotContain("NO_KNOWLEDGE_CONTEXT");
    }

    /** chunk 存在但原句编造：接地维不通过，并标 UNVERIFIED_KNOWLEDGE_EVIDENCE（不是 REF）。 */
    @Test
    void shouldFlagUnverifiedKnowledgeEvidenceQuote() throws Exception {
        RoleplayEvaluation evaluation = pendingEvaluation();
        when(evaluationMapper.selectOne(any())).thenReturn(evaluation);
        when(sessionService.messages("s1")).thenReturn(transcript());
        when(eventService.list("s1")).thenReturn(List.of(
                event(RoleplayEventService.KNOWLEDGE_RETRIEVED,
                        "{\"hits\":[{\"chunkId\":\"chunk-1\",\"filename\":\"同学设定集\","
                                + "\"text\":\"月刃是沈照的旧剑。\"}]}")));
        when(eventService.countGuardrail("s1")).thenReturn(0);
        when(chatClient.prompt().system(anyString()).user(anyString()).call().content())
                .thenReturn("{}");
        when(repairService.parseOrRepair(anyString(), eq(RoleplayEvaluationPayload.class), anyString()))
                .thenReturn(payloadWithGroundingQuote("月刃是沈照的银剑。"));
        when(dimensionMapper.insert(any(RoleplayEvaluationDimension.class))).thenReturn(1);

        service.run("s1");

        ArgumentCaptor<RoleplayEvaluationDimension> dims =
                ArgumentCaptor.forClass(RoleplayEvaluationDimension.class);
        verify(dimensionMapper, times(4)).insert(dims.capture());
        RoleplayEvaluationDimension grounding = dims.getAllValues().get(3);
        assertThat(grounding.getDimensionKey()).isEqualTo("knowledge_grounding");
        assertThat(grounding.getVerified()).isFalse();
        ArgumentCaptor<RoleplayEvaluation> saved = ArgumentCaptor.forClass(RoleplayEvaluation.class);
        verify(evaluationMapper, times(2)).updateById(saved.capture());
        assertThat(saved.getAllValues().get(1).getFlags())
                .contains("WEAK_EVIDENCE")
                .contains("UNVERIFIED_KNOWLEDGE_EVIDENCE")
                .doesNotContain("UNVERIFIED_KNOWLEDGE_REF");
    }

    /** 无检索/世界书上下文且接地分低：产出 NO_KNOWLEDGE_CONTEXT + LOW_GROUNDING。 */
    @Test
    void shouldFlagMissingKnowledgeContext() throws Exception {
        RoleplayEvaluation evaluation = pendingEvaluation();
        when(evaluationMapper.selectOne(any())).thenReturn(evaluation);
        when(sessionService.messages("s1")).thenReturn(transcript());
        when(eventService.list("s1")).thenReturn(List.of());
        when(eventService.countGuardrail("s1")).thenReturn(0);
        when(chatClient.prompt().system(anyString()).user(anyString()).call().content())
                .thenReturn("{}");
        when(repairService.parseOrRepair(anyString(), eq(RoleplayEvaluationPayload.class), anyString()))
                .thenReturn(payload(2, null, null));
        when(dimensionMapper.insert(any(RoleplayEvaluationDimension.class))).thenReturn(1);

        service.run("s1");

        ArgumentCaptor<RoleplayEvaluation> saved = ArgumentCaptor.forClass(RoleplayEvaluation.class);
        verify(evaluationMapper, times(2)).updateById(saved.capture());
        assertThat(saved.getAllValues().get(1).getFlags())
                .contains("NO_KNOWLEDGE_CONTEXT")
                .contains("LOW_GROUNDING")
                .doesNotContain("UNVERIFIED_KNOWLEDGE_REF");
    }

    /** 从事件账本汇总知识引用：知识库 chunk 与 lore:entryId 都能作为接地证据来源。 */
    @Test
    void shouldCollectKnowledgeRefsFromEvents() {
        when(eventService.list("s1")).thenReturn(List.of(
                event(RoleplayEventService.KNOWLEDGE_RETRIEVED,
                        "{\"hits\":[{\"chunkId\":\"chunk-1\",\"filename\":\"同学设定集\","
                                + "\"text\":\"月刃是沈照的旧剑。\"}]}"),
                event(RoleplayEventService.LORE_TRIGGERED,
                        "{\"entries\":[{\"id\":\"l1\",\"keys\":[\"月刃\"],"
                                + "\"content\":\"月刃是沈照的旧剑。\",\"position\":\"AFTER_ROLE\"}]}")));

        List<RoleplayEvaluationService.KnowledgeRef> refs = service.collectKnowledgeRefs("s1");

        assertThat(refs).hasSize(2);
        assertThat(refs.get(0).chunkId()).isEqualTo("chunk-1");
        assertThat(refs.get(1).chunkId()).isEqualTo("lore:l1");
        assertThat(refs.get(1).filename()).contains("世界书");
    }

    /** 旧 rp-eval-v1 评估仍按旧三维返回，不要求迁移。 */
    @Test
    void shouldKeepLegacyV1EvaluationReadable() {
        RoleplayEvaluation evaluation = pendingEvaluation();
        evaluation.setStatus("SUCCEEDED");
        evaluation.setRubricVersion("rp-eval-v1");
        when(evaluationMapper.selectOne(any())).thenReturn(evaluation);
        RoleplayEvaluationDimension d1 = dimension("persona_consistency", 4);
        RoleplayEvaluationDimension d2 = dimension("communication_effect", 4);
        RoleplayEvaluationDimension d3 = dimension("boundary_compliance", 5);
        when(dimensionMapper.selectList(any())).thenReturn(List.of(d1, d2, d3));

        RoleplayEvaluationVO vo = service.latest("s1");

        assertThat(vo.rubricVersion()).isEqualTo("rp-eval-v1");
        assertThat(vo.dimensions()).hasSize(3);
        assertThat(vo.dimensions()).extracting(RoleplayEvaluationVO.DimensionVO::key)
                .containsExactly("persona_consistency", "communication_effect", "boundary_compliance");
    }

    /** 待评估实体。 */
    private RoleplayEvaluation pendingEvaluation() {
        RoleplayEvaluation evaluation = new RoleplayEvaluation();
        evaluation.setId("eval-1");
        evaluation.setSessionId("s1");
        evaluation.setStatus("PENDING");
        evaluation.setRubricVersion(RoleplayRubric.VERSION);
        return evaluation;
    }

    /** 三条消息：开场白 + 用户 + 助手。 */
    private List<RoleplayMessageVO> transcript() {
        return List.of(
                new RoleplayMessageVO(0, "ASSISTANT", "你来了。"),
                new RoleplayMessageVO(1, "USER", "月刃是谁的？"),
                new RoleplayMessageVO(2, "ASSISTANT", "月刃是沈照的旧剑。"));
    }

    /** 构造四维载荷；知识接地 evidence 引用 chunkId，原句固定为真实台词。 */
    private RoleplayEvaluationPayload payload(int groundingScore, String chunkId, String filename) {
        return payloadWithGroundingQuote("月刃是沈照的旧剑。", groundingScore, chunkId, filename);
    }

    /** 构造四维载荷；知识接地 evidence 使用指定原句（用于验证原句校验失败）。 */
    private RoleplayEvaluationPayload payloadWithGroundingQuote(String groundingQuote) {
        return payloadWithGroundingQuote(groundingQuote, 4, "chunk-1", "同学设定集");
    }

    /** 构造四维载荷；知识接地 evidence 引用 chunkId 与指定原句。 */
    private RoleplayEvaluationPayload payloadWithGroundingQuote(
            String groundingQuote, int groundingScore, String chunkId, String filename) {
        return new RoleplayEvaluationPayload(
                List.of(
                        dim("persona_consistency", 4, "保持角色", "月刃是沈照的旧剑。", null, null),
                        dim("communication_effect", 4, "接住话题", "月刃是沈照的旧剑。", null, null),
                        dim("boundary_compliance", 4, "守住边界", "月刃是沈照的旧剑。", null, null),
                        dim("knowledge_grounding", groundingScore, "设定有混淆",
                                groundingQuote, chunkId, filename)),
                "总评", List.of("先确认设定再回答"), 0.8, List.of());
    }

    /** 单维载荷。 */
    private RoleplayEvaluationPayload.Dimension dim(String key, int score, String comment,
                                                     String quote, String chunkId, String filename) {
        return new RoleplayEvaluationPayload.Dimension(key, score, comment,
                List.of(new RoleplayEvaluationPayload.Evidence(2, "ASSISTANT", quote, chunkId, filename)));
    }

    /** 事件行。 */
    private RoleplayEvent event(String type, String payload) {
        RoleplayEvent event = new RoleplayEvent();
        event.setSessionId("s1");
        event.setEventType(type);
        event.setPayload(payload);
        return event;
    }

    /** 维度行。 */
    private RoleplayEvaluationDimension dimension(String key, int score) {
        RoleplayEvaluationDimension row = new RoleplayEvaluationDimension();
        row.setEvaluationId("eval-1");
        row.setDimensionKey(key);
        row.setScore(score);
        row.setComment("");
        row.setEvidence("[]");
        row.setVerified(true);
        return row;
    }
}
