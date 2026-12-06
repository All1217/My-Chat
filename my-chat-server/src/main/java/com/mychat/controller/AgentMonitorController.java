package com.mychat.controller;

import com.mychat.agent.monitor.AgentMonitorRunVO;
import com.mychat.agent.monitor.AgentMonitorService;
import com.mychat.agent.monitor.AgentMonitorSummaryVO;
import com.mychat.agent.persistence.AgentRunRepository;
import com.mychat.agent.trace.PublicProgressQueryService;
import com.mychat.common.result.Result;
import com.mychat.vo.AgentApprovalVO;
import com.mychat.vo.AgentRunDetailVO;
import com.mychat.vo.AgentRunSummaryVO;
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

    /** 注入只读聚合服务、运行仓库与公开时间线查询。 */
    public AgentMonitorController(AgentMonitorService service,
                                  AgentRunRepository repository,
                                  PublicProgressQueryService progressQuery) {
        this.service = service;
        this.repository = repository;
        this.progressQuery = progressQuery;
    }

    /** 全场景运行汇总。 */
    @GetMapping("/summary")
    public Result<AgentMonitorSummaryVO> summary(
            @RequestParam(defaultValue = "7") int days,
            @RequestParam(required = false) String scenario) {
        return Result.ok(service.summary(days, scenario));
    }

    /** 全场景运行明细。 */
    @GetMapping("/runs")
    public Result<List<AgentMonitorRunVO>> runs(
            @RequestParam(defaultValue = "7") int days,
            @RequestParam(required = false) String scenario,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "200") int limit) {
        return Result.ok(service.runs(days, scenario, status, limit));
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
}
