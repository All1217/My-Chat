package com.mychat.agent.memory;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.mychat.config.AgentMemoryProperties;
import com.mychat.entity.po.AgentRunStep;
import com.mychat.mapper.AgentRunStepMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 用影子账本派生每场景工作集预算（p50×0.6），写进程内覆盖值。 */
@Component
public class MemoryBudgetDeriver {

    private static final Logger log = LoggerFactory.getLogger(MemoryBudgetDeriver.class);
    private static final int LOOKBACK_DAYS = 30;
    private static final int MIN_SAMPLES = 5;
    private static final int MIN_BUDGET = 1_200;
    private static final int MAX_BUDGET = 8_000;

    private final AgentRunStepMapper stepMapper;
    private final AgentMemoryProperties properties;

    /** 注入步骤账本与配置。 */
    public MemoryBudgetDeriver(AgentRunStepMapper stepMapper,
                               AgentMemoryProperties properties) {
        this.stepMapper = stepMapper;
        this.properties = properties;
    }

    /** 启动后派生一次；失败只告警，不阻塞启动。 */
    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        refresh();
    }

    /** 每日刷新；只读 agent_run_step，不写库。 */
    @Scheduled(cron = "0 0 4 * * *")
    public void refresh() {
        try {
            List<AgentRunStep> steps = stepMapper.selectList(
                    new LambdaQueryWrapper<AgentRunStep>()
                            .eq(AgentRunStep::getStepType, "MODEL")
                            .ge(AgentRunStep::getCreatedAt,
                                    LocalDateTime.now().minusDays(LOOKBACK_DAYS)));
            Map<String, List<Integer>> byScenario = new HashMap<>();
            for (AgentRunStep step : steps) {
                if (step.getMetadata() == null) {
                    continue;
                }
                Object mode = step.getMetadata().get("memoryMode");
                Object chars = step.getMetadata().get("plannerLegacyChars");
                Object scenario = step.getMetadata().get("scenario");
                if (mode == null || scenario == null || !(chars instanceof Number number)) {
                    continue;
                }
                if (!"shadow".equals(String.valueOf(mode))
                        && !"working-set".equals(String.valueOf(mode))) {
                    continue;
                }
                byScenario.computeIfAbsent(String.valueOf(scenario), key -> new ArrayList<>())
                        .add(Math.max(0, number.intValue()));
            }
            Map<String, Integer> derived = derive(byScenario);
            derived.forEach(properties::putDerivedBudget);
            if (!derived.isEmpty()) {
                log.info("工作集预算派生完成: {}", derived);
            }
        } catch (RuntimeException exception) {
            log.warn("工作集预算派生失败，沿用配置值: {}", exception.getMessage());
        }
    }

    /** 纯函数：每场景 legacy 字符 p50×0.6，样本不足不派生。 */
    static Map<String, Integer> derive(Map<String, List<Integer>> byScenario) {
        Map<String, Integer> out = new HashMap<>();
        if (byScenario == null) {
            return out;
        }
        for (Map.Entry<String, List<Integer>> entry : byScenario.entrySet()) {
            List<Integer> values = new ArrayList<>(entry.getValue());
            if (values.size() < MIN_SAMPLES) {
                continue;
            }
            values.sort(Comparator.naturalOrder());
            int p50 = values.get((values.size() - 1) / 2);
            int budget = (int) Math.round(p50 * 0.6);
            out.put(entry.getKey(), Math.max(MIN_BUDGET, Math.min(MAX_BUDGET, budget)));
        }
        return out;
    }
}
