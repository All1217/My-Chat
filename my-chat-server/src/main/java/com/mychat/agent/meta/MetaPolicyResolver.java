package com.mychat.agent.meta;

import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.config.AgentMetaProperties;
import org.springframework.stereotype.Component;

/** 判断某场景这一轮是否进入元认知路径，以及是否真裁决。 */
@Component
public class MetaPolicyResolver {

    private final AgentMetaProperties properties;

    /** 注入全局开关配置。 */
    public MetaPolicyResolver(AgentMetaProperties properties) {
        this.properties = properties;
    }

    /** 全局开关 + 白名单 + Profile 声明三者同时满足才算启用。 */
    public boolean active(AgentScenarioProfile profile) {
        if (!properties.isEnabled() || profile == null || profile.meta() == null
                || !profile.meta().enabled()) {
            return false;
        }
        var whitelist = properties.getScenarios();
        return whitelist == null || whitelist.isEmpty()
                || whitelist.contains(profile.scenarioId().name());
    }

    /** 是否真裁决；全局或场景任一为 shadow 都只记录。 */
    public boolean adjudicating(AgentScenarioProfile profile) {
        return active(profile)
                && "active".equalsIgnoreCase(properties.getMode())
                && profile.meta().adjudicating();
    }
}
