package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentStepResult;

import java.util.List;

/** legacy 步骤渲染：逐字节保留改造前的 formatSteps/clip 行为。 */
public final class LegacyStepFormatter {

    /** 单步观察上限。 */
    public static final int STEP_OBS_CLIP = 600;

    /** 工具类不实例化。 */
    private LegacyStepFormatter() {
    }

    /** 与改造前 StructuredDecisionEngine.formatSteps 逐字一致。 */
    public static String format(List<AgentStepResult> steps) {
        if (steps == null || steps.isEmpty()) {
            return "无";
        }
        return steps.stream()
                .map(step -> step.index() + ". " + step.actionId() + " [" + step.status()
                        + "] " + clip(step.observation(), STEP_OBS_CLIP)
                        + " " + step.errorMessage())
                .toList()
                .toString();
    }

    /** 头部裁剪，附截断标记。 */
    public static String clip(String text, int max) {
        if (text == null || text.isBlank()) {
            return "";
        }
        return text.length() <= max ? text : text.substring(0, max) + "...(truncated)";
    }
}
