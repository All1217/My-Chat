package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentScenarioProfile;

import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Profile 字段消费清单：区分"有运行时消费者"与"已登记待清理"。 */
public final class ScenarioFieldUsage {

    /** 有运行时消费者的字段。 */
    private static final Set<String> USED_FIELDS = Set.of(
            "scenarioId", "version", "allowedActions", "allowedTools",
            "maxSteps", "maxToolCalls", "answerPolicy", "workflowStrategy",
            "qualityPolicy", "systemConstraint", "plannerGuidance", "finalOutputLimit", "meta");

    /** 已声明但当前无消费者的字段；删除或接通前必须同时改这里与审计。 */
    private static final Set<String> DECLARED_UNUSED_FIELDS = Set.of(
            "outputType", "memoryPolicy", "contextPolicy");

    /** 工具类不实例化。 */
    private ScenarioFieldUsage() {
    }

    /** 有运行时消费者的字段名。 */
    public static Set<String> usedFields() {
        return USED_FIELDS;
    }

    /** 已登记待清理的字段名。 */
    public static Set<String> declaredUnusedFields() {
        return DECLARED_UNUSED_FIELDS;
    }

    /** 返回字段清单与 record 组件的双向差；空表示审计通过。 */
    public static List<String> audit() {
        Set<String> components = new HashSet<>();
        for (RecordComponent component : AgentScenarioProfile.class.getRecordComponents()) {
            components.add(component.getName());
        }
        return diff(components);
    }

    /** 双向比对：组件未登记、登记项已无对应组件都会返回。 */
    static List<String> diff(Set<String> components) {
        List<String> problems = new ArrayList<>();
        for (String name : components) {
            if (!USED_FIELDS.contains(name) && !DECLARED_UNUSED_FIELDS.contains(name)) {
                problems.add("unregistered:" + name);
            }
        }
        for (String name : USED_FIELDS) {
            if (!components.contains(name)) {
                problems.add("missing:" + name);
            }
        }
        for (String name : DECLARED_UNUSED_FIELDS) {
            if (!components.contains(name)) {
                problems.add("missing:" + name);
            }
        }
        return problems;
    }
}
