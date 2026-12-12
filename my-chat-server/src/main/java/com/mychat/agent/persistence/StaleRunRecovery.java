package com.mychat.agent.persistence;

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.mychat.entity.po.AgentRun;
import com.mychat.mapper.AgentRunMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 单实例启动时回收上次进程中断留下的 RUNNING 运行，避免监控/前端永远停在执行中。
 * <p>只改状态与错误信息，不伪造步骤与证据；需要续跑的任务仍由用户重新发起。</p>
 */
@Component
public class StaleRunRecovery {

    private static final Logger log = LoggerFactory.getLogger(StaleRunRecovery.class);

    private final AgentRunMapper runMapper;

    /** 注入 Run Mapper。 */
    public StaleRunRecovery(AgentRunMapper runMapper) {
        this.runMapper = runMapper;
    }

    /** 应用就绪后把遗留 RUNNING 标记为 INTERRUPTED 失败。 */
    @EventListener(ApplicationReadyEvent.class)
    public void recover() {
        int recovered = runMapper.update(null, new UpdateWrapper<AgentRun>()
                .eq("status", "RUNNING")
                .set("status", "FAILED")
                .set("failure_code", "INTERRUPTED")
                .set("error_message", "进程重启中断，未自动恢复；请重新发起")
                .set("updated_at", LocalDateTime.now()));
        if (recovered > 0) {
            log.warn("启动回收：{} 个未结束的 RUNNING Run 已标记为 INTERRUPTED", recovered);
        }
    }
}
