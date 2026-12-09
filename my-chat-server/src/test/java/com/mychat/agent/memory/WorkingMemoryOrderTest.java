package com.mychat.agent.memory;

import com.mychat.agent.persistence.PersistentAgentRunListener;
import org.junit.jupiter.api.Test;
import org.springframework.core.annotation.Order;

import static org.assertj.core.api.Assertions.assertThat;

/** 监听器顺序契约：run 行先落库，工作记忆再写，避免 FK 失败。 */
class WorkingMemoryOrderTest {

    /** 持久化监听器必须早于记忆记录器。 */
    @Test
    void shouldRunAfterPersistenceListener() {
        int persistence = order(PersistentAgentRunListener.class);
        int memory = order(WorkingMemoryRecorder.class);

        assertThat(persistence).isLessThan(memory);
    }

    /** 读取 @Order；缺失视为最低优先级。 */
    private static int order(Class<?> type) {
        Order order = type.getAnnotation(Order.class);
        return order == null ? Integer.MAX_VALUE : order.value();
    }
}
