package com.mychat.apps.roleplay.creation.workspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.apps.roleplay.entity.dto.RoleplayCardRequest;
import com.mychat.apps.roleplay.entity.po.RoleplayWorkspaceImport;
import com.mychat.apps.roleplay.knowledge.RoleplayKnowledgeBindingService;
import com.mychat.apps.roleplay.mapper.RoleplayWorkspaceImportMapper;
import com.mychat.entity.po.AsyncJob;
import com.mychat.job.AsyncJobService;
import com.mychat.vo.AsyncJobVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 导入生命周期：启动/异步、失败收敛、重试、保存与自动知识库降级。 */
class RoleplayWorkspaceImportServiceTest {

    private RoleplayWorkspaceImportMapper importMapper;
    private RoleplayWorkspaceScanService scanService;
    private RoleplayWorkspaceOrchestrator orchestrator;
    private RoleplayWorkspaceSaveTxService saveTxService;
    private RoleplayWorkspaceAutoKbService autoKbService;
    private RoleplayKnowledgeBindingService bindingService;
    private AsyncJobService asyncJobService;
    private RoleplayWorkspaceProperties properties;
    private RoleplayWorkspaceImportService service;
    private ObjectMapper objectMapper;
    private RoleplayWorkspaceImport row;
    private final RoleplayWorkspaceManifest manifest = new RoleplayWorkspaceManifest(
            "E:/corpus", "ch", "zh", false, 1, 10, 10,
            List.of(new RoleplayWorkspaceManifest.ManifestChapter("chapter010", "第一章", 1, false, 10,
                    List.of("ch/chapter010/00.md"))),
            List.of(new RoleplayWorkspaceManifest.ManifestArc("chapter010", "第一章", 1,
                    List.of("chapter010"), 10)),
            List.of(), List.of(), List.of());

    @BeforeEach
    void setUp() throws Exception {
        objectMapper = new ObjectMapper();
        importMapper = mock(RoleplayWorkspaceImportMapper.class);
        scanService = mock(RoleplayWorkspaceScanService.class);
        orchestrator = mock(RoleplayWorkspaceOrchestrator.class);
        saveTxService = mock(RoleplayWorkspaceSaveTxService.class);
        autoKbService = mock(RoleplayWorkspaceAutoKbService.class);
        bindingService = mock(RoleplayKnowledgeBindingService.class);
        asyncJobService = mock(AsyncJobService.class);
        properties = new RoleplayWorkspaceProperties();
        properties.setInline(false);
        properties.setAutoKb(true);
        service = new RoleplayWorkspaceImportService(importMapper, scanService, orchestrator,
                saveTxService, autoKbService, bindingService, asyncJobService, properties, objectMapper);
        row = new RoleplayWorkspaceImport();
        row.setId("rpw_1");
        row.setStatus("SUCCEEDED");
        row.setSourcePath("E:/corpus");
        row.setManifestJson(objectMapper.writeValueAsString(manifest));
        row.setConfigJson(objectMapper.writeValueAsString(new RoleplayWorkspaceConfig(
                "E:/corpus", "ch", false, null, null, "auto", true, true)));
        RowHolder holder = new RowHolder(row);
        when(importMapper.selectById(anyString())).thenAnswer(inv -> holder.row);
        org.mockito.Mockito.doAnswer(inv -> {
            RoleplayWorkspaceImport inserted = inv.getArgument(0);
            holder.row = inserted;
            return 1;
        }).when(importMapper).insert(any(RoleplayWorkspaceImport.class));
        when(scanService.buildManifest(anyString(), any(), org.mockito.ArgumentMatchers.anyBoolean()))
                .thenReturn(manifest);
        when(autoKbService.bind(anyString(), any(), any(), anyString()))
                .thenReturn(new RoleplayWorkspaceAutoKbService.Outcome(List.of(), List.of()));
    }

    private RoleplayWorkspacePayload payload() {
        RoleplayCardRequest card = new RoleplayCardRequest("菜月昴", "", "普通高中生穿越到异世界。",
                "", "贫民窟", "（菜月昴跑过街角。）“徽章呢？”", "", "", List.of(), null, null);
        return new RoleplayWorkspacePayload(card, List.of(),
                List.of(new RoleplayWorkspacePayload.ArcView("chapter010", "第一章", 1,
                        List.of("chapter010"), "", "", List.of(), 10)),
                "chapter010", "菜月昴", List.of(), null, null);
    }

    private static final class RowHolder {
        private RoleplayWorkspaceImport row;

        private RowHolder(RoleplayWorkspaceImport row) {
            this.row = row;
        }
    }

    @Test
    void shouldStartAsyncJobAndReturnPending() throws Exception {
        AsyncJobVO job = new AsyncJobVO();
        job.setId("job_1");
        when(asyncJobService.submit(anyString(), anyString(), anyString(), anyString())).thenReturn(job);

        RoleplayWorkspaceImportVO vo = service.start(new RoleplayWorkspaceStartRequest(
                "E:/corpus", null, false, null, null, "auto", true, true));

        assertThat(vo.status()).isEqualTo("PENDING");
        assertThat(vo.jobId()).isEqualTo("job_1");
        assertThat(vo.sourcePath()).isEqualTo("E:/corpus");
        verify(asyncJobService).submit(eq(RoleplayWorkspaceImportService.JOB_TYPE), anyString(),
                eq(vo.id()), anyString());
    }

    @Test
    void shouldConvergeToFailedWhenAsyncJobFailed() {
        RowHolder holder = new RowHolder(row);
        row.setStatus("RUNNING");
        row.setJobId("job_1");
        AsyncJob job = new AsyncJob();
        job.setId("job_1");
        job.setStatus(AsyncJob.STATUS_FAILED);
        job.setErrorMessage("模型调用失败");
        when(asyncJobService.getById("job_1")).thenReturn(job);

        RoleplayWorkspaceImportVO vo = service.get("rpw_1");

        assertThat(vo.status()).isEqualTo("FAILED");
        assertThat(vo.errorMessage()).contains("模型调用失败");
        verify(importMapper).update(org.mockito.ArgumentMatchers.isNull(),
                any(com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper.class));
    }

    @Test
    void shouldRetryFailedImportWithoutNewRow() {
        RowHolder holder = new RowHolder(row);
        row.setStatus("FAILED");
        row.setErrorMessage("旧错误");
        AsyncJobVO job = new AsyncJobVO();
        job.setId("job_2");
        when(asyncJobService.submit(anyString(), anyString(), anyString(), anyString())).thenReturn(job);

        RoleplayWorkspaceImportVO vo = service.retry("rpw_1");

        assertThat(vo.jobId()).isEqualTo("job_2");
        assertThat(vo.status()).isEqualTo("PENDING");
        verify(importMapper, never()).insert(any(RoleplayWorkspaceImport.class));
    }

    @Test
    void shouldSaveStartSessionAndBindKb() throws Exception {
        row.setResultJson(objectMapper.writeValueAsString(payload()));
        when(saveTxService.saveCore(eq("rpw_1"), any())).thenReturn(
                new RoleplayWorkspaceSaveTxService.CoreResult("char_1", "rps_1", "chapter010",
                        List.of("已跳过非法世界书条目"), false));
        when(autoKbService.bind(eq("rpw_1"), any(), any(), eq("char_1"))).thenReturn(
                new RoleplayWorkspaceAutoKbService.Outcome(List.of(), List.of("篇章 chapter010 建库失败")));
        RoleplayWorkspaceSaveRequest request = new RoleplayWorkspaceSaveRequest(
                payload().card(), List.of(), "chapter010", true, true);

        RoleplayWorkspaceSaveVO vo = service.save("rpw_1", request);

        assertThat(vo.characterId()).isEqualTo("char_1");
        assertThat(vo.sessionId()).isEqualTo("rps_1");
        assertThat(vo.warnings()).contains("已跳过非法世界书条目");
        assertThat(vo.kbWarnings()).contains("篇章 chapter010 建库失败");
        verify(autoKbService).bind(eq("rpw_1"), any(), any(), eq("char_1"));
    }

    @Test
    void shouldNotFailSaveWhenAutoKbThrows() throws Exception {
        row.setResultJson(objectMapper.writeValueAsString(payload()));
        when(saveTxService.saveCore(eq("rpw_1"), any())).thenReturn(
                new RoleplayWorkspaceSaveTxService.CoreResult("char_1", "rps_1", "chapter010",
                        List.of(), false));
        when(autoKbService.bind(anyString(), any(), any(), anyString()))
                .thenThrow(new IllegalStateException("嵌入服务不可用"));
        RoleplayWorkspaceSaveRequest request = new RoleplayWorkspaceSaveRequest(
                payload().card(), List.of(), "chapter010", true, true);

        RoleplayWorkspaceSaveVO vo = service.save("rpw_1", request);

        assertThat(vo.characterId()).isEqualTo("char_1");
        assertThat(vo.sessionId()).isEqualTo("rps_1");
        assertThat(vo.kbWarnings()).anyMatch(w -> w.contains("自动知识库失败"));
    }

    @Test
    void shouldRejectSaveWhenNotSucceeded() {
        row.setStatus("RUNNING");
        assertThatThrownBy(() -> service.save("rpw_1", new RoleplayWorkspaceSaveRequest(
                payload().card(), List.of(), "chapter010", true, true)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("尚未生成成功");
    }
}
