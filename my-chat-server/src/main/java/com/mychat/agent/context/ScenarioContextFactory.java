package com.mychat.agent.context;

import com.mychat.agent.api.AgentScenarioProfile;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Map;

/** 为 Phase 5 场景构建互相隔离的最小 Context 文本。 */
@Component
public class ScenarioContextFactory {

    /** 渲染 Profile、场景规则、rubric 和用户输入。 */
    public String render(
            AgentScenarioProfile profile,
            String input,
            String rubric,
            Map<String, Object> attributes) {
        StringBuilder text = new StringBuilder()
                .append("【场景】").append(profile.scenarioId()).append('\n')
                .append("【上下文策略】").append(profile.contextPolicy()).append('\n')
                .append("【系统约束】")
                .append(constraintFor(profile))
                .append('\n');
        if (StringUtils.hasText(rubric)) {
            text.append("【评价标准】").append(rubric.trim()).append('\n');
        }
        if (attributes != null && !attributes.isEmpty()) {
            text.append("【结构化属性】").append(attributes).append('\n');
        }
        return text.append("【用户目标】").append(input).toString();
    }

    /** 只读 Profile 声明的约束；未声明时用通用默认句。 */
    private String constraintFor(AgentScenarioProfile profile) {
        String declared = profile.systemConstraint();
        return declared == null || declared.isBlank()
                ? "遵守 Profile 白名单。" : declared.trim();
    }
}
