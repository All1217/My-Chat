package com.mcpserver;

import com.mcpserver.config.DatabaseMcpProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.JdbcTemplateAutoConfiguration;

/**
 * 数据库元数据 / SQL MCP 服务启动类（多数据源）。
 *
 * <p>数据源由 {@code com.mcpserver.config.DataSourceRegistry} 按 datasources.yaml 自建，
 * 因此排除 Spring Boot 的单数据源自动配置，避免出现多余的 DataSource 候选。
 */
@SpringBootApplication(exclude = {DataSourceAutoConfiguration.class, JdbcTemplateAutoConfiguration.class})
@EnableConfigurationProperties(DatabaseMcpProperties.class)
public class Application {

    public static void main(String[] args) {
        SpringApplication.run(Application.class, args);
    }
}
