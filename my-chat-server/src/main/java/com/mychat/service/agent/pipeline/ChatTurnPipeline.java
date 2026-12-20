package com.mychat.service.agent.pipeline;

import com.mychat.agent.api.AgentScenarioId;
import com.mychat.service.agent.pipeline.stage.AssembleContextStage;
import com.mychat.service.agent.pipeline.stage.DirectFinalAnswerStage;
import com.mychat.service.agent.pipeline.stage.EmitRouteStage;
import com.mychat.service.agent.pipeline.stage.LoadDialogueContextStage;
import com.mychat.service.agent.pipeline.stage.OrchestrateStage;
import com.mychat.service.agent.pipeline.stage.QualityLoopStage;
import com.mychat.service.agent.pipeline.stage.StreamFinalAnswerStage;
import com.mychat.utils.ChatStreamEventWriter;
import com.mychat.utils.NdjsonStreamSupport;
import com.mychat.utils.TurnStreamContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;

/**
 * 主聊天 NDJSON 管道：按显式顺序串行执行 Stage，收尾交给 Finalizer。
 * <p>
 * 主聊天六站保持不变；角色扮演走「emit_route → load_dialogue → assemble_context →
 * orchestrate → direct_final」五站，跳过质量环与主聊天润色。
 */
@Slf4j
@Service
public class ChatTurnPipeline {

    private final List<ChatTurnStage> stages;
    private final List<ChatTurnStage> roleplayStages;
    private final ChatTurnFinalizer finalizer;
    private final ChatStreamEventWriter eventWriter;

    /** 兼容既有测试：使用默认直出阶段。 */
    public ChatTurnPipeline(
            EmitRouteStage emitRouteStage,
            LoadDialogueContextStage loadDialogueContextStage,
            AssembleContextStage assembleContextStage,
            OrchestrateStage orchestrateStage,
            StreamFinalAnswerStage streamFinalAnswerStage,
            QualityLoopStage qualityLoopStage,
            ChatTurnFinalizer finalizer,
            ChatStreamEventWriter eventWriter) {
        this(emitRouteStage, loadDialogueContextStage, assembleContextStage, orchestrateStage,
                streamFinalAnswerStage, qualityLoopStage, finalizer, eventWriter,
                new DirectFinalAnswerStage());
    }

    /** 生产装配：额外注入角色扮演直出阶段。 */
    @Autowired
    public ChatTurnPipeline(
            EmitRouteStage emitRouteStage,
            LoadDialogueContextStage loadDialogueContextStage,
            AssembleContextStage assembleContextStage,
            OrchestrateStage orchestrateStage,
            StreamFinalAnswerStage streamFinalAnswerStage,
            QualityLoopStage qualityLoopStage,
            ChatTurnFinalizer finalizer,
            ChatStreamEventWriter eventWriter,
            DirectFinalAnswerStage directFinalAnswerStage) {
        // 注册顺序即执行顺序；比 @Order 扫描更可读
        this.stages = List.of(
                emitRouteStage,
                loadDialogueContextStage,
                assembleContextStage,
                orchestrateStage,
                streamFinalAnswerStage,
                qualityLoopStage);
        this.roleplayStages = List.of(
                emitRouteStage,
                loadDialogueContextStage,
                assembleContextStage,
                orchestrateStage,
                directFinalAnswerStage);
        this.finalizer = finalizer;
        this.eventWriter = eventWriter;
    }

    /**
     * 主路：route → 读上下文 → 编排 → text_delta → 可选质量环 → Finalizer 落库。
     */
    public Flux<String> streamOrchestrate(
            String agentInput,
            String memoryUserText,
            String originalPrompt,
            String chatId,
            String kbId,
            boolean qualityLoop,
            String criteria) {
        ChatTurnContext ctx = ChatTurnContext.open(
                agentInput, memoryUserText, originalPrompt, chatId, kbId, qualityLoop, criteria);
        return drive(ctx, stages);
    }

    /**
     * 角色扮演路：route → 读上下文 → 角色装配 → 编排 → 直出，不跑质量环与主聊天润色。
     */
    public Flux<String> streamRoleplay(
            String agentInput,
            String memoryUserText,
            String originalPrompt,
            String chatId) {
        return streamRoleplay(agentInput, memoryUserText, originalPrompt, chatId, List.of());
    }

    /** 角色扮演路（可附加回合级 Stage，例如角色主动结束判定）。 */
    public Flux<String> streamRoleplay(
            String agentInput,
            String memoryUserText,
            String originalPrompt,
            String chatId,
            List<ChatTurnStage> extraStages) {
        ChatTurnContext ctx = ChatTurnContext.openFor(
                AgentScenarioId.ROLEPLAY, agentInput, memoryUserText, originalPrompt,
                chatId, null, false, null);
        List<ChatTurnStage> selected = new java.util.ArrayList<>(roleplayStages);
        if (extraStages != null) {
            selected.addAll(extraStages);
        }
        return drive(ctx, selected);
    }

    /** 抽出驱动逻辑，主聊天与角色扮演共用 sink / Finalizer。 */
    private Flux<String> drive(ChatTurnContext ctx, List<ChatTurnStage> selectedStages) {
        // 在订阅线程打开流上下文，靠 Reactor 自动传播带到 boundedElastic / Netty 线程；
        // 收尾按引用关闭（doFinally 与开启可能不同线程），再走 Finalizer 落库。
        Mono<Void> drive = Mono.defer(() -> {
            TurnStreamContext context = TurnStreamContext.open(ctx.getTurnId(), ctx.getSeq(),
                    event -> ChatTurnEmitter.emit(ctx, event), ctx.getAccumulated());
            return Flux.fromIterable(selectedStages)
                    .concatMap(stage -> stage.execute(ctx)
                            .doOnSubscribe(s -> log.debug(
                                    "阶段开始 name={} turnId={}", stage.name(), ctx.getTurnId())))
                    .then()
                    .doOnError(e -> ChatTurnEmitter.emitError(ctx, e))
                    .doFinally(signal -> {
                        context.closeThis();
                        TurnStreamContext.close();
                        finalizer.finalizeTurn(ctx, signal);
                    });
        });
        return NdjsonStreamSupport.mergeNdjson(ctx.getSink(), drive, eventWriter);
    }

    /**
     * 成功路径阶段短名，便于单测核对注册顺序。
     */
    List<String> stageNames() {
        return stages.stream().map(ChatTurnStage::name).toList();
    }
}
