package com.mychat.apps.roleplay.creation;

import com.mychat.apps.roleplay.entity.vo.RoleplayCreationDraftVO;
import com.mychat.entity.po.AsyncJob;
import com.mychat.job.JobHandler;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** 角色创作抽取任务处理器：refId = draftId；执行后按草稿状态决定任务成败。 */
@Slf4j
@Component
public class RoleplayCreationJobHandler implements JobHandler {

    private static final String STATUS_SUCCEEDED = "SUCCEEDED";
    private static final String STATUS_FAILED = "FAILED";

    private final RoleplayCreationService creationService;

    /** 注入创作服务。 */
    public RoleplayCreationJobHandler(RoleplayCreationService creationService) {
        this.creationService = creationService;
    }

    /** 对应 async_job.job_type。 */
    @Override
    public String type() {
        return RoleplayCreationService.JOB_TYPE;
    }

    /** 执行抽取；失败原因写回任务错误信息，便于任务中心展示。 */
    @Override
    public void execute(AsyncJob job) throws Exception {
        String draftId = job == null ? null : job.getRefId();
        if (!StringUtils.hasText(draftId)) {
            throw new IllegalArgumentException("roleplay_creation_extract 缺少 refId（draftId）");
        }
        log.info("开始角色创作抽取 draftId={} jobId={}", draftId, job.getId());
        creationService.run(draftId);
        RoleplayCreationDraftVO draft = creationService.get(draftId);
        if (STATUS_FAILED.equals(draft.status())) {
            throw new IllegalStateException(draft.errorMessage() == null
                    ? "角色创作抽取失败" : draft.errorMessage());
        }
        if (!STATUS_SUCCEEDED.equals(draft.status())) {
            throw new IllegalStateException("角色创作抽取未完成：" + draft.status());
        }
        log.info("角色创作抽取完成 draftId={}", draftId);
    }
}
