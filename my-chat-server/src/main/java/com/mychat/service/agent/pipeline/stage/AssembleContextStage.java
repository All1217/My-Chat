package com.mychat.service.agent.pipeline.stage;

import com.mychat.agent.api.AgentScenarioId;
import com.mychat.service.agent.context.MainChatContextAssembler;
import com.mychat.service.agent.pipeline.ChatTurnContext;
import com.mychat.service.agent.pipeline.ChatTurnStage;
import com.mychat.service.agent.pipeline.TurnContextAssembler;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;

/** 按场景装配上下文：主聊天沿用原装配器，角色扮演走 app 包装配器。 */
@Slf4j
@Component
public class AssembleContextStage implements ChatTurnStage {

    private final List<TurnContextAssembler> assemblers;

    /** 兼容既有测试：只提供主聊天装配器。 */
    public AssembleContextStage(MainChatContextAssembler assembler) {
        this(List.of(assembler));
    }

    /** 生产装配：按 scenarioId 选择。 */
    @Autowired
    public AssembleContextStage(List<TurnContextAssembler> assemblers) {
        this.assemblers = assemblers == null ? List.of() : List.copyOf(assemblers);
    }

    /** 阶段短名。 */
    @Override
    public String name() {
        return "assemble_context";
    }

    /** 装配并保存正式 ContextBundle。 */
    @Override
    public Mono<Void> execute(ChatTurnContext ctx) {
        return Mono.fromRunnable(() -> {
            TurnContextAssembler assembler = select(ctx.getScenarioId());
            MainChatContextAssembler.Assembly assembly = assembler.assemble(ctx);
            ctx.setRunContext(assembly.runContext());
            ctx.setContextBundle(assembly.bundle());
            ctx.setRenderedContext(assembly.renderedPrompt());
            ctx.setContextTokens(assembly.contextTokens());
            ctx.setContextTokenBudget(assembly.contextTokenBudget());
            ctx.setContextUsage(assembly.usage());
            log.debug("ContextBundle turnId={} scenario={} fingerprint={}",
                    ctx.getTurnId(), ctx.getScenarioId(), assembly.bundle().fingerprint());
        });
    }

    /** 按场景选装配器；未注册场景回退主聊天，保证旧路径行为不变。 */
    private TurnContextAssembler select(AgentScenarioId scenarioId) {
        return assemblers.stream()
                .filter(assembler -> assembler.scenarioId() == scenarioId)
                .findFirst()
                .orElseGet(() -> assemblers.stream()
                        .filter(assembler -> assembler.scenarioId() == AgentScenarioId.MAIN_CHAT)
                        .findFirst()
                        .orElseThrow(() -> new IllegalStateException("缺少 MAIN_CHAT 上下文装配器")));
    }
}
