package com.mychat.apps.roleplay.creation.workspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.mychat.apps.roleplay.entity.po.RoleplayWorkspaceImport;
import com.mychat.apps.roleplay.entity.vo.RoleplayKnowledgeBindingVO;
import com.mychat.apps.roleplay.knowledge.RoleplayKnowledgeBindingService;
import com.mychat.apps.roleplay.mapper.RoleplayWorkspaceImportMapper;
import com.mychat.entity.po.AsyncJob;
import com.mychat.job.AsyncJobService;
import com.mychat.vo.AsyncJobVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** 工作区导入生命周期：start/get/retry/run/save；异步任务与幂等保存。 */
@Slf4j
@Service
public class RoleplayWorkspaceImportService {

    public static final String JOB_TYPE = "roleplay_workspace_generate";
    private static final String STATUS_PENDING = "PENDING";
    private static final String STATUS_RUNNING = "RUNNING";
    private static final String STATUS_SUCCEEDED = "SUCCEEDED";
    private static final String STATUS_FAILED = "FAILED";

    private final RoleplayWorkspaceImportMapper importMapper;
    private final RoleplayWorkspaceScanService scanService;
    private final RoleplayWorkspaceOrchestrator orchestrator;
    private final RoleplayWorkspaceSaveTxService saveTxService;
    private final RoleplayWorkspaceAutoKbService autoKbService;
    private final RoleplayKnowledgeBindingService bindingService;
    private final AsyncJobService asyncJobService;
    private final RoleplayWorkspaceProperties properties;
    private final ObjectMapper objectMapper;

    /** 注入扫描、编排、保存事务、自动知识库、异步任务与配置。 */
    public RoleplayWorkspaceImportService(RoleplayWorkspaceImportMapper importMapper,
                                          RoleplayWorkspaceScanService scanService,
                                          RoleplayWorkspaceOrchestrator orchestrator,
                                          RoleplayWorkspaceSaveTxService saveTxService,
                                          RoleplayWorkspaceAutoKbService autoKbService,
                                          RoleplayKnowledgeBindingService bindingService,
                                          @Lazy AsyncJobService asyncJobService,
                                          RoleplayWorkspaceProperties properties,
                                          ObjectMapper objectMapper) {
        this.importMapper = importMapper;
        this.scanService = scanService;
        this.orchestrator = orchestrator;
        this.saveTxService = saveTxService;
        this.autoKbService = autoKbService;
        this.bindingService = bindingService;
        this.asyncJobService = asyncJobService;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    /** 预扫描：失败直接抛可读错误由 Controller 转 400。 */
    public RoleplayWorkspaceScanVO scan(RoleplayWorkspaceScanRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("扫描请求不能为空");
        }
        return scanService.scan(request.path(), request.collectionId(),
                Boolean.TRUE.equals(request.includeExtras()));
    }

    /** 启动一键生成：重新扫描并持久化 manifest，提交异步任务（或测试 inline 执行）。 */
    public RoleplayWorkspaceImportVO start(RoleplayWorkspaceStartRequest request) {
        if (request == null || !StringUtils.hasText(request.path())) {
            throw new IllegalArgumentException("目录路径不能为空");
        }
        boolean includeExtras = Boolean.TRUE.equals(request.includeExtras());
        RoleplayWorkspaceManifest manifest = scanService.buildManifest(
                request.path(), request.collectionId(), includeExtras);
        String id = "rpw_" + UUID.randomUUID().toString().replace("-", "");
        String depth = StringUtils.hasText(request.depth()) ? request.depth().trim() : properties.getDepth();
        boolean autoKb = request.autoKb() == null ? properties.isAutoKb() : request.autoKb();
        RoleplayWorkspaceConfig config = new RoleplayWorkspaceConfig(
                manifest.sourcePath(), manifest.collectionId(), manifest.includeExtras(),
                request.targetCharacter(), request.targetAliases() == null ? List.of() : request.targetAliases(),
                depth, autoKb, Boolean.TRUE.equals(request.autoStart()));
        RoleplayWorkspaceImport row = new RoleplayWorkspaceImport();
        row.setId(id);
        row.setStatus(STATUS_PENDING);
        row.setSourcePath(manifest.sourcePath());
        row.setConfigJson(writeJson(config));
        row.setManifestJson(writeJson(manifest));
        row.setProgressJson(writeJson(initialProgress()));
        row.setCreatedAt(LocalDateTime.now());
        row.setUpdatedAt(LocalDateTime.now());
        importMapper.insert(row);
        submitJob(row);
        return get(id);
    }

    /** 查询任务；若异步任务已被标记失败但导入仍 RUNNING，则收敛为 FAILED。 */
    public RoleplayWorkspaceImportVO get(String id) {
        RoleplayWorkspaceImport row = require(id);
        if (STATUS_RUNNING.equals(row.getStatus()) && StringUtils.hasText(row.getJobId())) {
            try {
                AsyncJob job = asyncJobService.getById(row.getJobId());
                if (job != null && AsyncJob.STATUS_FAILED.equals(job.getStatus())) {
                    String message = RoleplayWorkspaceTextUtils.truncate(
                            job.getErrorMessage() == null ? "后台生成任务失败" : job.getErrorMessage(), 1000);
                    importMapper.update(null, new UpdateWrapper<RoleplayWorkspaceImport>()
                            .eq("id", id)
                            .set("status", STATUS_FAILED)
                            .set("error_message", message)
                            .set("finished_at", LocalDateTime.now())
                            .set("updated_at", LocalDateTime.now()));
                    row.setStatus(STATUS_FAILED);
                    row.setErrorMessage(message);
                    row.setFinishedAt(LocalDateTime.now());
                    row = require(id);
                }
            } catch (Exception exception) {
                log.warn("查询后台任务状态失败 importId={}: {}", id, exception.getMessage());
            }
        }
        return toVO(row);
    }

    /** 失败后重试：复用 SUCCEEDED 节点，只重跑失败/未完成节点。 */
    public RoleplayWorkspaceImportVO retry(String id) {
        RoleplayWorkspaceImport row = require(id);
        if (STATUS_SUCCEEDED.equals(row.getStatus())) {
            return toVO(row);
        }
        if (STATUS_RUNNING.equals(row.getStatus())) {
            throw new IllegalStateException("任务正在生成中，请等待完成或稍后刷新");
        }
        row.setStatus(STATUS_PENDING);
        row.setJobId(null);
        row.setErrorMessage(null);
        row.setFinishedAt(null);
        row.setUpdatedAt(LocalDateTime.now());
        importMapper.updateById(row);
        submitJob(row);
        return get(id);
    }

    /** JobHandler 调用：执行生成；状态/错误由 orchestrator 落库。 */
    public void run(String id) {
        run(id, null);
    }

    /** 带 async_job ID 执行：用于同步通用任务进度。 */
    public void run(String id, String asyncJobId) {
        RoleplayWorkspaceImport row = require(id);
        if (STATUS_SUCCEEDED.equals(row.getStatus())) {
            return;
        }
        row.setStatus(STATUS_RUNNING);
        row.setErrorMessage(null);
        row.setUpdatedAt(LocalDateTime.now());
        importMapper.updateById(row);
        orchestrator.run(id, StringUtils.hasText(asyncJobId) ? asyncJobId : row.getJobId());
    }

    /** 保存草稿并可选开聊；事务提交后触发自动知识库，KB 失败只回 warnings。 */
    public RoleplayWorkspaceSaveVO save(String id, RoleplayWorkspaceSaveRequest request) {
        RoleplayWorkspaceImport row = require(id);
        if (!STATUS_SUCCEEDED.equals(row.getStatus())) {
            throw new IllegalStateException("导入任务尚未生成成功，无法保存");
        }
        RoleplayWorkspacePayload result = readJson(row.getResultJson(), RoleplayWorkspacePayload.class);
        if (result == null) {
            throw new IllegalStateException("导入结果为空，请重新生成");
        }
        RoleplayWorkspaceManifest manifest = readJson(row.getManifestJson(), RoleplayWorkspaceManifest.class);
        RoleplayWorkspaceConfig config = readJson(row.getConfigJson(), RoleplayWorkspaceConfig.class);
        RoleplayWorkspaceSaveTxService.CoreResult core = saveTxService.saveCore(id, request);
        List<String> kbWarnings = new ArrayList<>();
        List<RoleplayKnowledgeBindingVO> bindings = List.of();
        boolean autoKb = request != null && request.autoKb() != null
                ? request.autoKb() : (config == null ? properties.isAutoKb() : config.autoKb());
        if (core.alreadySaved()) {
            bindings = bindingService.listCharacter(core.characterId());
            return new RoleplayWorkspaceSaveVO(core.characterId(), core.sessionId(), core.initialArc(),
                    bindings, core.warnings(), kbWarnings);
        }
        if (autoKb && manifest != null) {
            try {
                RoleplayWorkspaceAutoKbService.Outcome outcome = autoKbService.bind(
                        id, manifest, result, core.characterId());
                bindings = outcome.bindings() == null ? List.of() : outcome.bindings();
                if (outcome.warnings() != null) {
                    kbWarnings.addAll(outcome.warnings());
                }
            } catch (Exception exception) {
                log.warn("自动知识库绑定失败 importId={}: {}", id, exception.getMessage());
                kbWarnings.add("自动知识库失败：" + RoleplayWorkspaceTextUtils.truncate(
                        exception.getMessage() == null ? exception.getClass().getSimpleName()
                                : exception.getMessage(), 200));
            }
        }
        return new RoleplayWorkspaceSaveVO(core.characterId(), core.sessionId(), core.initialArc(),
                bindings, core.warnings(), kbWarnings);
    }

    /** 提交异步任务；inline 模式同步执行（测试用）。 */
    private void submitJob(RoleplayWorkspaceImport row) {
        if (properties.isInline()) {
            run(row.getId());
            return;
        }
        try {
            AsyncJobVO job = asyncJobService.submit(JOB_TYPE, "角色一键生成", row.getId(), "{}");
            if (job == null || !StringUtils.hasText(job.getId())) {
                throw new IllegalStateException("异步任务提交未返回任务 ID");
            }
            // 只更新 job_id，避免异步任务很快完成时被旧 row 覆盖状态/结果
            importMapper.update(null, new UpdateWrapper<RoleplayWorkspaceImport>()
                    .eq("id", row.getId())
                    .set("job_id", job.getId())
                    .set("updated_at", LocalDateTime.now()));
            row.setJobId(job.getId());
            row.setUpdatedAt(LocalDateTime.now());
        } catch (Exception exception) {
            String message = "提交后台生成任务失败：" + (exception.getMessage() == null
                    ? exception.getClass().getSimpleName() : exception.getMessage());
            importMapper.update(null, new UpdateWrapper<RoleplayWorkspaceImport>()
                    .eq("id", row.getId())
                    .set("status", STATUS_FAILED)
                    .set("error_message", RoleplayWorkspaceTextUtils.truncate(message, 1000))
                    .set("finished_at", LocalDateTime.now())
                    .set("updated_at", LocalDateTime.now()));
            throw new IllegalStateException(message, exception);
        }
    }

    private RoleplayWorkspaceImport require(String id) {
        if (!StringUtils.hasText(id)) {
            throw new IllegalArgumentException("导入任务 ID 不能为空");
        }
        RoleplayWorkspaceImport row = importMapper.selectById(id);
        if (row == null) {
            throw new IllegalArgumentException("导入任务不存在");
        }
        return row;
    }

    private RoleplayWorkspaceImportVO toVO(RoleplayWorkspaceImport row) {
        RoleplayWorkspaceProgress progress = readJson(row.getProgressJson(), RoleplayWorkspaceProgress.class);
        if (progress == null) {
            progress = initialProgress();
        }
        RoleplayWorkspacePayload result = STATUS_SUCCEEDED.equals(row.getStatus())
                ? readJson(row.getResultJson(), RoleplayWorkspacePayload.class) : null;
        return new RoleplayWorkspaceImportVO(row.getId(), row.getStatus(), row.getJobId(),
                row.getSourcePath(), row.getConfigJson(), progress, result, row.getErrorMessage(),
                row.getSavedCharacterId(), row.getSavedSessionId(), row.getCreatedAt(),
                row.getFinishedAt(), row.getUpdatedAt());
    }

    private RoleplayWorkspaceProgress initialProgress() {
        List<RoleplayWorkspaceProgress.StepProgress> steps = new ArrayList<>(List.of(
                new RoleplayWorkspaceProgress.StepProgress("structure", "解析资料", "PENDING", ""),
                new RoleplayWorkspaceProgress.StepProgress("map", "章节局部理解", "PENDING", ""),
                new RoleplayWorkspaceProgress.StepProgress("card", "生成角色卡", "PENDING", ""),
                new RoleplayWorkspaceProgress.StepProgress("lorebook", "生成世界书", "PENDING", ""),
                new RoleplayWorkspaceProgress.StepProgress("review", "独立校验", "PENDING", "")));
        return new RoleplayWorkspaceProgress("PENDING", steps, 0, 0, 0, 0, "", List.of(), List.of());
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception exception) {
            throw new IllegalStateException("JSON 序列化失败", exception);
        }
    }

    private <T> T readJson(String json, Class<T> type) {
        if (!StringUtils.hasText(json)) {
            return null;
        }
        try {
            return objectMapper.readValue(json, type);
        } catch (Exception exception) {
            return null;
        }
    }
}
