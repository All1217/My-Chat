package com.mychat.apps.papertrade.replay;

import com.mychat.apps.papertrade.replay.entity.dto.PaperReplayRequest;
import com.mychat.apps.papertrade.replay.entity.vo.PaperReplayRunVO;
import com.mychat.apps.papertrade.replay.entity.vo.PaperReplayVariantDetailVO;
import com.mychat.apps.papertrade.trader.entity.vo.PaperAiSubmitVO;
import com.mychat.common.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 历史回放 API：独立沙箱，不影响实时账户。 */
@RestController
@RequestMapping("/ai/apps/paper-trade/replays")
@RequiredArgsConstructor
public class PaperReplayController {

    private final PaperReplayService replayService;

    /** 提交一轮回放。 */
    @PostMapping
    public Result<PaperAiSubmitVO> submit(@RequestBody(required = false) PaperReplayRequest request) {
        try {
            return Result.ok(replayService.submit(request));
        } catch (IllegalArgumentException e) {
            return Result.fail(400, e.getMessage());
        } catch (IllegalStateException e) {
            return Result.fail(409, e.getMessage());
        }
    }

    /** 回放历史列表。 */
    @GetMapping
    public Result<List<PaperReplayRunVO>> list(@RequestParam(defaultValue = "20") int limit) {
        return Result.ok(replayService.list(limit));
    }

    /** 回放运行详情。 */
    @GetMapping("/{id}")
    public Result<PaperReplayRunVO> get(@PathVariable String id) {
        try {
            return Result.ok(replayService.getRun(id));
        } catch (IllegalArgumentException e) {
            return Result.fail(404, e.getMessage());
        }
    }

    /** 参数组曲线与成交明细。 */
    @GetMapping("/{id}/variants/{variantId}")
    public Result<PaperReplayVariantDetailVO> variant(@PathVariable String id,
                                                      @PathVariable String variantId) {
        try {
            return Result.ok(replayService.getVariant(id, variantId));
        } catch (IllegalArgumentException e) {
            return Result.fail(404, e.getMessage());
        }
    }

    /** 删除回放及明细。 */
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable String id) {
        try {
            replayService.delete(id);
            return Result.ok(null);
        } catch (IllegalArgumentException e) {
            return Result.fail(404, e.getMessage());
        } catch (IllegalStateException e) {
            return Result.fail(409, e.getMessage());
        }
    }
}
