package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentStepResult;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** legacy 步骤渲染的逐字特征测试，防止工作集接入悄悄改变旧输出。 */
class LegacyStepFormatterTest {

    /** 两步输出与改造前 formatSteps 逐字一致。 */
    @Test
    void shouldKeepLegacyFormat() {
        AgentStepResult success = new AgentStepResult(1, "search",
                AgentStepResult.Status.SUCCEEDED, "abc", null, Map.of());
        AgentStepResult failed = new AgentStepResult(2, "file",
                AgentStepResult.Status.FAILED, "", "boom", Map.of());

        assertThat(LegacyStepFormatter.format(List.of(success, failed)))
                .isEqualTo("[1. search [SUCCEEDED] abc null, 2. file [FAILED]  boom]");
        assertThat(LegacyStepFormatter.format(List.of())).isEqualTo("无");
    }

    /** 长观察仍按 600 头部裁剪并追加旧标记。 */
    @Test
    void shouldClipAtSixHundred() {
        AgentStepResult step = new AgentStepResult(1, "search",
                AgentStepResult.Status.SUCCEEDED, "x".repeat(700), null, Map.of());

        String formatted = LegacyStepFormatter.format(List.of(step));

        assertThat(formatted).contains("x".repeat(600)).contains("...(truncated)");
        assertThat(formatted).doesNotContain("x".repeat(601));
    }
}
