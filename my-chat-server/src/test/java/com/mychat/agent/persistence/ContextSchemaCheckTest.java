package com.mychat.agent.persistence;

import com.mychat.mapper.AgentArtifactMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 启动自检：证据表缺失时显式失败。 */
class ContextSchemaCheckTest {

    private final AgentArtifactMapper mapper = mock(AgentArtifactMapper.class);

    /** 表可读时通过。 */
    @Test
    void shouldPassWhenTableAvailable() {
        when(mapper.selectCount(null)).thenReturn(0L);

        assertThatCode(new ContextSchemaCheck(mapper)::verify).doesNotThrowAnyException();
    }

    /** 表缺失时抛错终止启动。 */
    @Test
    void shouldFailWhenTableMissing() {
        when(mapper.selectCount(null)).thenThrow(new RuntimeException("relation does not exist"));

        assertThatThrownBy(new ContextSchemaCheck(mapper)::verify)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("agent_artifact");
    }
}
