package com.mychat.agent.trace;

import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.runtime.AgentRunListener;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** 发布 Agent token、耗时、成功率、工具错误率、预算耗尽与失败码指标。 */
@Component
public class AgentRuntimeMetricsListener implements AgentRunListener, AgentTraceListener {

    private final MeterRegistry meterRegistry;
    private final Map<String, Long> startedAt = new ConcurrentHashMap<>();

    /** 注入 Micrometer 指标注册表。 */
    public AgentRuntimeMetricsListener(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    /** 记录 Run 开始时间。 */
    @Override
    public void onRunStarted(AgentRunRequest request, AgentScenarioProfile profile) {
        startedAt.put(request.context().runId(), System.nanoTime());
    }

    /** 记录动作失败，供工具错误率计算。 */
    @Override
    public void onStepCompleted(AgentRunRequest request, AgentStepResult result) {
        if (result.status() == AgentStepResult.Status.FAILED) {
            Counter.builder("agent.runtime.tool.errors")
                    .tag("scenario", request.context().scenarioId().name())
                    .tag("action", result.actionId())
                    .register(meterRegistry)
                    .increment();
        }
    }

    /** 记录 Run 终态、耗时、token 与预算耗尽次数。 */
    @Override
    public void onRunCompleted(AgentRunRequest request, AgentRunResult result) {
        String scenario = request.context().scenarioId().name();
        Counter.builder("agent.runtime.runs")
                .tag("scenario", scenario)
                .tag("status", result.status().name())
                .register(meterRegistry)
                .increment();
        long started = startedAt.getOrDefault(
                request.context().runId(), System.nanoTime());
        Timer.builder("agent.runtime.duration")
                .tag("scenario", scenario)
                .register(meterRegistry)
                .record(Duration.ofNanos(Math.max(0L, System.nanoTime() - started)));
        DistributionSummary.builder("agent.runtime.tokens")
                .tag("scenario", scenario)
                .register(meterRegistry)
                .record(number(result.metrics().get("tokenUsage")));
        if (result.status() == AgentRunResult.Status.BUDGET_EXHAUSTED) {
            Counter.builder("agent.runtime.budget.exhausted")
                    .tag("scenario", scenario)
                    .register(meterRegistry)
                    .increment();
        }
        // 终止原因按契约枚举计数；degraded 只在本轮实际产出降级答复时 +1。
        String failureCode = text(result.metrics().get("failureCode"));
        if (!failureCode.isBlank()) {
            Counter.builder("agent.runtime.terminations")
                    .tag("scenario", scenario)
                    .tag("code", failureCode)
                    .register(meterRegistry)
                    .increment();
        }
        if (Boolean.TRUE.equals(result.metrics().get("degraded")) && !failureCode.isBlank()) {
            recordDegraded(scenario, failureCode);
        }
        startedAt.remove(request.context().runId());
    }

    /** 主链路在 Runtime 落库后补写降级标记时，同步补记指标。 */
    public void recordDegraded(String scenario, String code) {
        if (code == null || code.isBlank()) {
            return;
        }
        Counter.builder("agent.runtime.degraded")
                .tag("scenario", scenario == null || scenario.isBlank() ? "UNKNOWN" : scenario)
                .tag("code", code)
                .register(meterRegistry)
                .increment();
    }

    /** GUARDRAIL 计数 + 工作集字符/节省指标。 */
    @Override
    public void onTrace(AgentTraceEvent event) {
        if (event.type() == AgentTraceEvent.Type.MODEL
                && event.metadata().get("memoryMode") != null) {
            recordMemory(event);
            return;
        }
        if (event.type() != AgentTraceEvent.Type.GUARDRAIL) {
            return;
        }
        String scenario = text(event.metadata().get("scenario"));
        String rule = text(event.metadata().get("rule"));
        Counter.builder("agent.runtime.guardrail")
                .tag("scenario", scenario.isBlank() ? "UNKNOWN" : scenario)
                .tag("rule", rule.isBlank() ? "UNKNOWN" : rule)
                .register(meterRegistry)
                .increment();
    }

    /** 一次 MODEL span 记 prompt 字符与节省量；shadow 也会记，便于反事实对比。 */
    private void recordMemory(AgentTraceEvent event) {
        String scenario = text(event.metadata().get("scenario"));
        String mode = text(event.metadata().get("memoryMode"));
        double chars = number(event.metadata().get("plannerChars"));
        DistributionSummary.builder("agent.runtime.context.chars")
                .tag("scenario", scenario.isBlank() ? "UNKNOWN" : scenario)
                .tag("mode", mode.isBlank() ? "UNKNOWN" : mode)
                .register(meterRegistry)
                .record(chars);
        double saved = number(event.metadata().get("plannerLegacyChars"))
                - number(event.metadata().get("plannerWorkingChars"));
        if (saved > 0) {
            Counter.builder("agent.runtime.context.saved")
                    .tag("scenario", scenario.isBlank() ? "UNKNOWN" : scenario)
                    .tag("mode", mode.isBlank() ? "UNKNOWN" : mode)
                    .register(meterRegistry)
                    .increment(saved);
        }
        // token 口径：有 plannerTokens 时记使用量与预算占比
        if (event.metadata().get("plannerTokens") != null) {
            double tokens = number(event.metadata().get("plannerTokens"));
            DistributionSummary.builder("agent.context.tokens")
                    .tag("scenario", scenario.isBlank() ? "UNKNOWN" : scenario)
                    .tag("mode", mode.isBlank() ? "UNKNOWN" : mode)
                    .register(meterRegistry)
                    .record(tokens);
            double budget = number(event.metadata().get("plannerTokenBudget"));
            if (budget > 0) {
                DistributionSummary.builder("agent.context.tokens.ratio")
                        .tag("scenario", scenario.isBlank() ? "UNKNOWN" : scenario)
                        .register(meterRegistry)
                        .record(tokens / budget);
            }
        }
    }

    /** 安全读取指标数值。 */
    private double number(Object value) {
        return value instanceof Number number ? Math.max(0D, number.doubleValue()) : 0D;
    }

    /** 安全读取文本。 */
    private String text(Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}
