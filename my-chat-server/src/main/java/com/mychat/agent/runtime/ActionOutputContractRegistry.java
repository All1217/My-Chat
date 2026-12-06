package com.mychat.agent.runtime;

import com.mychat.agent.api.ActionOutputContract;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.api.ContractVerdict;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 按动作 id 索引输出契约；未注册动作原样返回，保证其他场景行为不变。 */
@Component
public class ActionOutputContractRegistry {

    private final Map<String, ActionOutputContract> contracts;

    /** 收集业务注册的动作输出契约。 */
    public ActionOutputContractRegistry(List<ActionOutputContract> contracts) {
        Map<String, ActionOutputContract> indexed = new LinkedHashMap<>();
        for (ActionOutputContract contract : contracts == null
                ? List.<ActionOutputContract>of() : contracts) {
            indexed.put(contract.actionId(), contract);
        }
        this.contracts = Map.copyOf(indexed);
    }

    /** 校验动作观察并把结论写入 step metadata；无契约时原样返回。 */
    public AgentStepResult apply(AgentStepResult step) {
        if (step == null) {
            return null;
        }
        ActionOutputContract contract = contracts.get(step.actionId());
        if (contract == null) {
            return step;
        }
        ContractVerdict verdict;
        try {
            verdict = contract.verify(step);
        } catch (RuntimeException exception) {
            verdict = ContractVerdict.violated("输出契约执行失败: " + exception.getMessage());
        }
        if (verdict == null) {
            return step;
        }
        Map<String, Object> metadata = new LinkedHashMap<>(step.metadata());
        metadata.put("outputContract", verdict.passed() ? "PASSED" : "VIOLATED");
        metadata.put("decisionCount", verdict.decisionCount());
        metadata.put("outputContractReason", verdict.reason() == null ? "" : verdict.reason());
        return new AgentStepResult(step.index(), step.actionId(), step.status(),
                step.observation(), step.errorMessage(), metadata);
    }
}
