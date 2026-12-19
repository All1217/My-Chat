package com.mychat.document.parser;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.config.DocumentProcessingProperties;
import com.mychat.document.api.DocumentSource;
import com.mychat.document.api.ParsedDocument;
import com.mychat.document.spi.DocumentParser;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

/** 可选 Docling Serve 适配器：仅当配置 base-url 时启用，失败由调用方回退内置解析。 */
@Component
public class DoclingHttpParser implements DocumentParser {

    private final DocumentProcessingProperties properties;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    /** 生产装配：按配置超时构造独立 HTTP 客户端。 */
    @Autowired
    public DoclingHttpParser(DocumentProcessingProperties properties, RestClient.Builder builder,
                             ObjectMapper objectMapper) {
        this(properties, buildClient(builder, properties), objectMapper);
    }

    /** 测试/复用构造：直接注入 RestClient。 */
    DoclingHttpParser(DocumentProcessingProperties properties, RestClient restClient, ObjectMapper objectMapper) {
        this.properties = properties;
        this.restClient = restClient;
        this.objectMapper = objectMapper;
    }

    /** 是否配置了外部 Docling 端点。 */
    public boolean configured() {
        return StringUtils.hasText(properties.getExternal().getBaseUrl());
    }

    @Override
    public String name() {
        return "docling";
    }

    /** Docling 仅处理 PDF/Office/HTML；是否调用由 processor 按 parseMode 控制。 */
    @Override
    public boolean supports(DocumentSource source) {
        return configured();
    }

    /** 调用 /v1/convert/file 取 Markdown 内容并转成结构块。 */
    @Override
    public ParsedDocument parse(DocumentSource source) throws Exception {
        if (!configured()) {
            throw new IllegalStateException("Docling 未配置");
        }
        String base = properties.getExternal().getBaseUrl().trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        LinkedMultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("files", new ByteArrayResource(source.bytes()) {
            @Override
            public String getFilename() {
                return source.filename() == null ? "document" : source.filename();
            }
        });
        form.add("to_formats", "md");
        RestClient.RequestBodySpec spec = restClient.post()
                .uri(base + "/v1/convert/file")
                .contentType(MediaType.MULTIPART_FORM_DATA);
        if (StringUtils.hasText(properties.getExternal().getApiKey())) {
            spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.getExternal().getApiKey().trim());
        }
        String raw = spec.body(form).retrieve().body(String.class);
        JsonNode root = raw == null || raw.isBlank() ? null : objectMapper.readTree(raw);
        String markdown = root == null ? null : root.path("document").path("md_content").asText(null);
        if (!StringUtils.hasText(markdown)) {
            throw new IllegalStateException("Docling 返回内容为空");
        }
        ParsedDocument parsed = MarkdownBlockParser.parse(markdown, source.filename());
        parsed.setFilename(source.filename());
        return parsed;
    }

    /** 按配置超时构建 RestClient。 */
    private static RestClient buildClient(RestClient.Builder builder, DocumentProcessingProperties properties) {
        int timeout = properties.getExternal().getTimeoutMs() > 0
                ? properties.getExternal().getTimeoutMs() : 30000;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(timeout));
        factory.setReadTimeout(Duration.ofMillis(timeout));
        return builder.requestFactory(factory).build();
    }
}
