package com.mychat.apps.papertrade.agent;

/** 交易员 Agent 调用的类型化失败，供业务侧判断是否可在无副作用时重试。 */
public class PaperAgentRunException extends RuntimeException {

    /** 失败分类。 */
    public enum FailureType {
        DECISION_INVALID,
        STRUCTURED_OUTPUT,
        MODEL_TRANSIENT,
        BUDGET,
        GUARD,
        APPROVAL,
        CANCELLED,
        UNKNOWN
    }

    private final FailureType failureType;
    private final boolean retryable;

    /** 构造类型化失败。 */
    public PaperAgentRunException(FailureType failureType, String message, boolean retryable) {
        super(message);
        this.failureType = failureType == null ? FailureType.UNKNOWN : failureType;
        this.retryable = retryable;
    }

    /** 构造带原因的失败。 */
    public PaperAgentRunException(FailureType failureType, String message,
                                  boolean retryable, Throwable cause) {
        super(message, cause);
        this.failureType = failureType == null ? FailureType.UNKNOWN : failureType;
        this.retryable = retryable;
    }

    /** 失败分类。 */
    public FailureType failureType() {
        return failureType;
    }

    /** 是否允许在无副作用前提下重试。 */
    public boolean retryable() {
        return retryable;
    }
}
