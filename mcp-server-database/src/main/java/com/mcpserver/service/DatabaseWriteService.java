package com.mcpserver.service;

import com.mcpserver.config.DataSourceContext;
import com.mcpserver.config.DataSourceRegistry;
import com.mcpserver.sql.SqlGuard;
import com.mcpserver.sql.WriteSqlBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 结构化写操作与表级 DDL 服务：
 * <ul>
 *   <li>仅 read-only=false 的源可写；只读源在触达 JDBC 前拒绝；</li>
 *   <li>批量 CRUD 在同一事务执行，任一项失败全部回滚；</li>
 *   <li>DDL 仅允许表/索引/视图级单条语句；</li>
 *   <li>输出摘要日志，不记录写入字段值。</li>
 * </ul>
 */
@Service
public class DatabaseWriteService {

    private static final Logger log = LoggerFactory.getLogger(DatabaseWriteService.class);

    /** 单次批量上限（与工具描述一致）。 */
    static final int MAX_BATCH_ITEMS = 100;

    private final DataSourceRegistry registry;

    public DatabaseWriteService(DataSourceRegistry registry) {
        this.registry = registry;
    }

    /** 批量插入；items 每项为“列名 → 标量值”映射。 */
    public Map<String, Object> insertRows(String datasourceId, String schema, String table,
                                          List<Map<String, Object>> items) {
        return registry.call(datasourceId, ctx -> {
            requireWritable(ctx, "insert_row");
            String targetTable = requireTable(table);
            validateItems(items);
            for (int i = 0; i < items.size(); i++) {
                validateScalarMap(items.get(i), "row", i + 1);
            }
            String targetSchema = resolveSchema(ctx, schema);
            List<WriteSqlBuilder.SqlWithParams> statements = new ArrayList<>(items.size());
            for (int i = 0; i < items.size(); i++) {
                int no = i + 1;
                try {
                    statements.add(WriteSqlBuilder.buildInsert(ctx.isMysql(), targetSchema, targetTable, items.get(i)));
                } catch (IllegalArgumentException e) {
                    throw userError(prefixItem(no, e.getMessage()), e);
                }
            }
            return executeBatch(ctx, "insert_row", "insert", targetSchema, targetTable, statements);
        });
    }

    /** 批量更新；items 每项为 {where, values}，两者均必填且非空。 */
    public Map<String, Object> updateRows(String datasourceId, String schema, String table,
                                          List<Map<String, Object>> items) {
        return registry.call(datasourceId, ctx -> {
            requireWritable(ctx, "update_row");
            String targetTable = requireTable(table);
            validateItems(items);
            List<Map<String, Object>> wheres = new ArrayList<>(items.size());
            List<Map<String, Object>> valueRows = new ArrayList<>(items.size());
            for (int i = 0; i < items.size(); i++) {
                int no = i + 1;
                Map<String, Object> where = requireSubMap(items.get(i), "where", no);
                Map<String, Object> values = requireSubMap(items.get(i), "values", no);
                validateScalarMap(where, "where", no);
                validateScalarMap(values, "values", no);
                wheres.add(where);
                valueRows.add(values);
            }
            String targetSchema = resolveSchema(ctx, schema);
            List<WriteSqlBuilder.SqlWithParams> statements = new ArrayList<>(items.size());
            for (int i = 0; i < items.size(); i++) {
                int no = i + 1;
                try {
                    statements.add(WriteSqlBuilder.buildUpdate(ctx.isMysql(), targetSchema, targetTable,
                            valueRows.get(i), wheres.get(i)));
                } catch (IllegalArgumentException e) {
                    throw userError(prefixItem(no, e.getMessage()), e);
                }
            }
            return executeBatch(ctx, "update_row", "update", targetSchema, targetTable, statements);
        });
    }

    /** 批量删除；items 每项为 {where}，where 必填且非空。 */
    public Map<String, Object> deleteRows(String datasourceId, String schema, String table,
                                          List<Map<String, Object>> items) {
        return registry.call(datasourceId, ctx -> {
            requireWritable(ctx, "delete_row");
            String targetTable = requireTable(table);
            validateItems(items);
            List<Map<String, Object>> wheres = new ArrayList<>(items.size());
            for (int i = 0; i < items.size(); i++) {
                int no = i + 1;
                Map<String, Object> where = requireSubMap(items.get(i), "where", no);
                validateScalarMap(where, "where", no);
                wheres.add(where);
            }
            String targetSchema = resolveSchema(ctx, schema);
            List<WriteSqlBuilder.SqlWithParams> statements = new ArrayList<>(items.size());
            for (int i = 0; i < items.size(); i++) {
                int no = i + 1;
                try {
                    statements.add(WriteSqlBuilder.buildDelete(ctx.isMysql(), targetSchema, targetTable, wheres.get(i)));
                } catch (IllegalArgumentException e) {
                    throw userError(prefixItem(no, e.getMessage()), e);
                }
            }
            return executeBatch(ctx, "delete_row", "delete", targetSchema, targetTable, statements);
        });
    }

    /** 执行单条表级 DDL；仅可写源，DML/查询/库级系统级语句被拒。 */
    public Map<String, Object> executeDdl(String datasourceId, String sql) {
        return registry.call(datasourceId, ctx -> {
            requireWritable(ctx, "execute_ddl");
            String validated = SqlGuard.validateDdl(sql);
            String ddlType = firstKeyword(validated);
            try {
                ctx.jdbcTemplate().execute(validated);
            } catch (Exception e) {
                throw userError("DDL 执行失败（数据源 " + ctx.id() + "）: " + rootMessage(e), e);
            }
            log.info("[write] tool=execute_ddl datasource={} ddlType={} sqlSummary={}",
                    ctx.id(), ddlType, abbreviate(validated, 500));

            Map<String, Object> out = new LinkedHashMap<>();
            out.put("kind", "ddl");
            out.put("tool", "execute_ddl");
            out.put("ddlType", ddlType);
            out.put("executed", true);
            out.put("message", "DDL 执行成功");
            out.put("connection", ConnectionInfoService.snapshot(ctx));
            return out;
        });
    }

    private void requireWritable(DataSourceContext ctx, String tool) {
        if (ctx.readOnly()) {
            throw new IllegalArgumentException("数据源 " + ctx.id() + " 为只读，禁止写操作（" + tool
                    + "）；如确认可写请在 datasources.yaml 为该源设置 read-only: false");
        }
    }

    /** 表名在 schema 解析与任何 JDBC 访问之前校验。 */
    private String requireTable(String table) {
        if (!StringUtils.hasText(table)) {
            throw new IllegalArgumentException("表名不能为空");
        }
        return table.trim();
    }

    private void validateItems(List<Map<String, Object>> items) {
        if (items == null || items.isEmpty()) {
            throw new IllegalArgumentException("items 不能为空，至少提供 1 项");
        }
        if (items.size() > MAX_BATCH_ITEMS) {
            throw new IllegalArgumentException("单次最多 " + MAX_BATCH_ITEMS + " 项，当前 " + items.size()
                    + " 项；请分批调用");
        }
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i) == null) {
                throw new IllegalArgumentException("第 " + (i + 1) + " 项不能为空");
            }
        }
    }

    private String resolveSchema(DataSourceContext ctx, String schema) {
        String target = StringUtils.hasText(schema) ? schema.trim() : ctx.catalogDialect().defaultSchema();
        if (StringUtils.hasText(target)) {
            return target;
        }
        String available;
        try {
            List<String> names = ctx.catalogDialect().listSchemas().stream()
                    .map(row -> String.valueOf(row.get("schema_name")))
                    .limit(20)
                    .collect(Collectors.toList());
            available = names.isEmpty() ? "（无）" : String.join(", ", names);
        } catch (Exception e) {
            available = "（查询失败：" + e.getMessage() + "）";
        }
        throw new IllegalArgumentException("未选定 database；请传 schema 参数或在 JDBC URL 中指定库名。"
                + "当前可用 database: " + available);
    }

    private Map<String, Object> requireSubMap(Map<String, Object> item, String key, int itemNo) {
        Object raw = item.get(key);
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("第 " + itemNo + " 项缺少 " + key + " 对象");
        }
        if (map.isEmpty()) {
            throw new IllegalArgumentException("第 " + itemNo + " 项的 " + key + " 不能为空");
        }
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (!(entry.getKey() instanceof String column) || !StringUtils.hasText(column)) {
                throw new IllegalArgumentException("第 " + itemNo + " 项的 " + key + " 存在空列名");
            }
            out.put(column, entry.getValue());
        }
        return out;
    }

    private String prefixItem(int itemNo, String message) {
        String prefix = "第 " + itemNo + " 项";
        return message.startsWith(prefix) ? message : prefix + "参数错误：" + message;
    }

    /** 连库前校验列名与标量值（与 WriteSqlBuilder 的约束保持一致）。 */
    private void validateScalarMap(Map<String, Object> map, String label, int itemNo) {
        if (map == null || map.isEmpty()) {
            throw new IllegalArgumentException("第 " + itemNo + " 项的 " + label + " 不能为空");
        }
        for (Map.Entry<String, Object> entry : map.entrySet()) {
            if (!StringUtils.hasText(entry.getKey())) {
                throw new IllegalArgumentException("第 " + itemNo + " 项的 " + label + " 存在空列名");
            }
            Object value = entry.getValue();
            if (value == null || value instanceof String || value instanceof Number || value instanceof Boolean) {
                continue;
            }
            throw new IllegalArgumentException("第 " + itemNo + " 项的 " + label + " 字段 " + entry.getKey()
                    + " 的值只支持标量（字符串/数字/布尔/null）");
        }
    }

    private Map<String, Object> executeBatch(DataSourceContext ctx, String tool, String kind,
                                             String schema, String table,
                                             List<WriteSqlBuilder.SqlWithParams> statements) {
        int totalAffected = 0;
        int current = 1;
        String phase = "execute";
        boolean committed = false;
        boolean rollbackAttempted = false;
        Connection connection = DataSourceUtils.getConnection(ctx.dataSource());
        boolean originalAutoCommit = true;
        try {
            originalAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            for (int i = 0; i < statements.size(); i++) {
                current = i + 1;
                WriteSqlBuilder.SqlWithParams statement = statements.get(i);
                try (PreparedStatement ps = connection.prepareStatement(statement.sql())) {
                    ps.setQueryTimeout(Math.max(1, ctx.queryTimeoutSeconds()));
                    List<Object> params = statement.params();
                    for (int j = 0; j < params.size(); j++) {
                        ps.setObject(j + 1, params.get(j));
                    }
                    totalAffected += ps.executeUpdate();
                }
            }
            phase = "commit";
            connection.commit();
            committed = true;
        } catch (Throwable e) {
            rollbackAttempted = true;
            String rollbackError = rollbackQuietly(connection, ctx, tool);
            if (e instanceof Error error) {
                throw error;
            }
            throw userError(batchFailureMessage(phase, current, rollbackError, e), e);
        } finally {
            if (!committed && !rollbackAttempted) {
                rollbackQuietly(connection, ctx, tool);
            }
            try {
                connection.setAutoCommit(originalAutoCommit);
            } catch (Exception ignored) {
                // 连接可能已坏，交给 releaseConnection
            }
            DataSourceUtils.releaseConnection(connection, ctx.dataSource());
        }

        String sqlSummary = abbreviate(statements.get(0).sql(), 500);
        log.info("[write] tool={} datasource={} schema={} table={} itemCount={} affectedRows={} sqlSummary={}",
                tool, ctx.id(), schema, table, statements.size(), totalAffected, sqlSummary);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("kind", kind);
        out.put("tool", tool);
        out.put("schema", schema);
        out.put("table", table);
        out.put("itemCount", statements.size());
        out.put("affectedRows", totalAffected);
        out.put("connection", ConnectionInfoService.snapshot(ctx));
        return out;
    }

    /** 回滚并返回回滚错误消息（成功返回 null）。 */
    private String rollbackQuietly(Connection connection, DataSourceContext ctx, String tool) {
        try {
            connection.rollback();
            return null;
        } catch (Exception rollbackError) {
            log.warn("[write] rollback failed datasource={} tool={}: {}", ctx.id(), tool, rollbackError.getMessage());
            return StringUtils.hasText(rollbackError.getMessage())
                    ? rollbackError.getMessage()
                    : rollbackError.getClass().getSimpleName();
        }
    }

    /**
     * 面向 AI 的错误不挂 cause 链：Spring AI 的 MCP 工具回调会取最深 cause 的 message 返回，
     * 挂上 JDBC 原因会覆盖我们给出的“第 N 项/已回滚全部/数据源只读”等提示；原因放进 suppressed 保留诊断信息。
     */
    private static IllegalArgumentException userError(String message, IllegalArgumentException cause) {
        IllegalArgumentException error = new IllegalArgumentException(message);
        if (cause != null) {
            error.addSuppressed(cause);
        }
        return error;
    }

    private static IllegalStateException userError(String message, Throwable cause) {
        IllegalStateException error = new IllegalStateException(message);
        if (cause != null) {
            error.addSuppressed(cause);
        }
        return error;
    }

    /** 按失败阶段与回滚结果生成错误信息，回滚失败时不谎称“已回滚全部”。 */
    private static String batchFailureMessage(String phase, int current, String rollbackError, Throwable cause) {
        String reason = rootMessage(cause);
        if (rollbackError != null) {
            String stage = "commit".equals(phase) ? "提交失败" : "执行失败（第 " + current + " 项）";
            return "批量" + stage + "，回滚失败，数据可能部分已提交: " + reason + "；回滚错误: " + rollbackError;
        }
        if ("commit".equals(phase)) {
            return "批量提交失败，已回滚全部: " + reason;
        }
        return "批量执行失败（第 " + current + " 项），已回滚全部: " + reason;
    }

    private static String firstKeyword(String sql) {
        String trimmed = sql.trim();
        int end = 0;
        while (end < trimmed.length() && !Character.isWhitespace(trimmed.charAt(end))) {
            end++;
        }
        return trimmed.substring(0, end).toUpperCase(java.util.Locale.ROOT);
    }

    /** 摘要日志用：压缩空白并截断，避免日志过长；CRUD 模板只含占位符，不含字段值。 */
    private static String abbreviate(String text, int maxLength) {
        String compact = text.replaceAll("\\s+", " ").trim();
        if (compact.length() <= maxLength) {
            return compact;
        }
        return compact.substring(0, maxLength) + "…";
    }

    /** 取最内层异常消息，避免把 JDBC 包装层整段丢给 AI。 */
    private static String rootMessage(Throwable e) {
        Throwable current = e;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        String message = current.getMessage();
        return StringUtils.hasText(message) ? message : current.getClass().getSimpleName();
    }
}
