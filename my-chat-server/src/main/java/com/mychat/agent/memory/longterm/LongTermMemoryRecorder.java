package com.mychat.agent.memory.longterm;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.runtime.AgentRunListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Run 结束后写长期记忆：成功/失败计分 + 场景状态快照。
 * <p>单用户平台统一挂 default；任何写入异常只 WARN，不影响主链路。</p>
 */
@Component
@Order(120)
public class LongTermMemoryRecorder implements AgentRunListener {

    /** 单用户平台的固定用户键。 */
    public static final String DEFAULT_USER = "default";

    private static final Logger log = LoggerFactory.getLogger(LongTermMemoryRecorder.class);

    private final LongTermMemoryService service;
    private final ObjectMapper objectMapper;

    /** 注入长期记忆服务与 JSON 序列化。 */
    public LongTermMemoryRecorder(LongTermMemoryService service, ObjectMapper objectMapper) {
        this.service = service;
        this.objectMapper = objectMapper;
    }

    /** Run 开始：无需处理。 */
    @Override
    public void onRunStarted(AgentRunRequest request, AgentScenarioProfile profile) {
    }

    /** Run 结束：记一条表现分与场景状态。 */
    @Override
    public void onRunCompleted(AgentRunRequest request, AgentRunResult result) {
        try {
            String scenario = request.context().scenarioId().name();
            String runId = request.context().runId();
            boolean success = result != null && result.status() == AgentRunResult.Status.SUCCEEDED;
            BigDecimal score = BigDecimal.valueOf(success ? 1.0 : 0.0);
            Map<String, Object> metrics = new LinkedHashMap<>();
            metrics.put("status", result == null ? "UNKNOWN" : result.status().name());
            metrics.put("failureCode", result == null ? "" : text(result.metrics().get("failureCode")));
            metrics.put("steps", result == null ? 0 : result.steps().size());
            metrics.put("tokenUsage", result == null ? 0 : number(result.metrics().get("tokenUsage")));
            service.recordPerformance(DEFAULT_USER, scenario, runId, score,
                    objectMapper.writeValueAsString(metrics));

            Map<String, Object> state = new LinkedHashMap<>();
            state.put("lastRunId", runId);
            state.put("lastStatus", metrics.get("status"));
            state.put("lastTokenUsage", metrics.get("tokenUsage"));
            service.upsertState(DEFAULT_USER, scenario, objectMapper.writeValueAsString(state));
        } catch (RuntimeException | com.fasterxml.jackson.core.JsonProcessingException exception) {
            log.warn("长期记忆写回失败（不影响主链路）: {}", exception.getMessage());
        }
    }

    /** 安全取字符串。 */
    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    /** 安全取数字。 */
    private static int number(Object value) {
        return value instanceof Number number ? number.intValue() : 0;
    }
}
