package com.mychat.agent.meta;

import com.mychat.entity.po.AgentMetaPolicy;
import com.mychat.mapper.AgentMetaPolicyMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 首次启动写入一条 ACTIVE 权重策略；已存在则跳过。
 * <p>
 * 业务种子数据走 Runner 而不是迁移脚本（见 AGENTS.md 的 Flyway 规则）。
 */
@Component
public class AgentMetaPolicySeedRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AgentMetaPolicySeedRunner.class);
    /** 默认种子的场景。 */
    private static final String SEED_SCENARIO = "PAPER_TRADER";

    private final AgentMetaPolicyMapper mapper;

    /** 注入策略 Mapper。 */
    public AgentMetaPolicySeedRunner(AgentMetaPolicyMapper mapper) {
        this.mapper = mapper;
    }

    /** 启动时确保默认策略存在。 */
    @Override
    public void run(ApplicationArguments args) {
        try {
            if (mapper.findActive(SEED_SCENARIO) != null) {
                return;
            }
            AgentMetaPolicy row = new AgentMetaPolicy();
            row.setId(UUID.randomUUID().toString());
            row.setScenario(SEED_SCENARIO);
            row.setVersion(1);
            row.setStatus("ACTIVE");
            row.setWeights(weights());
            row.setThresholds(thresholds());
            row.setCalibration(Map.of());
            row.setPromotedBy("seed");
            row.setPromotedAt(LocalDateTime.now());
            row.setCreatedAt(LocalDateTime.now());
            row.setUpdatedAt(LocalDateTime.now());
            mapper.insert(row);
            log.info("agent_meta_policy 默认策略已写入 scenario={}", SEED_SCENARIO);
        } catch (RuntimeException exception) {
            // 表未就绪时不影响启动，元认知会自动退回内置默认权重
            log.warn("agent_meta_policy seed 跳过: {}", exception.getMessage());
        }
    }

    /** 与 StopScorePolicy.defaults() 对齐的初始权重。 */
    private static Map<String, Object> weights() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("evidence", 0.30);
        map.put("plan", 0.20);
        map.put("confidence", 0.20);
        map.put("budget", 0.15);
        map.put("stall", 0.10);
        map.put("gap", 0.05);
        return map;
    }

    /** 与 StopScorePolicy.defaults() 对齐的初始阈值。 */
    private static Map<String, Object> thresholds() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("finish", 0.60);
        map.put("cut", 0.75);
        return map;
    }
}
