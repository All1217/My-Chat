package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentStepResult;

import java.util.List;

/** 运行级 token 账本：唯一记账点，避免每条退出路径各自累加。 */
final class UsageLedger {

    private int promptTokens;
    private int completionTokens;
    private String modelName = "";

    /** 累加一次模型调用。 */
    void add(int prompt, int completion, String model) {
        promptTokens += Math.max(0, prompt);
        completionTokens += Math.max(0, completion);
        if (model != null && !model.isBlank()) {
            modelName = model;
        }
    }

    /** 从已完成 checkpoint 步骤恢复累计，避免恢复后总账变小。 */
    void addSteps(List<AgentStepResult> steps) {
        for (AgentStepResult step : steps) {
            int prompt = number(step.metadata().get("promptTokens"));
            int completion = number(step.metadata().get("completionTokens"));
            int total = number(step.metadata().get("tokenUsage"));
            if (total > prompt + completion) {
                completion += total - prompt - completion;
            }
            add(prompt, completion, text(step.metadata().get("modelName")));
        }
    }

    /** 总 token。 */
    int tokens() {
        return promptTokens + completionTokens;
    }

    /** 输入 token。 */
    int promptTokens() {
        return promptTokens;
    }

    /** 输出 token。 */
    int completionTokens() {
        return completionTokens;
    }

    /** 最近一次非空模型名。 */
    String modelName() {
        return modelName;
    }

    /** 把元数据安全转换为非负整数。 */
    static int number(Object value) {
        return value instanceof Number number ? Math.max(0, number.intValue()) : 0;
    }

    /** 把元数据安全转换为文本。 */
    static String text(Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}
