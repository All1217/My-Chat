package com.mychat.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/**
 * 精排 HTTP 客户端：使用配置的超时构造独立 RestClient，避免与聊天客户端互相影响。
 */
@Configuration
public class RerankClientConfiguration {

    /** 构建带连接/读取超时的 rerank RestClient。 */
    @Bean("rerankRestClient")
    public RestClient rerankRestClient(RestClient.Builder builder, RerankProperties properties) {
        int timeoutMs = properties.getTimeoutMs() > 0 ? properties.getTimeoutMs() : 8000;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(timeoutMs));
        factory.setReadTimeout(Duration.ofMillis(timeoutMs));
        return builder.requestFactory(factory).build();
    }
}
