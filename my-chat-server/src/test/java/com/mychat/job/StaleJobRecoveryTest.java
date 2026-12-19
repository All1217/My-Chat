package com.mychat.job;

import com.mychat.service.knowledge.api.KnowledgeFacade;
import com.mychat.service.knowledge.api.RagEvaluationFacade;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 启动回收所有遗留任务；运行期按 stale-minutes 定期回收。 */
class StaleJobRecoveryTest {

    @Test
    void startupMarksAllLeftoverJobActiveRowsAsFailedRegardlessOfAge() {
        AsyncJobService jobService = mock(AsyncJobService.class);
        KnowledgeFacade knowledgeFacade = mock(KnowledgeFacade.class);
        RagEvaluationFacade ragEvaluationFacade = mock(RagEvaluationFacade.class);
        StaleJobRecovery recovery = new StaleJobRecovery(jobService, knowledgeFacade, ragEvaluationFacade, 10);

        recovery.run(null);

        verify(jobService).failStaleJobs(Duration.ZERO);
        verify(knowledgeFacade).failStaleIngestDocuments();
        verify(ragEvaluationFacade).failInterruptedRunsOnStartup();
    }

    @Test
    void scheduledSweepUsesConfiguredStaleMinutes() {
        AsyncJobService jobService = mock(AsyncJobService.class);
        KnowledgeFacade knowledgeFacade = mock(KnowledgeFacade.class);
        RagEvaluationFacade ragEvaluationFacade = mock(RagEvaluationFacade.class);
        when(jobService.failStaleJobs(Duration.ofMinutes(60))).thenReturn(1);
        StaleJobRecovery recovery = new StaleJobRecovery(jobService, knowledgeFacade, ragEvaluationFacade, 10);

        recovery.sweepStaleJobs();

        verify(jobService).failStaleJobs(Duration.ofMinutes(60));
        verify(knowledgeFacade).failStaleIngestDocuments();
    }
}
