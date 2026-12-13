package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentScenarioProfile;
import org.junit.jupiter.api.Test;

import java.lang.reflect.RecordComponent;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** Profile 字段审计：已使用字段与登记待清理字段必须覆盖全部 record 组件。 */
class ScenarioFieldUsageTest {

    /** 三个已知无消费者字段必须被显式登记，且没有新的漏网字段。 */
    @Test
    void shouldCoverEveryRecordComponent() {
        Set<String> components = new HashSet<>();
        for (RecordComponent component : AgentScenarioProfile.class.getRecordComponents()) {
            components.add(component.getName());
        }
        Set<String> known = new HashSet<>(ScenarioFieldUsage.usedFields());
        known.addAll(ScenarioFieldUsage.declaredUnusedFields());

        assertThat(components).isEqualTo(known);
        assertThat(ScenarioFieldUsage.audit()).isEmpty();
    }

    /** 未接线字段必须标 @Deprecated，提醒调用方不要依赖。 */
    @Test
    void shouldDeprecateDeclaredUnusedFields() throws Exception {
        assertThat(ScenarioFieldUsage.declaredUnusedFields())
                .containsExactlyInAnyOrder("outputType", "memoryPolicy", "contextPolicy");

        for (String name : ScenarioFieldUsage.declaredUnusedFields()) {
            assertThat(AgentScenarioProfile.class.getMethod(name).isAnnotationPresent(Deprecated.class))
                    .as(name + " 应标记 @Deprecated")
                    .isTrue();
        }
    }

    /** 已使用字段数量固定为 13，防止误把新字段登记成"已使用"（meta 是元认知的运行时消费者）。 */
    @Test
    void shouldKeepUsedFieldCountStable() {
        assertThat(ScenarioFieldUsage.usedFields()).hasSize(13);
        assertThat(ScenarioFieldUsage.declaredUnusedFields()).hasSize(3);
    }

    /** 字段清单漂移双向可查：组件缺登记与名单遗留都会被抓到。 */
    @Test
    void shouldDetectDriftInBothDirections() {
        assertThat(ScenarioFieldUsage.diff(Set.of("scenarioId", "ghost")))
                .anyMatch(problem -> problem.contains("ghost"))
                .anyMatch(problem -> problem.contains("allowedActions"));
    }
}
