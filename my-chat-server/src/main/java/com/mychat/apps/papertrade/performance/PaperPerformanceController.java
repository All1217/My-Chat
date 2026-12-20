package com.mychat.apps.papertrade.performance;

import com.mychat.apps.papertrade.performance.entity.dto.PaperPerformanceSettingsRequest;
import com.mychat.apps.papertrade.performance.entity.vo.PaperEquitySnapshotVO;
import com.mychat.apps.papertrade.performance.entity.vo.PaperPerformanceReportVO;
import com.mychat.apps.papertrade.performance.entity.vo.PaperPerformanceSettingsVO;
import com.mychat.common.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 模拟炒股业绩分析 API。 */
@RestController
@RequestMapping("/ai/apps/paper-trade/performance")
@RequiredArgsConstructor
public class PaperPerformanceController {

    private final PaperPerformanceService performanceService;
    private final PaperPerformanceSettingsService settingsService;

    /** 当前阶段业绩报告。 */
    @GetMapping
    public Result<PaperPerformanceReportVO> report() {
        return Result.ok(performanceService.report());
    }

    /** 生成/更新最新已完成交易日快照。 */
    @PostMapping("/snapshot")
    public Result<PaperEquitySnapshotVO> snapshot() {
        try {
            return Result.ok(performanceService.refreshSnapshot());
        } catch (IllegalArgumentException e) {
            return Result.fail(400, e.getMessage());
        } catch (IllegalStateException e) {
            return Result.fail(409, e.getMessage());
        }
    }

    /** 业绩设置。 */
    @GetMapping("/settings")
    public Result<PaperPerformanceSettingsVO> settings() {
        return Result.ok(settingsService.get());
    }

    /** 保存业绩设置。 */
    @PutMapping("/settings")
    public Result<PaperPerformanceSettingsVO> saveSettings(
            @RequestBody(required = false) PaperPerformanceSettingsRequest request) {
        try {
            return Result.ok(settingsService.update(request));
        } catch (IllegalArgumentException e) {
            return Result.fail(400, e.getMessage());
        }
    }
}
