package com.mychat.agent.context;

/**
 * 运行时上下文的原子条目：既是渲染单位，也是 token 预算的计量单位。
 *
 * <p>与 {@link ContextBlock} 的区别：ContextBlock 按字符预算，ContextItem 按 token 预算，
 * 并额外携带来源、引用、可信度与步骤序号，便于做去重、压缩和溯源。</p>
 */
public record ContextItem(
        String id,
        Kind kind,
        ContextBlock.Role role,
        String source,
        int priority,
        int tokens,
        String content,
        String ref,
        Trust trust,
        int stepIndex) {

    /** 上下文条目的语义类别，决定其进入哪个预算 tier。 */
    public enum Kind {
        GOAL,
        CONSTRAINT,
        DIALOGUE,
        EVIDENCE,
        CLAIM,
        TODO,
        ERROR
    }

    /** 内容可信度：直接来自源、派生得出、或仅估算。 */
    public enum Trust {
        DIRECT,
        DERIVED,
        ESTIMATED
    }

    /** 规范化：content 不为 null，tokens 不为负，其余引用类型兜底。 */
    public ContextItem {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("ContextItem.id 不能为空");
        }
        if (kind == null) {
            throw new IllegalArgumentException("ContextItem.kind 不能为空");
        }
        if (role == null) {
            throw new IllegalArgumentException("ContextItem.role 不能为空");
        }
        source = source == null ? "" : source;
        tokens = Math.max(0, tokens);
        content = content == null ? "" : content;
        ref = ref == null || ref.isBlank() ? null : ref;
        trust = trust == null ? Trust.DIRECT : trust;
    }

    /** 全量工厂：参数与规范构造器一致，供边界适配层显式表达意图。 */
    public static ContextItem of(
            String id,
            Kind kind,
            ContextBlock.Role role,
            String source,
            int priority,
            int tokens,
            String content,
            String ref,
            Trust trust,
            int stepIndex) {
        return new ContextItem(id, kind, role, source, priority, tokens, content, ref, trust, stepIndex);
    }

    /** 轻量工厂：tokens 留 0，由分配器用 {@link TokenEstimator} 现算。 */
    public static ContextItem of(String id, Kind kind, int priority, String content) {
        return new ContextItem(
                id, kind, ContextBlock.Role.USER, "", priority, 0, content, null, Trust.DIRECT, 0);
    }

    /** 返回内容与 token 数替换后的新条目，用于压缩后的再入分配。 */
    public ContextItem withContent(String newContent, int newTokens) {
        return new ContextItem(
                id, kind, role, source, priority, newTokens, newContent, ref, trust, stepIndex);
    }
}
