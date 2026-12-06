package com.mcpserver.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/** 数据库 MCP 运行约束与多数据源清单（前缀 app.database）。 */
@Data
@ConfigurationProperties(prefix = "app.database")
public class DatabaseMcpProperties {

    /** 全局是否只读；true 时仅允许 SELECT / WITH / EXPLAIN / SHOW / DESC。 */
    private boolean readOnly = true;

    /** 全局查询结果最大行数。 */
    private int maxRows = 200;

    /** 全局 JDBC 查询超时（秒）。 */
    private int queryTimeoutSeconds = 15;

    /** 全局单单元格字符串最大长度，超出截断。 */
    private int maxCellLength = 500;

    /** 数据源清单；密码建议用 ${ENV:} 引用环境变量。 */
    private List<DataSourceDef> datasources = new ArrayList<>();

    /** 默认数据源 id；工具不传 datasource 时使用。 */
    private String defaultId;

    /** 启动时是否并行探活；失败只告警，不阻断启动。 */
    private boolean probeOnStartup = true;

    /** 单源探活超时（秒）。 */
    private int probeTimeoutSeconds = 3;

    /**
     * 敏感列名子串（大小写不敏感）；列名包含任一则脱敏。
     * 默认 api_key / password / secret / token / credential。
     */
    private List<String> sensitiveColumnPatterns = new ArrayList<>(List.of(
            "api_key", "password", "secret", "token", "credential"));
}
