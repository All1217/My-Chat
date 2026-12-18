package com.mychat.service.knowledge.api;

import java.util.List;

/**
 * RAG 检索评估公开门面：用例管理、导入导出、运行、历史、详情、对比与过期回收。
 */
public interface RagEvaluationFacade {

    /** 按知识库列出评估用例。 */
    List<RagEvalCaseView> listCases(String kbId);

    /** 新增评估用例。 */
    RagEvalCaseView createCase(SaveRagEvalCaseCommand command);

    /** 编辑评估用例。 */
    RagEvalCaseView updateCase(String id, SaveRagEvalCaseCommand command);

    /** 删除评估用例（不影响历史运行快照）。 */
    void deleteCase(String id);

    /** 导出某知识库的全部评估用例。 */
    RagEvalCaseExportView exportCases(String kbId);

    /** 导入评估用例，任一条非法整体失败。 */
    RagEvalImportResultView importCases(RagEvalCaseImportCommand command);

    /** 提交异步评估运行。 */
    RagEvalRunSummaryView startRun(StartRagEvalRunCommand command);

    /** 列出某知识库评估运行历史。 */
    List<RagEvalRunSummaryView> listRuns(String kbId);

    /** 查看运行详情与单题结果。 */
    RagEvalRunDetailView getRun(String runId);

    /** 对比同知识库两次已完成运行。 */
    RagEvalRunCompareView compareRuns(String baseRunId, String targetRunId);

    /** 启动回收：把因任务失败卡在 PENDING/RUNNING 的评估运行标为 FAILED。 */
    int failStaleRunsForFailedJobs();

    /** 启动回收：进程重启后仍处于 PENDING/RUNNING 的运行不会自动恢复，统一标为 FAILED。 */
    int failInterruptedRunsOnStartup();
}
