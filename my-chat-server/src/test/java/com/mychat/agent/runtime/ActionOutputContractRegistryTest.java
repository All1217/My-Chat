package com.mychat.agent.runtime;

import com.mychat.agent.api.ActionOutputContract;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.api.ContractVerdict;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 动作输出契约注册表：无契约原样返回，有契约写 metadata。 */
class ActionOutputContractRegistryTest {

    /** 通过/不通过都写入 step metadata。 */
    @Test
    void shouldAnnotateStepWithContractVerdict() {
        ActionOutputContract contract = new ActionOutputContract() {
            /** 只约束 review。 */
            @Override
            public String actionId() {
                return "review";
            }

            /** 固定通过 2 条。 */
            @Override
            public ContractVerdict verify(AgentStepResult step) {
                return ContractVerdict.passed(2);
            }
        };
        ActionOutputContractRegistry registry =
                new ActionOutputContractRegistry(List.of(contract));
        AgentStepResult original = new AgentStepResult(
                1, "review", AgentStepResult.Status.SUCCEEDED, "{}", null, Map.of());

        AgentStepResult annotated = registry.apply(original);

        assertThat(annotated.metadata()).containsEntry("outputContract", "PASSED");
        assertThat(annotated.metadata()).containsEntry("decisionCount", 2);
        assertThat(original.metadata()).isEmpty();
    }

    /** 未注册动作不改变 step。 */
    @Test
    void shouldKeepStepWhenNoContract() {
        ActionOutputContractRegistry registry =
                new ActionOutputContractRegistry(List.of());
        AgentStepResult original = new AgentStepResult(
                1, "other", AgentStepResult.Status.SUCCEEDED, "ok", null, Map.of());

        assertThat(registry.apply(original)).isSameAs(original);
    }
}
