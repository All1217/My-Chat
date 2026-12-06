package com.mychat.apps.papertrade.monitor;

import com.mychat.common.result.Result;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 模拟炒股交易轮只读监测接口。 */
@RestController
@RequestMapping("/ai/apps/paper-trade/monitor")
public class PaperTradeMonitorController {

    private final PaperTradeMonitorService service;

    /** 注入只读监测服务。 */
    public PaperTradeMonitorController(PaperTradeMonitorService service) {
        this.service = service;
    }

    /** 交易轮汇总。 */
    @GetMapping("/summary")
    public Result<PaperTradeMonitorSummaryVO> summary(
            @RequestParam(defaultValue = "7") int days) {
        return Result.ok(service.summary(days));
    }

    /** 交易轮明细。 */
    @GetMapping("/runs")
    public Result<List<PaperTradeMonitorRunVO>> runs(
            @RequestParam(defaultValue = "7") int days) {
        return Result.ok(service.runs(days));
    }

    /** 单轮详情。 */
    @GetMapping("/runs/{id}")
    public Result<PaperTradeMonitorDetailVO> detail(@PathVariable String id) {
        try {
            return Result.ok(service.detail(id));
        } catch (IllegalArgumentException exception) {
            return Result.fail(404, exception.getMessage());
        }
    }
}
