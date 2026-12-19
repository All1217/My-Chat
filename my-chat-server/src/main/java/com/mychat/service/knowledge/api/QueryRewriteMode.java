package com.mychat.service.knowledge.api;

import java.util.Locale;

/**
 * RAG 检索查询优化模式：关闭、Query 改写、Multi-Query。
 */
public enum QueryRewriteMode {

    /** 不调用模型，直接使用原始问题检索。 */
    OFF("off"),

    /** 调用模型将原问题改写为一条更贴近知识库用词的查询。 */
    REWRITE("rewrite"),

    /** 调用模型生成多个角度变体，与原问题分别检索后融合。 */
    MULTI_QUERY("multi_query");

    private final String wire;

    QueryRewriteMode(String wire) {
        this.wire = wire;
    }

    /** 对前端/数据库暴露的小写标签。 */
    public String wireValue() {
        return wire;
    }

    /** 空白返回 null，用于区分"未传"与显式 off。 */
    public static QueryRewriteMode fromNullable(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return parse(raw);
    }

    /** 解析模式；空白视为 off，非法值抛 IllegalArgumentException。 */
    public static QueryRewriteMode parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return OFF;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        for (QueryRewriteMode mode : values()) {
            if (mode.wire.equals(normalized)) {
                return mode;
            }
        }
        throw new IllegalArgumentException("不支持的查询模式: " + raw.trim());
    }
}
