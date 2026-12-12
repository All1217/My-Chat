package com.mychat.agent.persistence;

import com.mychat.mapper.AgentArtifactMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 启动自检：证据表不存在时显式失败，避免运行期静默丢证据（H6）。
 * <p>Flyway 在启动阶段已完成迁移，这里只做一次轻量 SELECT 验证。</p>
 */
@Component
public class ContextSchemaCheck {

    private static final Logger log = LoggerFactory.getLogger(ContextSchemaCheck.class);

    private final AgentArtifactMapper artifactMapper;

    /** 注入证据 Mapper。 */
    public ContextSchemaCheck(AgentArtifactMapper artifactMapper) {
        this.artifactMapper = artifactMapper;
    }

    /** 表缺失/不可读时抛异常终止启动，而不是让后续写入静默失败。 */
    @EventListener(ApplicationReadyEvent.class)
    public void verify() {
        try {
            artifactMapper.selectCount(null);
        } catch (RuntimeException exception) {
            log.error("上下文证据表自检失败：{}", exception.getMessage());
            throw new IllegalStateException(
                    "agent_artifact 表不可用，拒绝启动以避免运行期静默丢证据", exception);
        }
    }
}
