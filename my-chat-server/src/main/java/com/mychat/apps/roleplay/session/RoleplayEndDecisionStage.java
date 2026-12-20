package com.mychat.apps.roleplay.session;

import com.mychat.apps.roleplay.entity.dto.RoleplayEndDecision;
import com.mychat.apps.roleplay.entity.po.RoleplaySession;
import com.mychat.service.agent.pipeline.ChatTurnContext;
import com.mychat.service.agent.pipeline.ChatTurnEmitter;
import com.mychat.service.agent.pipeline.ChatTurnStage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.time.Duration;
import java.util.Locale;
import java.util.Optional;

/**
 * 角色扮演回合收尾阶段：最终回复推送完毕后，调用结束判定器；
 * 命中则结束会话并推送 roleplay_end 事件，失败/超时 fail-open 不结束。
 */
@Slf4j
@Component
public class RoleplayEndDecisionStage implements ChatTurnStage {

    private final RoleplayConversationEndJudge judge;
    private final RoleplaySessionService sessionService;
    private final RoleplaySessionEndProperties properties;

    /** 注入结束判定器、会话服务与配置。 */
    public RoleplayEndDecisionStage(RoleplayConversationEndJudge judge,
                                    RoleplaySessionService sessionService,
                                    RoleplaySessionEndProperties properties) {
        this.judge = judge;
        this.sessionService = sessionService;
        this.properties = properties;
    }

    /** 阶段短名。 */
    @Override
    public String name() {
        return "roleplay_end_decision";
    }

    /** 最终回复后判定；命中则锁定会话并推送 roleplay_end。 */
    @Override
    public Mono<Void> execute(ChatTurnContext ctx) {
        if (!properties.isEnabled()) {
            return Mono.empty();
        }
        String sessionId = ctx.getChatId();
        RoleplaySession session;
        try {
            session = sessionService.require(sessionId);
        } catch (Exception exception) {
            return Mono.empty();
        }
        if (!"ACTIVE".equals(session.getStatus())) {
            return Mono.empty();
        }
        String reply = ctx.getAgentRunResult() == null ? null : ctx.getAgentRunResult().output();
        if (!StringUtils.hasText(reply)) {
            return Mono.empty();
        }
        int completed = session.getTurnCount() == null ? 0 : session.getTurnCount();
        boolean explicitFarewell = isExplicitFarewell(ctx.getOriginalPrompt());
        if (properties.getMinTurns() > 0 && completed + 1 < properties.getMinTurns()
                && !explicitFarewell) {
            return Mono.empty();
        }
        long timeoutSeconds = Math.max(3, properties.getJudgeTimeoutSeconds());
        return Mono.fromCallable(() -> judge.decide(session, ctx.getOriginalPrompt(), reply,
                        ctx.getDialogueHistory()))
                .subscribeOn(Schedulers.boundedElastic())
                .timeout(Duration.ofSeconds(timeoutSeconds))
                .flatMap(decision -> applyDecision(ctx, sessionId, decision))
                .onErrorResume(exception -> {
                    log.warn("角色结束判定失败，按不结束处理 sessionId={}: {}",
                            sessionId, exception.getMessage());
                    return Mono.just(false);
                })
                .then();
    }

    /** 应用判定结果：只结束时才改库并发事件；并发/重复结束时以 DB 幂等为准。 */
    private Mono<Boolean> applyDecision(ChatTurnContext ctx, String sessionId,
                                        Optional<RoleplayEndDecision> optional) {
        if (optional == null || optional.isEmpty()) {
            return Mono.just(false);
        }
        return Mono.fromCallable(() -> {
            RoleplayEndDecision decision = optional.get();
            boolean ended = sessionService.endByCharacter(sessionId,
                    decision.endType(), decision.summary());
            if (ended) {
                ChatTurnEmitter.emitRoleplayEnd(ctx, decision.endType(),
                        decision.reason(), decision.summary());
            }
            return ended;
        }).subscribeOn(Schedulers.boundedElastic());
    }

    /** 用户是否明确告别/离开（只用于放宽最小轮数门槛；最终仍由判定器决定）。 */
    private boolean isExplicitFarewell(String prompt) {
        if (!StringUtils.hasText(prompt)) {
            return false;
        }
        String text = prompt.toLowerCase(Locale.ROOT);
        return text.contains("再见") || text.contains("拜拜") || text.contains("告辞")
                || text.contains("我走了") || text.contains("先走了") || text.contains("回头聊")
                || text.contains("下次聊") || text.contains("晚安")
                || text.contains("goodbye") || text.contains("bye") || text.contains("see you");
    }
}
