package com.mcpserver.service;

import com.mcpserver.config.DataSourceContext;
import com.mcpserver.config.DataSourceRegistry;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpTool.McpAnnotations;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 对外暴露的数据库 MCP 工具（本地/内网开发库，可配置多数据源）。
 *
 * <p>除 list_datasources 外，所有工具的第一个参数都是可选的 datasource：省略走默认源，
 * 支持大小写/空格/唯一前缀/方言名等变体，无法解析时错误信息会回列可用 id。
 */
@Service
public class DatabaseTools {

    /** datasource 参数的统一说明（注解值必须是编译期常量）。 */
    private static final String DS_PARAM =
            "数据源 id，取自 list_datasources 返回的 id 字段（如 pg_local / mysql_local）；省略则用默认数据源。不接受 JDBC URL。";

    /** schema 参数的统一说明。 */
    private static final String SCHEMA_PARAM =
            "schema 名（PostgreSQL）或 database 名（MySQL）；省略时 PostgreSQL 用 public，MySQL 用该源 URL 中的库名。";

    private final DatabaseCatalogService catalogService;
    private final DatabaseQueryService queryService;
    private final DataSourceRegistry registry;

    public DatabaseTools(DatabaseCatalogService catalogService,
                         DatabaseQueryService queryService,
                         DataSourceRegistry registry) {
        this.catalogService = catalogService;
        this.queryService = queryService;
        this.registry = registry;
    }

    /** 列出全部数据源与探活状态；AI 的第一个调用通常是它。 */
    @McpTool(name = "list_datasources",
            title = "列出可用数据源",
            description = "列出本服务已配置的全部数据源（id/名称/方言/主机/库/只读/探活状态）。"
                    + "除本工具外，所有工具都用这里返回的 id 作为 datasource 参数；首次调用任何数据库工具前先调本工具。"
                    + "state=up|down|unknown 表示最近一次探活或调用结果：任何工具调用成功都会转为 up，"
                    + "所以 down 时仍可直接调用（库恢复后会自动变 up）。",
            annotations = @McpAnnotations(readOnlyHint = true, destructiveHint = false,
                    idempotentHint = true, openWorldHint = false))
    public Map<String, Object> listDatasources() {
        List<Map<String, Object>> items = new ArrayList<>();
        for (DataSourceContext ctx : registry.all()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", ctx.id());
            item.putAll(ConnectionInfoService.snapshot(ctx));
            item.putAll(ctx.status());
            items.add(item);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("kind", "datasources");
        out.put("count", items.size());
        out.put("defaultDatasource", registry.defaultId());
        out.put("datasources", items);
        if (items.isEmpty()) {
            out.put("message", "未配置任何数据源，请检查 mcp-server-database/datasources.yaml 的 app.database.datasources");
        } else {
            out.put("usage", "其余工具的 datasource 参数传上表任一 id；省略则用 defaultDatasource。");
        }
        return out;
    }

    /** 指定数据源的连接摘要与策略，用于开局自检。 */
    @McpTool(name = "connection_info",
            title = "连接与策略自检",
            description = "返回指定数据源（省略=默认源）的连接摘要与只读/截断策略，用于开局核对是否连对库。"
                    + "想看全部数据源请改调 list_datasources。",
            annotations = @McpAnnotations(readOnlyHint = true, destructiveHint = false,
                    idempotentHint = true, openWorldHint = false))
    public Map<String, Object> connectionInfo(
            @McpToolParam(description = DS_PARAM, required = false) String datasource) {
        DataSourceContext ctx = registry.get(datasource);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("kind", "connection");
        out.put("connection", ConnectionInfoService.snapshot(ctx));
        out.put("note", "本 MCP 连本地/内网开发库；云生产库请用 Adminer/SSH，勿假设此处是生产数据。");
        return out;
    }

    /** 列出指定数据源的非系统 schema（MySQL 下为 database）。 */
    @McpTool(name = "list_schemas",
            title = "列出 schema",
            description = "列出指定数据源上的非系统 schema（MySQL 下为 database）。"
                    + "先调本工具拿到 schema 名，再传给 list_tables / describe_table。",
            annotations = @McpAnnotations(readOnlyHint = true, destructiveHint = false,
                    idempotentHint = true, openWorldHint = false))
    public Map<String, Object> listSchemas(
            @McpToolParam(description = DS_PARAM, required = false) String datasource) {
        return catalogService.listSchemas(datasource);
    }

    /** 列出指定 schema 下的表（含表注释）。 */
    @McpTool(name = "list_tables",
            title = "列出表",
            description = "列出某 schema/database 下的表及表注释。schema 省略时 PostgreSQL 用 public、MySQL 用该源 URL 中的库名；"
                    + "MySQL 若两处都没有库名会报错并提示可用 database。",
            annotations = @McpAnnotations(readOnlyHint = true, destructiveHint = false,
                    idempotentHint = true, openWorldHint = false))
    public Map<String, Object> listTables(
            @McpToolParam(description = DS_PARAM, required = false) String datasource,
            @McpToolParam(description = SCHEMA_PARAM, required = false) String schema) {
        return catalogService.listTables(datasource, schema);
    }

    /** 加厚单表描述。 */
    @McpTool(name = "describe_table",
            title = "查看单表结构",
            description = "查看单表结构：列（名/类型/可空/默认值/注释）、主键、索引、外键、表注释。"
                    + "table 只写表名，不要带 schema 前缀。",
            annotations = @McpAnnotations(readOnlyHint = true, destructiveHint = false,
                    idempotentHint = true, openWorldHint = false))
    public Map<String, Object> describeTable(
            @McpToolParam(description = DS_PARAM, required = false) String datasource,
            @McpToolParam(description = SCHEMA_PARAM, required = false) String schema,
            @McpToolParam(description = "表名，不含 schema 前缀", required = true) String table) {
        return catalogService.describeTable(datasource, schema, table);
    }

    /** 批量加厚描述。 */
    @McpTool(name = "describe_tables",
            title = "批量查看表结构",
            description = "批量查看多表结构，tables 为逗号分隔的表名（如 user,orders），单次最多 20 张；"
                    + "不要加引号或 schema 前缀。",
            annotations = @McpAnnotations(readOnlyHint = true, destructiveHint = false,
                    idempotentHint = true, openWorldHint = false))
    public Map<String, Object> describeTables(
            @McpToolParam(description = DS_PARAM, required = false) String datasource,
            @McpToolParam(description = SCHEMA_PARAM, required = false) String schema,
            @McpToolParam(description = "逗号分隔表名，例如 llm_model,chat_sessions；单次最多 20 张", required = true)
            String tables) {
        return catalogService.describeTables(datasource, schema, tables);
    }

    /** Flyway 最近迁移。 */
    @McpTool(name = "flyway_status",
            title = "Flyway 迁移历史",
            description = "读取指定数据源 flyway_schema_history 最近 20 条与 latestVersion；"
                    + "表不存在时返回 available=false，这不是错误。",
            annotations = @McpAnnotations(readOnlyHint = true, destructiveHint = false,
                    idempotentHint = true, openWorldHint = false))
    public Map<String, Object> flywayStatus(
            @McpToolParam(description = DS_PARAM, required = false) String datasource) {
        return catalogService.flywayStatus(datasource);
    }

    /** 执行受只读策略约束的 SQL。 */
    @McpTool(name = "execute_sql",
            title = "执行 SQL",
            description = "执行单条 SQL。默认只读：仅允许 SELECT/WITH/EXPLAIN/SHOW/DESC，readOnly=false 的源才允许写；"
                    + "禁止多语句，结尾不要分号。结果按 maxRows 截断、敏感列脱敏、超长单元格截断。",
            annotations = @McpAnnotations(readOnlyHint = false, destructiveHint = true,
                    idempotentHint = false, openWorldHint = false))
    public Map<String, Object> executeSql(
            @McpToolParam(description = DS_PARAM, required = false) String datasource,
            @McpToolParam(description = "单条 SQL，不要结尾分号，不要含多条语句", required = true) String sql,
            @McpToolParam(description = "本次最多返回行数，1~服务端上限（默认 200）；省略用上限", required = false)
            Integer maxRows) {
        return queryService.execute(datasource, sql, maxRows);
    }
}
