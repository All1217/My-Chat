package com.mychat.apps.papertrade.analysis;

import com.mychat.apps.papertrade.analysis.entity.dto.PaperWatchlistAddRequest;
import com.mychat.apps.papertrade.analysis.entity.po.PaperWatchlistAnalysisRun;
import com.mychat.apps.papertrade.analysis.entity.vo.PaperWatchlistAnalysisRunVO;
import com.mychat.apps.papertrade.analysis.entity.vo.PaperWatchlistItemVO;
import com.mychat.apps.papertrade.analysis.entity.vo.PaperWatchlistLatestVO;
import com.mychat.apps.papertrade.trader.entity.vo.PaperAiSubmitVO;
import com.mychat.common.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 模拟炒股“股市分析”自选股与低点提醒 API。 */
@RestController
@RequestMapping("/ai/apps/paper-trade/watchlist")
@RequiredArgsConstructor
public class PaperWatchlistController {

    private final PaperWatchlistService watchlistService;
    private final PaperDipAnalysisService analysisService;

    /** 当前自选列表。 */
    @GetMapping
    public Result<List<PaperWatchlistItemVO>> list() {
        return Result.ok(watchlistService.list());
    }

    /** 新增自选股。 */
    @PostMapping
    public Result<List<PaperWatchlistItemVO>> add(@RequestBody(required = false) PaperWatchlistAddRequest request) {
        try {
            return Result.ok(watchlistService.add(request == null ? null : request.getSymbol()));
        } catch (IllegalArgumentException e) {
            return Result.fail(400, e.getMessage());
        }
    }

    /** 删除自选股。 */
    @DeleteMapping("/{symbol}")
    public Result<List<PaperWatchlistItemVO>> remove(@PathVariable String symbol) {
        try {
            return Result.ok(watchlistService.remove(symbol));
        } catch (IllegalArgumentException e) {
            return Result.fail(400, e.getMessage());
        }
    }

    /** 最近一次成功分析及当前自选。 */
    @GetMapping("/analysis/latest")
    public Result<PaperWatchlistLatestVO> latest() {
        return Result.ok(analysisService.latest());
    }

    /** 手动执行一次低点分析。 */
    @PostMapping("/analysis/run")
    public Result<PaperAiSubmitVO> run() {
        try {
            return Result.ok(analysisService.submitRun(PaperWatchlistAnalysisRun.TRIGGER_MANUAL));
        } catch (IllegalStateException e) {
            return Result.fail(409, e.getMessage());
        }
    }

    /** 查询一次分析运行状态。 */
    @GetMapping("/analysis/runs/{id}")
    public Result<PaperWatchlistAnalysisRunVO> runDetail(@PathVariable String id) {
        try {
            return Result.ok(analysisService.getRun(id));
        } catch (IllegalArgumentException e) {
            return Result.fail(404, e.getMessage());
        }
    }
}
