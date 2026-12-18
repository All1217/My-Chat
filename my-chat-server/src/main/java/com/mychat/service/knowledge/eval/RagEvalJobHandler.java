package com.mychat.service.knowledge.eval;

import com.mychat.entity.po.AsyncJob;
import com.mychat.job.JobHandler;
import com.mychat.service.knowledge.api.KnowledgeJobs;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * RAG 评估异步任务入口：refId = rag_eval_run.id。
 */
@Component
public class RagEvalJobHandler implements JobHandler {

    private final RagEvaluationService evaluationService;

    /** 注入评估服务（模块内部同包）。 */
    public RagEvalJobHandler(RagEvaluationService evaluationService) {
        this.evaluationService = evaluationService;
    }

    /** 与 async_job.job_type 一致。 */
    @Override
    public String type() {
        return KnowledgeJobs.RAG_EVAL_RUN;
    }

    /** 执行一次评估运行；异常抛给调度器以标记任务失败并通知前端。 */
    @Override
    public void execute(AsyncJob job) {
        if (job == null || !StringUtils.hasText(job.getRefId())) {
            throw new IllegalArgumentException("rag_eval_run 缺少 refId（runId）");
        }
        evaluationService.executeRun(job.getRefId());
    }
}
