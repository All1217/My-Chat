package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentScenarioProfile;

import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Profile 字段消费清单：区分"有运行时消费者"与"已登记待清理"。 */
public final class ScenarioFieldUsage {

    /** 有运行时消费者的字段。 */
    private static final Set<String> USED_FIELDS = Set.of(
            "scenarioId", "version", "allowedActions", "allowedTools",
            "maxSteps", "maxToolCalls", "answerPolicy", "workflowStrategy",
            "qualityPolicy", "systemConstraint", "plannerGuidance", "finalOutputLimit");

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

    /** 返回既未使用也未登记的字段；空表示审计通过。 */
    public static List<String> audit() {
        List<String> unknown = new ArrayList<>();
        for (RecordComponent component : AgentScenarioProfile.class.getRecordComponents()) {
            String name = component.getName();
            if (!USED_FIELDS.contains(name) && !DECLARED_UNUSED_FIELDS.contains(name)) {
                unknown.add(name);
            }
        }
        return unknown;
    }
}
