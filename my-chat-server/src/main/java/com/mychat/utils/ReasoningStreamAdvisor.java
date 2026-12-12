package com.mychat.utils;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisor;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisorChain;
import org.springframework.core.Ordered;
import reactor.core.publisher.Flux;

import java.util.concurrent.atomic.AtomicReference;

/**
 * 模型思考采集 Advisor：把响应里的 reasoning 转成 {@code thinking_delta} 旁路推给前端。
 * <p>
 * 怎么读：
 * <ul>
 *   <li>阻塞调用（结构化的 Planner、各 Worker）走 {@link #adviseCall}，整段发一次；</li>
 *   <li>流式调用走 {@link #adviseStream}，按分片发增量——主聊天当前是阻塞结构化调用，
 *       逻辑先写对，将来接流式可直接用。</li>
 * </ul>
 * 用 {@link TurnStreamContext} 取「本回合往哪发、属于第几步」；不在回合内（市场分析、
 * 模拟炒股、摘要等共用同一 {@code agentWorkflowChatClient} 的调用）时静默跳过。
 * <p>
 * order 落在 {@code ToolCallingAdvisor} 内侧，所以工具循环每一轮的推理都能采到。
 */
@Slf4j
public class ReasoningStreamAdvisor implements CallAdvisor, StreamAdvisor {

    private static final String NAME = "ReasoningStreamAdvisor";

    /** ToolCallingAdvisor.DEFAULT_ORDER ≈ HIGHEST_PRECEDENCE + 300；+410 进入循环内侧。 */
    private static final int ORDER = Ordered.HIGHEST_PRECEDENCE + 410;

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public int getOrder() {
        return ORDER;
    }

    /**
     * 阻塞调用：拿完整响应后整段发一次思考。
     */
    @Override
    public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
        ChatClientResponse response = chain.nextCall(request);
        if (response != null) {
            emit(ReasoningContentExtractor.extract(response.chatResponse()));
        }
        return response;
    }

    /**
     * 流式调用：逐分片发思考增量；累计值供应商由 {@code nextDelta} 折算成增量。
     */
    @Override
    public Flux<ChatClientResponse> adviseStream(ChatClientRequest request, StreamAdvisorChain chain) {
        return Flux.defer(() -> {
            AtomicReference<String> lastSeen = new AtomicReference<>();
            return chain.nextStream(request).doOnNext(response -> {
                if (response == null) {
                    return;
                }
                String candidate = ReasoningContentExtractor.extract(response.chatResponse());
                emit(ReasoningContentExtractor.nextDelta(lastSeen, candidate));
            });
        });
    }

    /** 有上下文才发；无回合、空内容、已收尾都静默。 */
    private void emit(String text) {
        if (text == null || text.isEmpty()) {
            return;
        }
        TurnStreamContext context = TurnStreamContext.current();
        if (context == null) {
            return;
        }
        try {
            context.emitThinking(text);
        } catch (RuntimeException exception) {
            // 思考是旁路信息，发不出去不能影响主流程
            log.debug("思考事件发送失败: {}", exception.getMessage());
        }
    }
}
