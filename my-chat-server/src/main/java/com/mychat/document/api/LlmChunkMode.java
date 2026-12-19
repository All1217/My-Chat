package com.mychat.document.api;

/** 逐块 LLM 增强模式。 */
public enum LlmChunkMode {
    OFF("off"),
    SUMMARY("summary"),
    CONTEXTUAL("contextual"),
    SUMMARY_CONTEXTUAL("summary_contextual");

    private final String code;

    LlmChunkMode(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    /** 是否需要逐块 LLM 调用。 */
    public boolean usesLlm() {
        return this != OFF;
    }

    /** 是否产生摘要。 */
    public boolean withSummary() {
        return this == SUMMARY || this == SUMMARY_CONTEXTUAL;
    }

    /** 是否产生上下文前缀。 */
    public boolean withContext() {
        return this == CONTEXTUAL || this == SUMMARY_CONTEXTUAL;
    }

    /** 解析逐块增强模式 code；非法值抛参数异常。 */
    public static LlmChunkMode fromCode(String value) {
        String normalized = value == null ? "" : value.trim().toLowerCase();
        for (LlmChunkMode mode : values()) {
            if (mode.code.equals(normalized)) {
                return mode;
            }
        }
        throw new IllegalArgumentException("llmChunkMode 仅支持 off / summary / contextual / summary_contextual");
    }
}
