package com.mychat.agent.runtime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.List;

/** 启动期字段审计：新增 Profile 字段时必须同时给出消费者或登记为待清理。 */
@Component
public class ScenarioFieldAudit {

    private static final Logger log = LoggerFactory.getLogger(ScenarioFieldAudit.class);

    /** 校验字段清单完整，并打印一行审计结果。 */
    public ScenarioFieldAudit() {
        List<String> unknown = ScenarioFieldUsage.audit();
        if (!unknown.isEmpty()) {
            throw new IllegalStateException(
                    "以下 AgentScenarioProfile 字段既无消费者也未登记为待清理: " + unknown);
        }
        log.info("scenario profile fields: {} used, {} declared-unused {}",
                ScenarioFieldUsage.usedFields().size(),
                ScenarioFieldUsage.declaredUnusedFields().size(),
                ScenarioFieldUsage.declaredUnusedFields());
    }
}
