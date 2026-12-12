package com.mychat.agent.persistence;

import com.mychat.mapper.AgentRunMapper;
import org.junit.jupiter.api.Test;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 启动回收：遗留 RUNNING 标记为 INTERRUPTED。 */
class StaleRunRecoveryTest {

    private final AgentRunMapper mapper = mock(AgentRunMapper.class);

    /** 有遗留运行时调用回收更新。 */
    @Test
    void shouldMarkRunningRunsInterrupted() {
        when(mapper.update(any(), any())).thenReturn(2);

        new StaleRunRecovery(mapper).recover();

        verify(mapper).update(any(), any());
    }
}
