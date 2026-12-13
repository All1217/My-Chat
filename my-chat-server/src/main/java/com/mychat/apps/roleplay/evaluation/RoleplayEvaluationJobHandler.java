package com.mychat.apps.roleplay.evaluation;

import com.mychat.entity.po.AsyncJob;
import com.mychat.job.JobHandler;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** 角色扮演评估异步任务入口。 */
@Component
public class RoleplayEvaluationJobHandler implements JobHandler {

    private final RoleplayEvaluationService evaluationService;

    /** 注入评估服务。 */
    public RoleplayEvaluationJobHandler(RoleplayEvaluationService evaluationService) {
        this.evaluationService = evaluationService;
    }

    /** 与 async_job.job_type 一致。 */
    @Override
    public String type() {
        return RoleplayEvaluationService.JOB_TYPE;
    }

    /** 执行评估；refId = sessionId。 */
    @Override
    public void execute(AsyncJob job) {
        if (job == null || !StringUtils.hasText(job.getRefId())) {
            throw new IllegalArgumentException("roleplay_evaluation 缺少 refId（sessionId）");
        }
        evaluationService.run(job.getRefId());
    }
}
