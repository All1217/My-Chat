package com.mychat.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** Agent Run 级预算配置；与 llm_model.max_tokens（单次模型输出上限）语义不同。 */
@Data
@Component
@ConfigurationProperties(prefix = "agent.budget")
public class AgentBudgetProperties {

    /** 单次 Run 最大耗时（毫秒）。 */
    private long maxDurationMs = 180_000L;

    /** 单次 Run 最大 token 预算；默认只记录不熔断。 */
    private long maxTokens = 16_000L;

    /** 是否用 token 预算熔断；默认 false，先观察真实分布再打开。 */
    private boolean enforceTokens = false;
}
