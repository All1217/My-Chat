package com.mychat.apps.roleplay.creation.workspace;

/** 结构化抽取模型返回空正文或被截断（finishReason=LENGTH 等），用于区分可重试异常。 */
public class RoleplayWorkspaceModelOutputException extends RuntimeException {

    private final boolean truncated;
    private final String finishReason;
    private final int promptTokens;
    private final int completionTokens;
    private final String modelName;

    /** 记录输出元数据，便于排障与决定是否重试同一请求。 */
    public RoleplayWorkspaceModelOutputException(String message, boolean truncated, String finishReason,
                                                 int promptTokens, int completionTokens, String modelName) {
        super(message);
        this.truncated = truncated;
        this.finishReason = finishReason;
        this.promptTokens = promptTokens;
        this.completionTokens = completionTokens;
        this.modelName = modelName;
    }

    public boolean isTruncated() {
        return truncated;
    }

    public String getFinishReason() {
        return finishReason;
    }

    public int getPromptTokens() {
        return promptTokens;
    }

    public int getCompletionTokens() {
        return completionTokens;
    }

    public String getModelName() {
        return modelName;
    }
}
