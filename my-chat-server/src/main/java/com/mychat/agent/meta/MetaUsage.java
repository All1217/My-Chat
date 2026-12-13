package com.mychat.agent.meta;

/** 一次元认知调用的 token 用量，供并入 Run 账本。 */
public record MetaUsage(int promptTokens, int completionTokens, String modelName) {

    /** 零用量。 */
    public static final MetaUsage ZERO = new MetaUsage(0, 0, "");

    /** 两次用量相加。 */
    public MetaUsage plus(MetaUsage other) {
        if (other == null) {
            return this;
        }
        String model = modelName == null || modelName.isBlank() ? other.modelName() : modelName;
        return new MetaUsage(promptTokens + other.promptTokens(),
                completionTokens + other.completionTokens(),
                model == null ? "" : model);
    }
}
