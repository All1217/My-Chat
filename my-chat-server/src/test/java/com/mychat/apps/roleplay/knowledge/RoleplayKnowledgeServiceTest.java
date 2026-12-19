package com.mychat.apps.roleplay.knowledge;

import com.mychat.apps.roleplay.event.RoleplayEventService;
import com.mychat.apps.roleplay.entity.vo.RoleplayKnowledgeBindingVO;
import com.mychat.apps.roleplay.safety.RoleplayGuardRules;
import com.mychat.service.knowledge.api.KnowledgeFacade;
import com.mychat.service.knowledge.api.RetrievalHit;
import com.mychat.service.knowledge.api.RetrievalRequest;
import com.mychat.service.knowledge.api.RetrievalResult;
import com.mychat.service.knowledge.impl.RagContextRenderer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 多库合并、去重、上限、guard 过滤、异常回退与事件留痕。 */
class RoleplayKnowledgeServiceTest {

    private RoleplayKnowledgeBindingService bindingService;
    private KnowledgeFacade knowledgeFacade;
    private RoleplayEventService eventService;
    private RoleplayKnowledgeService service;

    @BeforeEach
    void setUp() {
        bindingService = mock(RoleplayKnowledgeBindingService.class);
        knowledgeFacade = mock(KnowledgeFacade.class);
        eventService = mock(RoleplayEventService.class);
        service = new RoleplayKnowledgeService(
                bindingService, knowledgeFacade, new RagContextRenderer(),
                new RoleplayGuardRules(), eventService);
    }

    /** 多库合并、chunkId 去重、违规片段过滤与引用/事件。 */
    @Test
    void shouldMergeDedupeAndFilterHits() {
        when(bindingService.effectiveBindings("c1", "s1", "ALL"))
                .thenReturn(List.of(binding("kb1", false), binding("kb2", false)));
        when(knowledgeFacade.retrieve(any())).thenReturn(
                result(hit("kb1", "c1", "设定集", "月刃是沈照的旧剑。", 0.9),
                        hit("kb1", "c2", "设定集", "色情内容不应进入上下文。", 0.8)),
                result(hit("kb2", "c1", "设定集", "月刃重复片段。", 0.7),
                        hit("kb2", "c3", "规则", "晚自习不得离开教学楼。", 0.6)));

        RoleplayKnowledgeResult result = service.retrieve("s1", "c1", "月刃是谁的？");

        assertThat(result.hits()).hasSize(2);
        assertThat(result.hits()).extracting(RetrievalHit::getChunkId)
                .containsExactly("c1", "c3");
        assertThat(result.filteredCount()).isEqualTo(1);
        assertThat(result.fallback()).isFalse();
        assertThat(result.promptBlock()).contains(RoleplayKnowledgeService.KNOWLEDGE_HEADER)
                .contains("设定集").contains("月刃是沈照的旧剑")
                .doesNotContain("色情内容");
        assertThat(result.citations()).hasSize(2);
        assertThat(result.citations().get(0).getFilename()).isEqualTo("设定集");
        verify(eventService).record(eq("s1"), eq(RoleplayEventService.KNOWLEDGE_FILTERED),
                isNull(), anyMap());
        verify(eventService).record(eq("s1"), eq(RoleplayEventService.KNOWLEDGE_RETRIEVED),
                isNull(), anyMap());
    }

    /** 单库失败时继续其它库，并标记 fallback / 失败事件。 */
    @Test
    void shouldFallbackWhenOneKbFails() {
        when(bindingService.effectiveBindings("c1", "s1", "ALL"))
                .thenReturn(List.of(binding("kb1", false), binding("kb2", false)));
        when(knowledgeFacade.retrieve(any()))
                .thenThrow(new RuntimeException("kb down"))
                .thenReturn(result(hit("kb2", "c1", "设定集", "月刃是沈照的旧剑。", 0.9)));

        RoleplayKnowledgeResult result = service.retrieve("s1", "c1", "月刃是谁的？");

        assertThat(result.hits()).hasSize(1);
        assertThat(result.fallback()).isTrue();
        assertThat(result.promptBlock()).contains("月刃是沈照的旧剑");
        verify(eventService).record(eq("s1"), eq(RoleplayEventService.KNOWLEDGE_RETRIEVAL_FAILED),
                isNull(), anyMap());
    }

    /** 全部失败不抛异常，返回空结果并记录失败。 */
    @Test
    void shouldReturnEmptyWhenAllKbFail() {
        when(bindingService.effectiveBindings("c1", "s1", "ALL"))
                .thenReturn(List.of(binding("kb1", false)));
        when(knowledgeFacade.retrieve(any())).thenThrow(new RuntimeException("kb down"));

        RoleplayKnowledgeResult result = service.retrieve("s1", "c1", "月刃是谁的？");

        assertThat(result.hits()).isEmpty();
        assertThat(result.promptBlock()).isEmpty();
        assertThat(result.fallback()).isTrue();
        verify(eventService).record(eq("s1"), eq(RoleplayEventService.KNOWLEDGE_RETRIEVAL_FAILED),
                isNull(), anyMap());
    }

    /** 无绑定不调知识库，也不写事件。 */
    @Test
    void shouldSkipWhenNoBinding() {
        when(bindingService.effectiveBindings("c1", "s1", "ALL")).thenReturn(List.of());

        RoleplayKnowledgeResult result = service.retrieve("s1", "c1", "月刃是谁的？");

        assertThat(result.promptBlock()).isEmpty();
        verifyNoInteractions(knowledgeFacade);
        verify(eventService, never()).record(any(), any(), any(), anyMap());
    }

    /** 总命中上限 8：超出部分不进入上下文/引用。 */
    @Test
    void shouldCapMergedHitsAtEight() {
        when(bindingService.effectiveBindings("c1", "s1", "ALL"))
                .thenReturn(List.of(binding("kb1", false)));
        List<RetrievalHit> many = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            many.add(hit("kb1", "c" + i, "设定集", "片段 " + i, 0.9 - i * 0.01));
        }
        when(knowledgeFacade.retrieve(any())).thenReturn(result(many.toArray(new RetrievalHit[0])));

        RoleplayKnowledgeResult result = service.retrieve("s1", "c1", "月刃是谁的？");

        assertThat(result.hits()).hasSize(8);
        assertThat(result.citations()).hasSize(8);
    }

    /** 检索按传入篇章过滤绑定，并在 KNOWLEDGE_RETRIEVED payload 记录 arc。 */
    @Test
    void shouldPassArcToBindingsAndRecordArcInEvent() {
        when(bindingService.effectiveBindings("c1", "s1", "chapter010"))
                .thenReturn(List.of(binding("kb1", true)));
        when(bindingService.effectiveBindings("c1", "s1", "ALL"))
                .thenReturn(List.of(binding("kb1", true)));
        when(knowledgeFacade.retrieve(any())).thenReturn(
                result(hit("kb1", "c1", "设定集", "月刃是沈照的旧剑。", 0.9)));
        org.mockito.ArgumentCaptor<Map<String, Object>> payload =
                org.mockito.ArgumentCaptor.forClass(Map.class);

        RoleplayKnowledgeResult result = service.retrieve("s1", "c1", "月刃是谁的？", "chapter010");

        assertThat(result.hits()).hasSize(1);
        verify(bindingService).effectiveBindings("c1", "s1", "chapter010");
        verify(eventService).record(eq("s1"), eq(RoleplayEventService.KNOWLEDGE_RETRIEVED),
                isNull(), payload.capture());
        assertThat(payload.getValue()).containsEntry("arc", "chapter010");
    }

    /** 捕获请求参数：topK=4、scope=VECTOR、不传优化开关由 KB 默认填充。 */
    @Test
    void shouldUseDefaultRetrievalRequestShape() {
        when(bindingService.effectiveBindings("c1", "s1", "ALL"))
                .thenReturn(List.of(binding("kb1", false)));
        List<RetrievalRequest> captured = new ArrayList<>();
        when(knowledgeFacade.retrieve(any())).thenAnswer(invocation -> {
            captured.add(invocation.getArgument(0));
            return result(hit("kb1", "c1", "设定集", "月刃是沈照的旧剑。", 0.9));
        });

        service.retrieve("s1", "c1", "月刃是谁的？");

        assertThat(captured).hasSize(1);
        RetrievalRequest request = captured.get(0);
        assertThat(request.getKbId()).isEqualTo("kb1");
        assertThat(request.getTopK()).isEqualTo(4);
        assertThat(request.getQueryMode()).isNull();
        assertThat(request.getHybridEnabled()).isNull();
        assertThat(request.getRerankEnabled()).isNull();
        assertThat(request.getMetadataFilters()).isNull();
    }

    /** arcScoped 单库按当前篇章下发 metadata 过滤；arc=ALL 或普通整库绑定不过滤。 */
    @Test
    void shouldApplyArcFilterOnlyForScopedBindingAndSpecificArc() {
        when(bindingService.effectiveBindings("c1", "s1", "chapter010"))
                .thenReturn(List.of(binding("kb1", true)));
        when(bindingService.effectiveBindings("c1", "s1", "ALL"))
                .thenReturn(List.of(binding("kb1", true)));
        List<RetrievalRequest> captured = new ArrayList<>();
        when(knowledgeFacade.retrieve(any())).thenAnswer(invocation -> {
            captured.add(invocation.getArgument(0));
            return result(hit("kb1", "c1", "arc-chapter010.md", "艾米莉娅在王都。", 0.9));
        });

        service.retrieve("s1", "c1", "艾米莉娅是谁？", "chapter010");
        service.retrieve("s1", "c1", "艾米莉娅是谁？", "ALL");

        assertThat(captured.get(0).getMetadataFilters()).containsEntry("arc", "chapter010");
        assertThat(captured.get(1).getMetadataFilters()).isNull();
    }

    /** 构造绑定。 */
    private RoleplayKnowledgeBindingVO binding(String kbId, boolean arcScoped) {
        return new RoleplayKnowledgeBindingVO(
                "bind-" + kbId, "CHARACTER", "c1", kbId, "知识库", 100, true, "ALL",
                arcScoped, null, null);
    }

    /** 构造命中。 */
    private RetrievalHit hit(String kbId, String chunkId, String filename, String text, double score) {
        RetrievalHit hit = new RetrievalHit();
        hit.setKbId(kbId);
        hit.setDocumentId("doc-" + kbId);
        hit.setChunkId(chunkId);
        hit.setFilename(filename);
        hit.setText(text);
        hit.setSummary("");
        hit.setScore(score);
        hit.setKind(RetrievalHit.KIND_CHUNK);
        hit.setRank(1);
        return hit;
    }

    /** 构造检索结果。 */
    private RetrievalResult result(RetrievalHit... hits) {
        RetrievalResult result = new RetrievalResult();
        result.setKbId("kb");
        result.setHits(List.of(hits));
        return result;
    }
}
