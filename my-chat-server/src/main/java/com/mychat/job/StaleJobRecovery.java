package com.mychat.job;

import com.mychat.service.knowledge.api.KnowledgeFacade;
import com.mychat.service.knowledge.api.RagEvaluationFacade;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 进程崩溃后 PENDING/RUNNING 可能永远卡住；启动时把过期行标 FAILED。
 * 入库任务还会把仍为 PROCESSING 的 document_meta 一并标失败，避免列表永远转圈。
 */
@Slf4j
@Component
@Order(2)
public class StaleJobRecovery implements ApplicationRunner {

    private final AsyncJobService asyncJobService;
    private final KnowledgeFacade knowledgeFacade;
    private final RagEvaluationFacade ragEvaluationFacade;
    private final long staleMinutes;

    public StaleJobRecovery(
            AsyncJobService asyncJobService,
            KnowledgeFacade knowledgeFacade,
            RagEvaluationFacade ragEvaluationFacade,
            @Value("${app.jobs.stale-minutes:10}") long staleMinutes) {
        this.asyncJobService = asyncJobService;
        this.knowledgeFacade = knowledgeFacade;
        this.ragEvaluationFacade = ragEvaluationFacade;
        this.staleMinutes = staleMinutes;
    }

    @Override
    public void run(ApplicationArguments args) {
        int n = asyncJobService.failStaleJobs(Duration.ofMinutes(staleMinutes));
        int docs = knowledgeFacade.failStaleIngestDocuments();
        int runs = ragEvaluationFacade.failInterruptedRunsOnStartup();
        log.info("过期任务回收完成 staleMinutes={} staleJobs={} staleDocs={} staleEvalRuns={}",
                staleMinutes, n, docs, runs);
    }
}
