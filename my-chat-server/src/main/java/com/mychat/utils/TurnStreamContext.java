package com.mychat.utils;

import com.mychat.common.ChatStreamEvent;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * 主聊天单回合的流式上下文（ThreadLocal）。
 * <p>
 * 为什么需要它：模型推理是在 {@code ChatClient} 内部的 Advisor 里拿到的，
 * 而 Advisor 由 Spring AI 构造成单例、拿不到本回合的 sink。这里用 ThreadLocal 把
 * 「本回合往哪发、当前是第几步」桥给 Advisor，形状与 {@code WorkspaceContext} 一致。
 * <p>
 * 跨线程：{@link #registerAccessor()} 把本上下文注册进 Micrometer ContextRegistry，
 * 配合 {@code Hooks.enableAutomaticContextPropagation()} 让 {@code boundedElastic()} /
 * Netty 线程上也能读到。
 * <p>
 * 防泄漏：{@link #close()} 会给对象打 {@code closed} 标记再移除 ThreadLocal。
 * 若某个长期线程仍持有旧对象，{@link #emitThinking(String)} 因标记为关而静默，不会串到下一轮。
 */
public final class TurnStreamContext {

    private static final ThreadLocal<TurnStreamContext> CTX = new ThreadLocal<>();

    private final String turnId;
    private final AtomicInteger seq;
    private final Consumer<ChatStreamEvent> emitter;
    private final List<ChatStreamEvent> accumulated;

    /** 当前步骤 id（{@code runId-step-N}）；为空表示不归属任何步骤。 */
    private volatile String stepId;

    /** 回合已收尾：此时任何线程残留的旧引用都不再发事件。 */
    private volatile boolean closed;

    private TurnStreamContext(String turnId, AtomicInteger seq,
                              Consumer<ChatStreamEvent> emitter,
                              List<ChatStreamEvent> accumulated) {
        this.turnId = turnId;
        this.seq = seq;
        this.emitter = emitter;
        this.accumulated = accumulated;
    }

    /**
     * 开启本回合上下文；同线程已有旧上下文时先关掉，避免嵌套串号。
     */
    public static TurnStreamContext open(String turnId, AtomicInteger seq,
                                         Consumer<ChatStreamEvent> emitter,
                                         List<ChatStreamEvent> accumulated) {
        TurnStreamContext previous = CTX.get();
        if (previous != null) {
            previous.closed = true;
        }
        TurnStreamContext context = new TurnStreamContext(turnId, seq, emitter, accumulated);
        CTX.set(context);
        return context;
    }

    /** 取当前上下文；不在回合内返回 {@code null}。 */
    public static TurnStreamContext current() {
        TurnStreamContext context = CTX.get();
        return context == null || context.closed ? null : context;
    }

    /** 收尾：先标记关闭（挡住其它线程的残留引用），再移除 ThreadLocal。 */
    public static void close() {
        TurnStreamContext context = CTX.get();
        if (context != null) {
            context.closed = true;
        }
        CTX.remove();
    }

    /**
     * 实例级收尾：标记关闭，且仅在当前线程确实持有本实例时才移除。
     * <p>
     * 用于 {@code doFinally} 可能换线程执行的情况——按引用关闭，才能保证
     * 开启它的线程不会留下未关闭的旧上下文。
     */
    public void closeThis() {
        closed = true;
        if (CTX.get() == this) {
            CTX.remove();
        }
    }

    /** 设置当前步骤 id，供后续思考事件归属。 */
    public static void setStep(String stepId) {
        TurnStreamContext context = CTX.get();
        if (context != null) {
            context.stepId = stepId;
        }
    }

    /** 清空当前步骤 id。 */
    public static void clearStep() {
        TurnStreamContext context = CTX.get();
        if (context != null) {
            context.stepId = null;
        }
    }

    /**
     * 发一条思考增量；无上下文或已收尾时静默返回 false。
     *
     * @return 是否真的发出
     */
    public boolean emitThinking(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        return emit(ChatStreamEvent.thinkingDelta(turnId, seq, stepId, text));
    }

    /**
     * 发一条任意事件（工具明细等）；已收尾时静默返回 false。
     */
    public boolean emit(ChatStreamEvent event) {
        if (closed || event == null || emitter == null) {
            return false;
        }
        if (accumulated != null) {
            accumulated.add(event);
        }
        emitter.accept(event);
        return true;
    }

    /** 事件序号生成器，供事件工厂入参。 */
    public AtomicInteger seq() {
        return seq;
    }

    /** 本回合 turnId。 */
    public String turnId() {
        return turnId;
    }

    /** 当前步骤 id；可空。 */
    public String stepId() {
        return stepId;
    }

    /** 注册到 Micrometer ContextRegistry；由 ContextPropagationConfiguration 调用。 */
    public static void registerAccessor() {
        io.micrometer.context.ContextRegistry.getInstance()
                .registerThreadLocalAccessor(new TurnStreamAccessor());
    }

    /**
     * Micrometer ThreadLocal 访问器：让本上下文随 Reactor 自动传播。
     */
    private static final class TurnStreamAccessor
            implements io.micrometer.context.ThreadLocalAccessor<TurnStreamContext> {

        private static final String KEY = TurnStreamContext.class.getName();

        @Override
        public Object key() {
            return KEY;
        }

        @Override
        public TurnStreamContext getValue() {
            return CTX.get();
        }

        @Override
        public void setValue(TurnStreamContext value) {
            CTX.set(value);
        }

        @Override
        public void setValue() {
            CTX.remove();
        }

        @Override
        public void restore(TurnStreamContext previousValue) {
            if (previousValue != null) {
                CTX.set(previousValue);
            } else {
                CTX.remove();
            }
        }
    }
}
