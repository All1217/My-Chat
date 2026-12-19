package com.mychat.job;

import com.mychat.service.knowledge.api.KnowledgeFacade;
import com.mychat.service.knowledge.api.RagEvaluationFacade;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 进程崩溃后 PENDING/RUNNING 可能永远卡住；启动时把本进程接手前的所有未完成任务标 FAILED，
 * 运行期每分钟回收一次超时任务；入库任务还会把仍为 PROCESSING 的 document_meta 一并标失败。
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
        // 本应用是单进程任务执行器：启动时所有 PENDING/RUNNING 都是上次进程遗留的孤儿，立即全部标失败
        int n = asyncJobService.failStaleJobs(Duration.ZERO);
        int docs = knowledgeFacade.failStaleIngestDocuments();
        int runs = ragEvaluationFacade.failInterruptedRunsOnStartup();
        log.info("启动任务回收完成 staleMinutes={} staleJobs={} staleDocs={} staleEvalRuns={}",
                staleMinutes, n, docs, runs);
    }

    /** 运行期定期回收：任务线程卡死/异常未收尾时，超过运行期阈值（至少 60 分钟）自动收敛为 FAILED。 */
    @Scheduled(fixedDelay = 60_000)
    public void sweepStaleJobs() {
        // kb_ingest 等长任务不逐批写进度；运行期阈值至少 60 分钟，避免误杀仍在正常处理的文档入库
        long runtimeMinutes = Math.max(staleMinutes, 60);
        int n = asyncJobService.failStaleJobs(Duration.ofMinutes(runtimeMinutes));
        if (n > 0) {
            int docs = knowledgeFacade.failStaleIngestDocuments();
            log.warn("定期回收过期任务 staleJobs={} staleDocs={}", n, docs);
        }
    }
}
