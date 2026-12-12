package com.mychat.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 模型思考（reasoning / thinking）披露配置。
 * <p>
 * 开启后会让请求带上「请模型输出推理」的参数，回来再经
 * {@code ReasoningContentExtractor} 提取成 {@code thinking_delta} 事件。
 * 代价是 token 成本与首包延迟上升，因此留一个全局开关，默认开。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.chat.reasoning")
public class AgentReasoningProperties {

    /** 是否请求并披露模型思考；false 时退回各供应商默认行为。 */
    private boolean enabled = true;

    /** 单步思考落库字符上限，超出截断并标记。 */
    private int maxCharsPerStep = 8_000;

    /** 无 text 时是否退用 summary（OpenAI Responses 只给摘要）。 */
    private boolean preferSummary = true;
}
