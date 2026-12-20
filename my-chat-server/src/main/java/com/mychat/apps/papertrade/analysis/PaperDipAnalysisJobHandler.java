package com.mychat.apps.papertrade.analysis;

import com.mychat.entity.po.AsyncJob;
import com.mychat.job.JobHandler;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** 自选股低点分析后台任务。 */
@Slf4j
@Component
public class PaperDipAnalysisJobHandler implements JobHandler {

    private final PaperDipAnalysisService analysisService;

    /** 注入低点分析服务，使用 Lazy 避免任务处理器与调度器循环依赖。 */
    public PaperDipAnalysisJobHandler(@Lazy PaperDipAnalysisService analysisService) {
        this.analysisService = analysisService;
    }

    @Override
    public String type() {
        return PaperDipAnalysisService.JOB_TYPE;
    }

    @Override
    public void execute(AsyncJob job) throws Exception {
        String runId = job.getRefId();
        if (!StringUtils.hasText(runId)) {
            throw new IllegalArgumentException("paper_watchlist_dip_analysis 缺少 refId");
        }
        log.info("开始自选股低点分析 runId={} jobId={}", runId, job.getId());
        analysisService.run(runId);
    }
}
