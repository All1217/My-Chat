package com.mychat.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** 元认知自治配置；默认全关，关掉时所有接缝短路回旧路径。 */
@Data
@Component
@ConfigurationProperties(prefix = "agent.meta")
public class AgentMetaProperties {

    /** 一键总开关；false 时完全不进入元认知路径。 */
    private boolean enabled = false;

    /** 灰度场景白名单（AgentScenarioId 枚举名）；为空表示不限定、由 Profile 声明决定。 */
    private java.util.List<String> scenarios = java.util.List.of();

    /** 运行模式：shadow 只记录不裁决，active 真裁决。 */
    private String mode = "shadow";

    /** 单 Run 自评调用硬上限，防单场景配错。 */
    private int maxAssessmentPerRun = 3;

    /** 单次自评超时（毫秒）；超时按不可用降级。 */
    private long timeoutMs = 4_000L;

    /** 权重策略缓存 TTL（秒）；热回退靠它生效。 */
    private long policyCacheTtlSeconds = 60L;

    /** 自评模型 ID；空表示复用 agentWorkflowChatClient。 */
    private String model = "";

    /** 审单员使用的模型 ID；空表示沿用默认模型（与主 Agent 同源会削弱审查价值）。 */
    private String reviewerModel = "";
}
