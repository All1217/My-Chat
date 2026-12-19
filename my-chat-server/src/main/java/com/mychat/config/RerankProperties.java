package com.mychat.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 精排（Rerank）模型访问配置：密钥只从环境/YAML 读取，不落库、不返回前端。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.rag.rerank")
public class RerankProperties {

    /** 完整 rerank 端点；为空时由 embedding base-url 派生 OpenAI 兼容端点。 */
    private String baseUrl = "";

    /** API Key；application.yaml 使用 RERANK_API_KEY / DASHSCOPE_API_KEY 占位符。 */
    private String apiKey = "";

    /** 百炼排序模型名，默认 qwen3-rerank（gte-rerank 已公告下线）。 */
    private String model = "qwen3-rerank";

    /** 连接/读取超时毫秒。 */
    private int timeoutMs = 8000;

    /** 发送给模型的单文档最大字符数。 */
    private int maxDocChars = 2000;
}
