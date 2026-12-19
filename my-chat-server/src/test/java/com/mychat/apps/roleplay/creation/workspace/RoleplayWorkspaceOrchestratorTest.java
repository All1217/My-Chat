package com.mychat.apps.roleplay.creation.workspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.apps.roleplay.character.RoleplayCardValidator;
import com.mychat.apps.roleplay.entity.dto.RoleplayCardRequest;
import com.mychat.apps.roleplay.entity.po.RoleplayWorkspaceImport;
import com.mychat.apps.roleplay.entity.po.RoleplayWorkspaceNode;
import com.mychat.apps.roleplay.mapper.RoleplayWorkspaceImportMapper;
import com.mychat.apps.roleplay.safety.RoleplayCardGuard;
import com.mychat.apps.roleplay.safety.RoleplayGuardRules;
import com.mychat.job.AsyncJobService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 固定 Workflow 编排：Map→Reduce→校验写结果；全部失败时落 FAILED。 */
class RoleplayWorkspaceOrchestratorTest {

    private RoleplayWorkspaceImportMapper importMapper;
    private RoleplayWorkspaceNodeService nodeService;
    private RoleplayWorkspaceTextService textService;
    private RoleplayWorkspaceMapService mapService;
    private RoleplayWorkspaceSynthesizeService synthesizeService;
    private RoleplayWorkspaceOrchestrator orchestrator;
    private AsyncJobService asyncJobService;
    private RoleplayWorkspaceImport row;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() throws Exception {
        objectMapper = new ObjectMapper();
        importMapper = mock(RoleplayWorkspaceImportMapper.class);
        nodeService = mock(RoleplayWorkspaceNodeService.class);
        textService = mock(RoleplayWorkspaceTextService.class);
        mapService = mock(RoleplayWorkspaceMapService.class);
        synthesizeService = mock(RoleplayWorkspaceSynthesizeService.class);
        asyncJobService = mock(AsyncJobService.class);
        RoleplayWorkspaceProperties properties = new RoleplayWorkspaceProperties();
        properties.setReviewEnabled(false);
        properties.setMaxRetries(0);
        properties.setMapConcurrency(2);
        properties.setCallTimeoutSeconds(5);
        properties.setJobTimeoutSeconds(30);
        properties.setReduceMaxChars(20000);
        properties.setMaxLorebookEntries(10);
        properties.setChunkChars(1000);
        properties.setLorebookBatchArcs(1);
        RoleplayGuardRules rules = new RoleplayGuardRules();
        RoleplayWorkspaceValidateService validateService = new RoleplayWorkspaceValidateService(
                new RoleplayCardValidator(), new RoleplayCardGuard(rules), rules, properties);
        RoleplayWorkspaceAggregator aggregator = new RoleplayWorkspaceAggregator(objectMapper);
        orchestrator = new RoleplayWorkspaceOrchestrator(
                importMapper, nodeService, textService, mapService, synthesizeService,
                validateService, aggregator, properties, objectMapper, asyncJobService);

        RoleplayWorkspaceManifest manifest = manifest();
        RoleplayWorkspaceConfig config = new RoleplayWorkspaceConfig(
                "E:/corpus", "ch", false, null, null, "quick", true, true);
        row = new RoleplayWorkspaceImport();
        row.setId("rpw_1");
        row.setStatus("PENDING");
        row.setSourcePath("E:/corpus");
        row.setJobId("job_1");
        row.setConfigJson(objectMapper.writeValueAsString(config));
        row.setManifestJson(objectMapper.writeValueAsString(manifest));
        when(importMapper.selectById("rpw_1")).thenReturn(row);
        when(nodeService.find(anyString(), anyString())).thenReturn(null);
        when(nodeService.reusable(any(), anyString(), anyString())).thenReturn(false);
        when(nodeService.start(anyString(), anyString(), anyString(), anyString(), anyInt()))
                .thenAnswer(invocation -> {
                    RoleplayWorkspaceNode node = new RoleplayWorkspaceNode();
                    node.setId("node");
                    node.setImportId(invocation.getArgument(0));
                    node.setNodeKey(invocation.getArgument(1));
                    return node;
                });
        RoleplayWorkspaceTextService.ParsedContent content =
                new RoleplayWorkspaceTextService.ParsedContent(
                        List.of(new RoleplayWorkspaceTextService.ParsedChapter("chapter010", "第一章", 1,
                                        "chapter010", false, "菜月昴的徽章被偷了，赃物库在贫民窟。",
                                        List.of("ch/chapter010/00.md"), 20),
                                new RoleplayWorkspaceTextService.ParsedChapter("chapter020", "第二章", 2,
                                        "chapter020", false, "雷姆和拉姆是宅邸的女仆。",
                                        List.of("ch/chapter020/00.md"), 13)),
                        "", 33, List.of());
        RoleplayWorkspaceTextService.Chunk c1 = new RoleplayWorkspaceTextService.Chunk(
                "chapter010", "chapter010", "第一章", 1, 1, 0, 0, 20, "菜月昴的徽章被偷了，赃物库在贫民窟。");
        RoleplayWorkspaceTextService.Chunk c2 = new RoleplayWorkspaceTextService.Chunk(
                "chapter020", "chapter020", "第二章", 2, 2, 0, 0, 13, "雷姆和拉姆是宅邸的女仆。");
        RoleplayWorkspaceTextService.SamplingResult sampling =
                new RoleplayWorkspaceTextService.SamplingResult("auto", "quick", 33, 33, 2,
                        List.of(c1, c2), 600_000, List.of());
        when(textService.parse(any())).thenReturn(content);
        when(textService.sample(any(), any(), anyString())).thenReturn(sampling);
        when(mapService.summarize(any())).thenAnswer(invocation -> {
            RoleplayWorkspaceTextService.Chunk chunk = invocation.getArgument(0);
            if ("chapter010".equals(chunk.chapterId())) {
                return new RoleplayWorkspaceMapPayload("第一章摘要",
                        List.of(new RoleplayWorkspaceMapPayload.MapCharacter("菜月昴", List.of("昴"),
                                List.of("逞强"), "刚穿越", true),
                                new RoleplayWorkspaceMapPayload.MapCharacter("菲鲁特", List.of(),
                                        List.of("盗贼"), "", true)),
                        List.of(new RoleplayWorkspaceMapPayload.MapEvent("徽章被偷",
                                List.of("菜月昴", "菲鲁特"), "徽章被菲鲁特偷走", true)),
                        List.of(), List.of(), List.of(), List.of());
            }
            return new RoleplayWorkspaceMapPayload("第二章摘要",
                    List.of(new RoleplayWorkspaceMapPayload.MapCharacter("菜月昴", List.of(),
                                    List.of("逞强"), "认识宅邸", false),
                            new RoleplayWorkspaceMapPayload.MapCharacter("雷姆", List.of(),
                                    List.of("女仆"), "", true)),
                    List.of(), List.of(), List.of(), List.of(), List.of());
        });
        RoleplayCardRequest card = new RoleplayCardRequest("菜月昴", "穿越者", "普通高中生穿越到异世界。",
                "逞强但善良", "贫民窟寻找徽章", "（菜月昴跑过街角，四处张望。）“徽章呢？”",
                "{{user}}: 你是谁？\n{{char}}: 我叫菜月昴。", "", List.of("异世界"), null, null);
        when(synthesizeService.generateCard(anyString(), anyString(), any()))
                .thenReturn(new RoleplayWorkspaceSynthesisPayload.CardResult(card, List.of()));
        when(synthesizeService.generateOverview(anyString(), any(), anyString()))
                .thenReturn(new RoleplayWorkspaceSynthesisPayload.OverviewResult(
                        List.of(new RoleplayWorkspaceSynthesisPayload.ArcSummary("chapter010", "第一章摘要",
                                        "初始", List.of("不知道雷姆")),
                                new RoleplayWorkspaceSynthesisPayload.ArcSummary("chapter020", "第二章摘要",
                                        "认识宅邸", List.of("知道雷姆"))),
                        List.of(new RoleplayWorkspacePayload.LorebookEntry(
                                List.of("徽章"), "徽章是王都篇的关键物品。", 100, "AFTER_ROLE",
                                true, "ALL", List.of("chapter010#0")))));
        when(synthesizeService.generateLorebookBatch(anyString(), any(), anyString()))
                .thenReturn(new RoleplayWorkspaceSynthesisPayload.LorebookBatchResult(
                        List.of(new RoleplayWorkspacePayload.LorebookEntry(
                                List.of("雷姆"), "宅邸的女仆。", 100, "AFTER_ROLE",
                                true, "chapter020", List.of("chapter020#0")))));
    }

    private RoleplayWorkspaceManifest manifest() {
        return new RoleplayWorkspaceManifest(
                "E:/corpus", "ch", "zh", false, 2, 100, 33,
                List.of(
                        new RoleplayWorkspaceManifest.ManifestChapter("chapter010", "第一章", 1, false, 20,
                                List.of("ch/chapter010/00.md")),
                        new RoleplayWorkspaceManifest.ManifestChapter("chapter020", "第二章", 2, false, 13,
                                List.of("ch/chapter020/00.md"))),
                List.of(
                        new RoleplayWorkspaceManifest.ManifestArc("chapter010", "第一章", 1,
                                List.of("chapter010"), 20),
                        new RoleplayWorkspaceManifest.ManifestArc("chapter020", "第二章", 2,
                                List.of("chapter020"), 13)),
                List.of(), List.of(), List.of());
    }

    @Test
    void shouldRunMapReduceValidateAndStoreResult() {
        orchestrator.run("rpw_1");

        assertThat(row.getStatus()).isEqualTo("SUCCEEDED");
        assertThat(row.getErrorMessage()).isNull();
        assertThat(row.getResultJson()).contains("菜月昴").contains("chapter010");
        verify(mapService, times(2)).summarize(any());
        verify(synthesizeService, times(1)).generateCard(anyString(), anyString(), any());
        verify(synthesizeService, times(1)).generateOverview(anyString(), any(), anyString());
        verify(synthesizeService, times(2)).generateLorebookBatch(anyString(), any(), anyString());
        verify(synthesizeService, never()).review(any(), anyString());
        verify(asyncJobService, org.mockito.Mockito.atLeastOnce())
                .updateProgress(anyString(), any(), anyString(), any());
        ArgumentCaptor<RoleplayWorkspaceImport> captor = ArgumentCaptor.forClass(RoleplayWorkspaceImport.class);
        verify(importMapper, org.mockito.Mockito.atLeastOnce()).updateById(captor.capture());
        assertThat(captor.getValue().getResultJson()).isNotBlank();
    }

    @Test
    void shouldFailJobWhenAllMapCallsFail() {
        doThrow(new IllegalStateException("模型超时")).when(mapService).summarize(any());

        orchestrator.run("rpw_1");

        assertThat(row.getStatus()).isEqualTo("FAILED");
        assertThat(row.getErrorMessage()).contains("局部抽取全部失败");
        assertThat(row.getResultJson()).isNull();
    }
}
