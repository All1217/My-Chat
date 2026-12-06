package com.mcpserver.service;

import com.mcpserver.config.DataSourceContext;
import com.mcpserver.config.DataSourceRegistry;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** 通过指定数据源的方言查询库元数据（PostgreSQL / MySQL）。 */
@Service
public class DatabaseCatalogService {

    private static final int MAX_DESCRIBE_TABLES = 20;

    private final DataSourceRegistry registry;

    public DatabaseCatalogService(DataSourceRegistry registry) {
        this.registry = registry;
    }

    /** 列出指定数据源上的非系统 schema（MySQL 下为 database）。 */
    public Map<String, Object> listSchemas(String datasourceId) {
        return registry.call(datasourceId, ctx -> wrap("schemas", ctx, ctx.catalogDialect().listSchemas()));
    }

    /** 列出指定数据源、指定 schema 下的表（含表注释）。 */
    public Map<String, Object> listTables(String datasourceId, String schema) {
        return registry.call(datasourceId, ctx -> wrap("tables", ctx, ctx.catalogDialect().listTables(schema)));
    }

    /** 加厚表描述：列注释、主键、索引、外键。 */
    public Map<String, Object> describeTable(String datasourceId, String schema, String table) {
        return registry.call(datasourceId,
                ctx -> wrapObject("table", ctx, ctx.catalogDialect().describeTable(schema, table)));
    }

    /** 批量描述；tables 为逗号分隔，单次最多 20 张。 */
    public Map<String, Object> describeTables(String datasourceId, String schema, String tablesCsv) {
        return registry.call(datasourceId, ctx -> describeTablesOn(ctx, schema, tablesCsv));
    }

    /** 单源批量描述实现。 */
    private Map<String, Object> describeTablesOn(DataSourceContext ctx, String schema, String tablesCsv) {
        if (!StringUtils.hasText(tablesCsv)) {
            throw new IllegalArgumentException("tables 不能为空，示例：tables=\"user,orders\"（逗号分隔表名）");
        }
        // 1) 解析并去重表名，同时兜住超量与空列表
        List<String> names = Arrays.stream(tablesCsv.split(","))
                .map(String::trim)
                .filter(StringUtils::hasText)
                .distinct()
                .collect(Collectors.toList());
        if (names.isEmpty()) {
            throw new IllegalArgumentException("tables 不能为空，示例：tables=\"user,orders\"（逗号分隔表名）");
        }
        if (names.size() > MAX_DESCRIBE_TABLES) {
            throw new IllegalArgumentException("单次最多描述 " + MAX_DESCRIBE_TABLES + " 张表，当前 " + names.size()
                    + " 张；请分批调用");
        }

        // 2) 逐表取结构并汇总
        List<Map<String, Object>> tables = new ArrayList<>();
        for (String name : names) {
            tables.add(ctx.catalogDialect().describeTable(schema, name));
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("schema", StringUtils.hasText(schema) ? schema : ctx.catalogDialect().defaultSchema());
        body.put("count", tables.size());
        body.put("tables", tables);
        return wrapObject("tables_detail", ctx, body);
    }

    /** Flyway 迁移历史；无表时 available=false。 */
    public Map<String, Object> flywayStatus(String datasourceId) {
        return registry.call(datasourceId,
                ctx -> wrapObject("flyway", ctx, ctx.catalogDialect().flywayStatus()));
    }

    /** 将列表结果包成统一结构并附 connection。 */
    public Map<String, Object> wrap(String kind, DataSourceContext ctx, List<Map<String, Object>> rows) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("kind", kind);
        out.put("count", rows.size());
        out.put("rows", rows);
        out.put("connection", ConnectionInfoService.snapshot(ctx));
        return out;
    }

    /** 将对象结果包成统一结构并附 connection。 */
    public Map<String, Object> wrapObject(String kind, DataSourceContext ctx, Map<String, Object> body) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("kind", kind);
        out.putAll(body);
        out.put("connection", ConnectionInfoService.snapshot(ctx));
        return out;
    }
}
