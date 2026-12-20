package com.mychat.apps.papertrade.replay;

import com.mychat.entity.po.AsyncJob;
import com.mychat.job.JobHandler;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** 历史回放后台任务。 */
@Slf4j
@Component
public class PaperReplayJobHandler implements JobHandler {

    private final PaperReplayService replayService;

    /** 注入回放服务，使用 Lazy 避免任务处理器与调度器循环依赖。 */
    public PaperReplayJobHandler(@Lazy PaperReplayService replayService) {
        this.replayService = replayService;
    }

    @Override
    public String type() {
        return PaperReplayService.JOB_TYPE;
    }

    @Override
    public void execute(AsyncJob job) throws Exception {
        if (!StringUtils.hasText(job.getRefId())) {
            throw new IllegalArgumentException("paper_trade_replay 缺少 refId");
        }
        log.info("开始历史回放 runId={} jobId={}", job.getRefId(), job.getId());
        replayService.run(job.getRefId());
    }
}
