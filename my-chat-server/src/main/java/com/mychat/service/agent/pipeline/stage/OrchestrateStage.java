package com.mychat.service.agent.pipeline.stage;

import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.persistence.AgentRunRepository;
import com.mychat.agent.trace.AgentRuntimeMetricsListener;
import com.mychat.service.agent.DegradedAnswerRenderer;
import com.mychat.service.agent.MainChatRuntimeService;
import com.mychat.service.agent.pipeline.ChatTurnContext;
import com.mychat.service.agent.pipeline.ChatTurnStage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * 调用正式 MAIN_CHAT Runtime，并把结果写入回合上下文。
 *
 * <p>非成功终态：可降级失败产出确定性短文案，其余保持原有报错行为。
 */
@Slf4j
@Component
public class OrchestrateStage implements ChatTurnStage {

    private final MainChatRuntimeService mainChatRuntimeService;
    private final DegradedAnswerRenderer degradedAnswerRenderer;
    private final AgentRunRepository agentRunRepository;
    private final AgentRuntimeMetricsListener runtimeMetrics;

    /** 兼容既有测试/调用方：无降级渲染、持久化补写与指标。 */
    public OrchestrateStage(MainChatRuntimeService mainChatRuntimeService) {
        this(mainChatRuntimeService, new DegradedAnswerRenderer(), null, null);
    }

    /** 注入主聊天 Runtime、降级渲染器、运行仓库补写入口与指标监听器。 */
    @Autowired
    public OrchestrateStage(MainChatRuntimeService mainChatRuntimeService,
                            DegradedAnswerRenderer degradedAnswerRenderer,
                            AgentRunRepository agentRunRepository,
                            AgentRuntimeMetricsListener runtimeMetrics) {
        this.mainChatRuntimeService = mainChatRuntimeService;
        this.degradedAnswerRenderer = degradedAnswerRenderer;
        this.agentRunRepository = agentRunRepository;
        this.runtimeMetrics = runtimeMetrics;
    }

    /**
     * 阶段短名。
     */
    @Override
    public String name() {
        return "orchestrate";
    }

    /**
     * 在 boundedElastic 上跑同步编排循环，结果写入 ctx。
     */
    @Override
    public Mono<Void> execute(ChatTurnContext ctx) {
        return Mono.fromCallable(() -> mainChatRuntimeService.run(ctx))
                .subscribeOn(Schedulers.boundedElastic())
                .doOnNext(result -> {
                    ctx.setAgentRunResult(result);
                    if (result.status() == AgentRunResult.Status.SUCCEEDED) {
                        return;
                    }
                    // 可降级失败：用规则模板交代「做了什么、为什么停、下一步」，不再抛成 0 字回合。
                    String degraded = degradedAnswerRenderer.render(result);
                    if (degraded.isBlank()) {
                        throw new IllegalStateException(
                                "MAIN_CHAT Runtime 结束状态: " + result.status()
                                        + " " + result.errorMessage());
                    }
                    AgentRunResult delivered = result
                            .withOutput(degraded)
                            .withMetric("degraded", true);
                    ctx.setAgentRunResult(delivered);
                    markDegraded(delivered);
                })
                .then();
    }

    /** 补写 agent_run.degraded 与用户可见摘要；失败只告警，不影响已生成的降级答复。 */
    private void markDegraded(AgentRunResult result) {
        Object value = result.metrics().get("runId");
        String runId = value == null ? "" : String.valueOf(value);
        if (agentRunRepository != null && StringUtils.hasText(runId)) {
            try {
                agentRunRepository.markDegraded(runId, result.output());
            } catch (Exception exception) {
                log.warn("降级回合补写 agent_run.degraded 失败 runId={}", runId, exception);
            }
        }
        if (runtimeMetrics != null) {
            runtimeMetrics.recordDegraded(
                    text(result.metrics().get("scenario")),
                    text(result.metrics().get("failureCode")));
        }
    }

    /** 安全转文本。 */
    private String text(Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}
