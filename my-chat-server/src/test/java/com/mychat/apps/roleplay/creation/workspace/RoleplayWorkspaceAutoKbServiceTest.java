package com.mychat.apps.roleplay.creation.workspace;

import com.mychat.apps.roleplay.entity.dto.RoleplayKnowledgeBindingRequest;
import com.mychat.apps.roleplay.knowledge.RoleplayKnowledgeBindingService;
import com.mychat.config.IngestProperties;
import com.mychat.service.knowledge.DocumentIngestService;
import com.mychat.service.knowledge.api.KnowledgeFacade;
import com.mychat.service.knowledge.api.KnowledgeBaseView;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 自动知识库：按 arc 建库/派生文档/本地入库/绑定；单 arc 失败只记 warnings。 */
class RoleplayWorkspaceAutoKbServiceTest {

    @TempDir
    Path tempDir;

    private RoleplayWorkspaceTextService textService;
    private KnowledgeFacade knowledgeFacade;
    private DocumentIngestService documentIngestService;
    private RoleplayKnowledgeBindingService bindingService;
    private RoleplayWorkspaceAutoKbService service;
    private RoleplayWorkspaceProperties properties;
    private RoleplayWorkspaceManifest manifest;
    private RoleplayWorkspacePayload payload;
    private AtomicInteger kbSeq = new AtomicInteger();

    @BeforeEach
    void setUp() throws Exception {
        textService = mock(RoleplayWorkspaceTextService.class);
        knowledgeFacade = mock(KnowledgeFacade.class);
        documentIngestService = mock(DocumentIngestService.class);
        bindingService = mock(RoleplayKnowledgeBindingService.class);
        IngestProperties ingestProperties = new IngestProperties();
        ingestProperties.setRoot(tempDir.toString());
        properties = new RoleplayWorkspaceProperties();
        service = new RoleplayWorkspaceAutoKbService(textService, properties, ingestProperties,
                knowledgeFacade, documentIngestService, bindingService);
        manifest = new RoleplayWorkspaceManifest(
                "E:/corpus", "ch", "zh", false, 2, 100, 40,
                List.of(
                        new RoleplayWorkspaceManifest.ManifestChapter("chapter010", "第一章", 1, false, 20,
                                List.of("ch/chapter010/00.md")),
                        new RoleplayWorkspaceManifest.ManifestChapter("chapter020", "第二章", 2, false, 20,
                                List.of("ch/chapter020/00.md"))),
                List.of(
                        new RoleplayWorkspaceManifest.ManifestArc("chapter010", "第一章", 1,
                                List.of("chapter010"), 20),
                        new RoleplayWorkspaceManifest.ManifestArc("chapter020", "第二章", 2,
                                List.of("chapter020"), 20)),
                List.of(), List.of(), List.of());
        payload = new RoleplayWorkspacePayload(
                null, List.of(),
                List.of(new RoleplayWorkspacePayload.ArcView("chapter010", "第一章", 1,
                                List.of("chapter010"), "", "", List.of(), 20),
                        new RoleplayWorkspacePayload.ArcView("chapter020", "第二章", 2,
                                List.of("chapter020"), "", "", List.of(), 20)),
                "chapter010", "菜月昴", List.of(), null, null);
        RoleplayWorkspaceTextService.ParsedContent content = new RoleplayWorkspaceTextService.ParsedContent(
                List.of(), "", 40, List.of());
        when(textService.parse(any())).thenReturn(content);
        when(textService.arcText(any(), any(), anyString())).thenAnswer(invocation ->
                "arc content " + invocation.getArgument(2));
        when(knowledgeFacade.createKnowledgeBase(anyString(), anyString())).thenAnswer(invocation -> {
            KnowledgeBaseView view = new KnowledgeBaseView();
            view.setId("kb_" + kbSeq.incrementAndGet());
            view.setName(invocation.getArgument(0));
            return view;
        });
        when(documentIngestService.acceptLocalFiles(anyString(), anyList())).thenReturn(List.of());
        when(bindingService.replaceCharacter(anyString(), any())).thenReturn(List.of());
    }

    @Test
    void shouldCreateKbPerArcBindAndCleanupTempDocs() {
        RoleplayWorkspaceAutoKbService.Outcome outcome = service.bind("rpw_1", manifest, payload, "char_1");

        assertThat(outcome.warnings()).isEmpty();
        verify(knowledgeFacade, times(2)).createKnowledgeBase(anyString(), anyString());
        verify(documentIngestService, times(2)).acceptLocalFiles(anyString(), anyList());
        ArgumentCaptor<RoleplayKnowledgeBindingRequest> captor =
                ArgumentCaptor.forClass(RoleplayKnowledgeBindingRequest.class);
        verify(bindingService).replaceCharacter(anyString(), captor.capture());
        assertThat(captor.getValue().items()).extracting(RoleplayKnowledgeBindingRequest.BindingItem::arc)
                .containsExactly("chapter010", "chapter020");
        assertThat(captor.getValue().items()).extracting(RoleplayKnowledgeBindingRequest.BindingItem::kbId)
                .containsExactly("kb_1", "kb_2");
        assertThat(tempDir.resolve("roleplay-workspace").resolve("rpw_1")).doesNotExist();
    }

    @Test
    void shouldContinueOtherArcsWhenOneKbFails() {
        when(documentIngestService.acceptLocalFiles(anyString(), anyList()))
                .thenThrow(new IllegalStateException("单文件不能超过上限"))
                .thenReturn(List.of());

        RoleplayWorkspaceAutoKbService.Outcome outcome = service.bind("rpw_1", manifest, payload, "char_1");

        assertThat(outcome.warnings()).anyMatch(w -> w.contains("chapter010"))
                .anyMatch(w -> w.contains("自动建库失败"));
        ArgumentCaptor<RoleplayKnowledgeBindingRequest> captor =
                ArgumentCaptor.forClass(RoleplayKnowledgeBindingRequest.class);
        verify(bindingService).replaceCharacter(anyString(), captor.capture());
        assertThat(captor.getValue().items()).hasSize(1);
        assertThat(captor.getValue().items().get(0).arc()).isEqualTo("chapter020");
    }

    @Test
    void shouldSkipAutoKbWhenTextExceedsBudget() {
        properties.setAutoKbMaxTotalChars(10);

        RoleplayWorkspaceAutoKbService.Outcome outcome = service.bind("rpw_1", manifest, payload, "char_1");

        assertThat(outcome.bindings()).isEmpty();
        assertThat(outcome.warnings()).anyMatch(w -> w.contains("自动知识库已跳过"));
        verify(knowledgeFacade, org.mockito.Mockito.never()).createKnowledgeBase(anyString(), anyString());
        verify(documentIngestService, org.mockito.Mockito.never()).acceptLocalFiles(anyString(), anyList());
    }
}
