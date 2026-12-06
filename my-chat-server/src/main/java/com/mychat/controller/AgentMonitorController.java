package com.mychat.controller;

import com.mychat.agent.monitor.AgentMonitorRunVO;
import com.mychat.agent.monitor.AgentMonitorService;
import com.mychat.agent.monitor.AgentMonitorSummaryVO;
import com.mychat.common.result.Result;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 通用 Agent 运行只读监测接口。 */
@RestController
@RequestMapping("/ai/agent/monitor")
public class AgentMonitorController {

    private final AgentMonitorService service;

    /** 注入只读聚合服务。 */
    public AgentMonitorController(AgentMonitorService service) {
        this.service = service;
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
}
