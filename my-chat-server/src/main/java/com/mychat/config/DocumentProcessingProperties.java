package com.mychat.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 文档处理全局配置：LLM 增强预算与可选外部高保真解析端点；密钥只从环境读取。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.document")
public class DocumentProcessingProperties {

    private Llm llm = new Llm();
    private External external = new External();

    /** LLM 增强调用预算与输入上限。 */
    @Data
    public static class Llm {
        private int maxChunkCalls = 200;
        private int maxDocChars = 6000;
        private int timeoutMs = 15000;
    }

    /** 可选 Docling Serve 端点；base-url 为空表示不启用。 */
    @Data
    public static class External {
        private String baseUrl = "";
        private String apiKey = "";
        private int timeoutMs = 30000;
    }
}
