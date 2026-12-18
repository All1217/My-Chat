package com.mychat.controller;

import com.mychat.common.result.Result;
import com.mychat.service.knowledge.api.RagEvalCaseExportView;
import com.mychat.service.knowledge.api.RagEvalCaseImportCommand;
import com.mychat.service.knowledge.api.RagEvalCaseView;
import com.mychat.service.knowledge.api.RagEvalImportResultView;
import com.mychat.service.knowledge.api.RagEvalRunCompareView;
import com.mychat.service.knowledge.api.RagEvalRunDetailView;
import com.mychat.service.knowledge.api.RagEvalRunSummaryView;
import com.mychat.service.knowledge.api.RagEvaluationFacade;
import com.mychat.service.knowledge.api.SaveRagEvalCaseCommand;
import com.mychat.service.knowledge.api.StartRagEvalRunCommand;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.function.Supplier;

/**
 * RAG 检索评估 HTTP 适配器：只依赖 RagEvaluationFacade，统一 Result 包装。
 */
@Slf4j
@RestController
@RequestMapping("/ai/knowledge-base/eval")
@AllArgsConstructor
public class RagEvaluationController {

    private final RagEvaluationFacade evaluationFacade;

    /** 列出知识库评估用例。 */
    @GetMapping("/cases")
    public Result<List<RagEvalCaseView>> listCases(@RequestParam String kbId) {
        return call(() -> evaluationFacade.listCases(kbId));
    }

    /** 新增评估用例。 */
    @PostMapping("/cases")
    public Result<RagEvalCaseView> createCase(@RequestBody SaveRagEvalCaseCommand command) {
        return call(() -> evaluationFacade.createCase(command));
    }

    /** 编辑评估用例。 */
    @PutMapping("/cases/{id}")
    public Result<RagEvalCaseView> updateCase(
            @PathVariable String id, @RequestBody SaveRagEvalCaseCommand command) {
        return call(() -> evaluationFacade.updateCase(id, command));
    }

    /** 删除评估用例。 */
    @DeleteMapping("/cases/{id}")
    public Result<Void> deleteCase(@PathVariable String id) {
        return call(() -> {
            evaluationFacade.deleteCase(id);
            return null;
        });
    }

    /** 导出知识库评估用例 JSON。 */
    @GetMapping("/cases/export")
    public Result<RagEvalCaseExportView> exportCases(@RequestParam String kbId) {
        return call(() -> evaluationFacade.exportCases(kbId));
    }

    /** 导入评估用例 JSON。 */
    @PostMapping("/cases/import")
    public Result<RagEvalImportResultView> importCases(@RequestBody RagEvalCaseImportCommand command) {
        return call(() -> evaluationFacade.importCases(command));
    }

    /** 提交异步评估运行。 */
    @PostMapping("/runs")
    public Result<RagEvalRunSummaryView> startRun(@RequestBody StartRagEvalRunCommand command) {
        return call(() -> evaluationFacade.startRun(command));
    }

    /** 列出知识库评估运行历史。 */
    @GetMapping("/runs")
    public Result<List<RagEvalRunSummaryView>> listRuns(@RequestParam String kbId) {
        return call(() -> evaluationFacade.listRuns(kbId));
    }

    /** 查看评估运行详情。 */
    @GetMapping("/runs/{runId}")
    public Result<RagEvalRunDetailView> getRun(@PathVariable String runId) {
        return call(() -> evaluationFacade.getRun(runId));
    }

    /** 对比同知识库两次已完成运行。 */
    @GetMapping("/runs/compare")
    public Result<RagEvalRunCompareView> compareRuns(
            @RequestParam String baseRunId, @RequestParam String targetRunId) {
        return call(() -> evaluationFacade.compareRuns(baseRunId, targetRunId));
    }

    /** 统一处理 400 参数异常与 500 未知异常。 */
    private <T> Result<T> call(Supplier<T> action) {
        try {
            return Result.ok(action.get());
        } catch (IllegalArgumentException e) {
            return Result.fail(400, e.getMessage());
        } catch (Exception e) {
            log.error("RAG 评估接口失败", e);
            return Result.fail(500, e.getMessage() != null ? e.getMessage() : "评估操作失败");
        }
    }
}
