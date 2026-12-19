package com.mychat.apps.roleplay.creation.workspace;

import com.mychat.apps.roleplay.entity.dto.RoleplayKnowledgeBindingRequest;
import com.mychat.apps.roleplay.knowledge.RoleplayKnowledgeBindingService;
import com.mychat.config.IngestProperties;
import com.mychat.service.knowledge.DocumentIngestService;
import com.mychat.service.knowledge.api.DocumentView;
import com.mychat.service.knowledge.api.KnowledgeBaseView;
import com.mychat.service.knowledge.api.KnowledgeFacade;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 自动知识库：单库多 arc 文档、复用、旧按篇章库迁移清理、arcScoped 绑定与预算跳过。 */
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

    @BeforeEach
    void setUp() {
        textService = mock(RoleplayWorkspaceTextService.class);
        knowledgeFacade = mock(KnowledgeFacade.class);
        documentIngestService = mock(DocumentIngestService.class);
        bindingService = mock(RoleplayKnowledgeBindingService.class);
        IngestProperties ingestProperties = new IngestProperties();
        ingestProperties.setRoot(tempDir.toString());
        properties = new RoleplayWorkspaceProperties();
        properties.setMaxFiles(100);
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
        when(knowledgeFacade.listKnowledgeBases()).thenReturn(List.of());
        when(knowledgeFacade.listDocuments(anyString())).thenReturn(List.of());
        when(knowledgeFacade.createKnowledgeBase(anyString(), anyString())).thenAnswer(invocation -> {
            KnowledgeBaseView view = new KnowledgeBaseView();
            view.setId("kb_single");
            view.setName(invocation.getArgument(0));
            view.setDescription(invocation.getArgument(1));
            return view;
        });
        when(documentIngestService.acceptLocalFilesWithArcs(anyString(), anyList())).thenReturn(List.of());
        when(bindingService.listCharacter(anyString())).thenReturn(List.of());
        when(bindingService.replaceCharacter(anyString(), any())).thenReturn(List.of());
    }

    @Test
    void shouldCreateOneKbWithArcDocumentsAndArcScopedBinding() {
        RoleplayWorkspaceAutoKbService.Outcome outcome = service.bind("rpw_1", manifest, payload, "char_1");

        assertThat(outcome.warnings()).isEmpty();
        verify(knowledgeFacade).createKnowledgeBase(eq("corpus · 角色知识库"), anyString());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<DocumentIngestService.LocalDocumentFile>> docsCaptor =
                ArgumentCaptor.forClass(List.class);
        verify(documentIngestService).acceptLocalFilesWithArcs(eq("kb_single"), docsCaptor.capture());
        assertThat(docsCaptor.getValue()).hasSize(2)
                .extracting(DocumentIngestService.LocalDocumentFile::arc)
                .containsExactly("chapter010", "chapter020");
        assertThat(docsCaptor.getValue()).extracting(d -> d.path().getFileName().toString())
                .containsExactly("arc-chapter010.md", "arc-chapter020.md");
        ArgumentCaptor<RoleplayKnowledgeBindingRequest> bindingCaptor =
                ArgumentCaptor.forClass(RoleplayKnowledgeBindingRequest.class);
        verify(bindingService).replaceCharacter(eq("char_1"), bindingCaptor.capture());
        assertThat(bindingCaptor.getValue().items()).hasSize(1);
        var item = bindingCaptor.getValue().items().get(0);
        assertThat(item.kbId()).isEqualTo("kb_single");
        assertThat(item.arc()).isEqualTo("ALL");
        assertThat(item.arcScoped()).isTrue();
        assertThat(tempDir.resolve("roleplay-workspace").resolve("rpw_1")).doesNotExist();
    }

    @Test
    void shouldReuseExistingSingleKbAndSkipIngestWhenDocsExist() {
        KnowledgeBaseView existing = new KnowledgeBaseView();
        existing.setId("kb_existing");
        existing.setName("corpus · 角色知识库");
        existing.setDescription(RoleplayWorkspaceAutoKbService.AUTO_KB_DESC_PREFIX + "E:/corpus｜ch｜false");
        when(knowledgeFacade.listKnowledgeBases()).thenReturn(List.of(existing));
        DocumentView doc = new DocumentView();
        doc.setId("doc1");
        when(knowledgeFacade.listDocuments("kb_existing")).thenReturn(List.of(doc));

        RoleplayWorkspaceAutoKbService.Outcome outcome = service.bind("rpw_1", manifest, payload, "char_1");

        verify(knowledgeFacade, never()).createKnowledgeBase(anyString(), anyString());
        verify(documentIngestService, never()).acceptLocalFilesWithArcs(anyString(), anyList());
        assertThat(outcome.warnings()).anyMatch(w -> w.contains("复用已有知识库"));
        verify(bindingService).replaceCharacter(eq("char_1"), any());
    }

    @Test
    void shouldMigrateBindingsAndDeleteOldPerArcAutoKbs() {
        KnowledgeBaseView old1 = new KnowledgeBaseView();
        old1.setId("kb_old1");
        old1.setName("corpus · chapter010");
        old1.setDescription(RoleplayWorkspaceAutoKbService.OLD_AUTO_KB_DESC_PREFIX + "chapter010");
        KnowledgeBaseView old2 = new KnowledgeBaseView();
        old2.setId("kb_old2");
        old2.setName("corpus · chapter020");
        old2.setDescription(RoleplayWorkspaceAutoKbService.OLD_AUTO_KB_DESC_PREFIX + "chapter020");
        when(knowledgeFacade.listKnowledgeBases()).thenReturn(List.of(old1, old2));

        RoleplayWorkspaceAutoKbService.Outcome outcome = service.bind("rpw_1", manifest, payload, "char_1");

        verify(bindingService).migrateBindingsFromKbs(eq(List.of("kb_old1", "kb_old2")), eq("kb_single"));
        verify(knowledgeFacade).deleteKnowledgeBase("kb_old1");
        verify(knowledgeFacade).deleteKnowledgeBase("kb_old2");
        verify(knowledgeFacade).createKnowledgeBase(eq("corpus · 角色知识库"), anyString());
        verify(documentIngestService).acceptLocalFilesWithArcs(eq("kb_single"), anyList());
        assertThat(outcome.warnings()).isEmpty();
    }

    @Test
    void shouldSkipAutoKbWhenTextExceedsBudget() {
        properties.setAutoKbMaxTotalChars(10);

        RoleplayWorkspaceAutoKbService.Outcome outcome = service.bind("rpw_1", manifest, payload, "char_1");

        assertThat(outcome.bindings()).isEmpty();
        assertThat(outcome.warnings()).anyMatch(w -> w.contains("自动知识库已跳过"));
        verify(knowledgeFacade, never()).createKnowledgeBase(anyString(), anyString());
        verify(documentIngestService, never()).acceptLocalFilesWithArcs(anyString(), anyList());
    }

    @Test
    void shouldDeleteLegacyAutoKbsFromOtherSourcesWithoutMigratingThem() {
        KnowledgeBaseView other = new KnowledgeBaseView();
        other.setId("kb_other");
        other.setName("other-book · chapter010");
        other.setDescription(RoleplayWorkspaceAutoKbService.OLD_AUTO_KB_DESC_PREFIX + "chapter010");
        when(knowledgeFacade.listKnowledgeBases()).thenReturn(List.of(other));

        service.bind("rpw_1", manifest, payload, "char_1");

        verify(bindingService, never()).migrateBindingsFromKbs(anyList(), anyString());
        verify(knowledgeFacade).deleteKnowledgeBase("kb_other");
        verify(knowledgeFacade).createKnowledgeBase(eq("corpus · 角色知识库"), anyString());
    }
}
