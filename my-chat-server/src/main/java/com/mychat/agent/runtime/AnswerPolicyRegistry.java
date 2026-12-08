package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentScenarioDeclaration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** AnswerPolicy 注册表：组件策略 + 场景声明提供的附加策略。 */
@Component
public class AnswerPolicyRegistry {

    private final Map<String, AnswerPolicy> policies;

    /** 生产装配：合并组件策略与声明附加策略，重复 id 直接失败。 */
    @Autowired
    public AnswerPolicyRegistry(List<AnswerPolicy> policies,
                                List<AgentScenarioDeclaration> declarations) {
        Map<String, AnswerPolicy> indexed = new LinkedHashMap<>();
        for (AnswerPolicy policy : policies == null ? List.<AnswerPolicy>of() : policies) {
            index(indexed, policy);
        }
        for (AgentScenarioDeclaration declaration : declarations == null
                ? List.<AgentScenarioDeclaration>of() : declarations) {
            Optional<AnswerPolicy> extra = declaration.additionalAnswerPolicy();
            extra.ifPresent(policy -> index(indexed, policy));
        }
        this.policies = Map.copyOf(indexed);
    }

    /** 测试与既有调用：只注册组件策略。 */
    public AnswerPolicyRegistry(List<AnswerPolicy> policies) {
        this(policies, List.of());
    }

    /** 索引单个策略，重复 id 失败。 */
    private static void index(Map<String, AnswerPolicy> indexed, AnswerPolicy policy) {
        if (indexed.putIfAbsent(policy.id(), policy) != null) {
            throw new IllegalStateException("Duplicate answer policy: " + policy.id());
        }
    }

    /** 获取策略。 */
    public AnswerPolicy require(String id) {
        String effectiveId = id == null || id.isBlank() ? "direct" : id;
        AnswerPolicy policy = policies.get(effectiveId);
        if (policy == null) {
            throw new IllegalArgumentException("Unknown answer policy: " + effectiveId);
        }
        return policy;
    }

    /** 判断策略 ID 是否已注册，供启动期校验使用。 */
    public boolean contains(String id) {
        return policies.containsKey(id == null || id.isBlank() ? "direct" : id);
    }
}
