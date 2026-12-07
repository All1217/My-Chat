package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentStepResult;
import org.springframework.stereotype.Component;

import java.util.List;

/** 检测重复动作和无新增观察，避免循环空转。 */
@Component
public class LoopGuard {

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
        if (steps.size() >= 2) {
            String latest = steps.get(steps.size() - 1).observation();
            String previous = steps.get(steps.size() - 2).observation();
            if (!latest.isBlank() && latest.equals(previous)) {
                return new Detection(Rule.NO_NEW_OBSERVATION, "连续步骤未产生新增信息");
            }
        }
        return Detection.none();
    }
}
