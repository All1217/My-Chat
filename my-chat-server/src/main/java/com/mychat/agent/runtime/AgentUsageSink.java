package com.mychat.agent.runtime;

/** 单次模型调用 usage 的轻量回传端口。 */
@FunctionalInterface
public interface AgentUsageSink {

    /** 记录一次模型调用的 token 与模型名；不支持 usage 的端点可传 0。 */
    void record(int promptTokens, int completionTokens, String modelName);
}
