package com.mychat.controller;

import com.mychat.agent.eval.AgentEvalAssessmentVO;
import com.mychat.agent.eval.AgentEvalIncidentService;
import com.mychat.agent.eval.AgentEvalIncidentVO;
import com.mychat.agent.eval.AgentEvalOverviewService;
import com.mychat.agent.eval.AgentFailureDiagnosisService;
import com.mychat.agent.eval.AgentRunDiagnosisVO;
import com.mychat.agent.eval.EvaluationLinkResolver;
import com.mychat.agent.eval.EvaluationLinkService;
import com.mychat.agent.eval.RunDiagnosis;
import com.mychat.agent.monitor.AgentMonitorRunVO;
import com.mychat.agent.monitor.AgentMonitorService;
import com.mychat.agent.monitor.AgentMonitorSummaryVO;
import com.mychat.agent.persistence.AgentRunRepository;
import com.mychat.agent.trace.PublicProgressQueryService;
import com.mychat.common.result.Result;
import com.mychat.entity.po.AgentRun;
import com.mychat.vo.AgentApprovalVO;
import com.mychat.vo.AgentRunDetailVO;
import com.mychat.vo.AgentRunSummaryVO;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 通用 Agent 运行只读监测接口。 */
@RestController
@RequestMapping("/ai/agent/monitor")
public class AgentMonitorController {

    private final AgentMonitorService service;
    private final AgentRunRepository repository;
    private final PublicProgressQueryService progressQuery;
    private final AgentFailureDiagnosisService diagnosisService;
    private final AgentEvalIncidentService incidentService;
    private final AgentEvalOverviewService overviewService;
    private final EvaluationLinkService linkService;

    /** 注入只读聚合、运行仓库、公开时间线、诊断、事故、评估概览与业务关联。 */
    public AgentMonitorController(AgentMonitorService service,
                                  AgentRunRepository repository,
                                  PublicProgressQueryService progressQuery,
                                  AgentFailureDiagnosisService diagnosisService,
                                  AgentEvalIncidentService incidentService,
                                  AgentEvalOverviewService overviewService,
                                  EvaluationLinkService linkService) {
        this.service = service;
        this.repository = repository;
        this.progressQuery = progressQuery;
        this.diagnosisService = diagnosisService;
        this.incidentService = incidentService;
        this.overviewService = overviewService;
        this.linkService = linkService;
    }

    /** 全场景运行汇总（含评估概览）。 */
    @GetMapping("/summary")
    public Result<AgentMonitorSummaryVO> summary(
            @RequestParam(defaultValue = "7") int days,
            @RequestParam(required = false) String scenario) {
        return Result.ok(service.summary(days, scenario));
    }

    /** 全场景运行明细；支持按根因 / 质量 / 复核过滤。 */
    @GetMapping("/runs")
    public Result<List<AgentMonitorRunVO>> runs(
            @RequestParam(defaultValue = "7") int days,
            @RequestParam(required = false) String scenario,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String rootCause,
            @RequestParam(required = false) String quality,
            @RequestParam(required = false) String review,
            @RequestParam(defaultValue = "200") int limit) {
        return Result.ok(service.runs(days, scenario, status, rootCause, quality, review, limit));
    }

    /** 监测域 Run 详情：统一 Result 包装，复用现有公开时间线与审批视图。 */
    @GetMapping("/runs/{runId}")
    public Result<AgentRunDetailVO> detail(@PathVariable String runId) {
        var run = repository.require(runId);
        return Result.ok(new AgentRunDetailVO(
                AgentRunSummaryVO.from(run),
                progressQuery.list(runId),
                repository.listApprovals(runId).stream().map(AgentApprovalVO::from).toList()));
    }

    /** Run 诊断抽屉：根因/解释/建议/attempt 证据 + 事故 + 评估 + 业务关联。 */
    @GetMapping("/runs/{runId}/diagnosis")
    public Result<AgentRunDiagnosisVO> diagnosis(@PathVariable String runId) {
        AgentRun run = repository.require(runId);
        var steps = repository.listSteps(runId);
        var approvals = repository.listApprovals(runId);
        RunDiagnosis diagnosis = diagnosisService.diagnose(run, steps, approvals);
        var incident = incidentService.findByRunId(runId);
        List<AgentEvalAssessmentVO> assessments = overviewService.assessmentsForRun(runId).stream()
                .map(AgentEvalAssessmentVO::from).toList();
        List<AgentEvalAssessmentVO> sessionAssessments = StringUtils.hasText(run.getBusinessRef())
                ? overviewService.assessmentsForSession(run.getBusinessRef()).stream()
                .map(AgentEvalAssessmentVO::from).toList()
                : List.of();
        List<EvaluationLinkResolver.LinkedObject> links = linkService.links(run);
        return Result.ok(new AgentRunDiagnosisVO(
                AgentRunSummaryVO.from(run),
                diagnosis,
                incident == null ? null : AgentEvalIncidentVO.from(incident),
                assessments,
                sessionAssessments,
                links,
                linkService.businessSummary(run)));
    }
}
