package com.mychat.apps.roleplay.creation.workspace;

import com.mychat.entity.po.AsyncJob;
import com.mychat.job.JobHandler;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** 工作区一键生成任务处理器：refId = importId；执行后按导入状态决定任务成败。 */
@Slf4j
@Component
public class RoleplayWorkspaceJobHandler implements JobHandler {

    private final RoleplayWorkspaceImportService importService;

    /** 注入导入服务。 */
    public RoleplayWorkspaceJobHandler(RoleplayWorkspaceImportService importService) {
        this.importService = importService;
    }

    @Override
    public String type() {
        return RoleplayWorkspaceImportService.JOB_TYPE;
    }

    @Override
    public void execute(AsyncJob job) throws Exception {
        String importId = job == null ? null : job.getRefId();
        if (!StringUtils.hasText(importId)) {
            throw new IllegalArgumentException("roleplay_workspace_generate 缺少 refId（importId）");
        }
        log.info("开始角色目录一键生成 importId={} jobId={}", importId, job.getId());
        importService.run(importId, job.getId());
        RoleplayWorkspaceImportVO vo = importService.get(importId);
        if ("FAILED".equals(vo.status())) {
            throw new IllegalStateException(vo.errorMessage() == null
                    ? "角色目录一键生成失败" : vo.errorMessage());
        }
        if (!"SUCCEEDED".equals(vo.status())) {
            throw new IllegalStateException("角色目录一键生成未完成：" + vo.status());
        }
        log.info("角色目录一键生成完成 importId={}", importId);
    }
}
