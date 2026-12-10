package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentStepResult;
import org.springframework.stereotype.Component;

import java.util.List;

/** 检测重复动作和无新增观察，避免循环空转。 */
@Component
public class LoopGuard {

    /** 只读回读动作：重复读到同一段内容是预期行为，不参与空转判定。 */
    private static final String RECALL_ACTION = "recall";

    /** 命中规则；未命中时 rule 为 null。 */
    public record Detection(Rule rule, String message) {

        /** 未命中。 */
        public static Detection none() {
            return new Detection(null, "");
        }

        /** 是否命中。 */
        public boolean hit() {
            return rule != null;
        }
    }

    /** LoopGuard 的规则名，供 Trace 与指标使用。 */
    public enum Rule {
        REPEAT_ACTION,
        NO_NEW_OBSERVATION
    }

    /** 连续两次相同动作/指令或相同观察时返回命中的规则与原因。 */
    public Detection detect(AgentDecision decision, List<AgentDecision> decisions,
                            List<AgentStepResult> steps) {
        if (!decisions.isEmpty()) {
            AgentDecision previous = decisions.get(decisions.size() - 1);
            if (previous.actionId().equals(decision.actionId())
                    && previous.instruction().equals(decision.instruction())) {
                return new Detection(Rule.REPEAT_ACTION, "检测到重复动作与指令");
            }
        }
        if (steps.size() >= 3) {
            int size = steps.size();
            AgentStepResult last = steps.get(size - 1);
            AgentStepResult second = steps.get(size - 2);
            AgentStepResult third = steps.get(size - 3);
            if (last.status() == AgentStepResult.Status.SUCCEEDED
                    && second.status() == AgentStepResult.Status.SUCCEEDED
                    && third.status() == AgentStepResult.Status.SUCCEEDED
                    && last.actionId().equals(second.actionId())
                    && second.actionId().equals(third.actionId())
                    // recall 分页读取时会出现连续同名动作，不能判空转
                    && !RECALL_ACTION.equals(last.actionId())) {
                return new Detection(Rule.REPEAT_ACTION,
                        "同一动作已连续成功 3 次，疑似空转");
            }
        }
        if (steps.size() >= 2 && !RECALL_ACTION.equals(steps.get(steps.size() - 1).actionId())) {
            String latest = steps.get(steps.size() - 1).observation();
            String previous = steps.get(steps.size() - 2).observation();
            if (!latest.isBlank() && latest.equals(previous)) {
                return new Detection(Rule.NO_NEW_OBSERVATION, "连续步骤未产生新增信息");
            }
        }
        return Detection.none();
    }
}
