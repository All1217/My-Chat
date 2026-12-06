package com.mcpserver.service;

import com.mcpserver.config.DataSourceContext;
import com.mcpserver.config.DataSourceRegistry;
import com.mcpserver.sql.SqlGuard;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Service;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 在指定数据源上执行受 SqlGuard 约束的 SQL，并限制行数、超时、脱敏与截断。 */
@Service
public class DatabaseQueryService {

    private final DataSourceRegistry registry;
    private final ResultSanitizer resultSanitizer;

    public DatabaseQueryService(DataSourceRegistry registry, ResultSanitizer resultSanitizer) {
        this.registry = registry;
        this.resultSanitizer = resultSanitizer;
    }

    /** 校验并在目标数据源执行 SQL；maxRowsOverride 为空则用该源上限。 */
    public Map<String, Object> execute(String datasourceId, String sql, Integer maxRowsOverride) {
        return registry.call(datasourceId, ctx -> executeOn(ctx, sql, maxRowsOverride));
    }

    /** 单源执行：按该源只读策略校验，再分派 query / update。 */
    private Map<String, Object> executeOn(DataSourceContext ctx, String sql, Integer maxRowsOverride) {
        String validated = SqlGuard.validate(sql, ctx.readOnly());
        if (SqlGuard.isQuery(validated)) {
            return executeQuery(ctx, validated, resolveMaxRows(ctx, maxRowsOverride));
        }
        return executeUpdate(ctx, validated);
    }

    /** 本次最大行数：不超过该源上限。 */
    private int resolveMaxRows(DataSourceContext ctx, Integer maxRowsOverride) {
        int global = Math.max(1, ctx.maxRows());
        if (maxRowsOverride == null || maxRowsOverride <= 0) {
            return global;
        }
        return Math.min(maxRowsOverride, global);
    }

    /** 非查询类执行（仅 readOnly=false 的源可达）。 */
    private Map<String, Object> executeUpdate(DataSourceContext ctx, String sql) {
        int updated = ctx.jdbcTemplate().update(sql);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("kind", "update");
        out.put("updatedRows", updated);
        out.put("readOnly", ctx.readOnly());
        out.put("connection", ConnectionInfoService.snapshot(ctx));
        return out;
    }

    /**
     * 查询类执行：手动 Statement 以设置超时与 maxRows，再脱敏截断。
     *
     * <p>只读源在连接层加一道数据库级兜底：PG 用只读事务、MySQL 用会话级只读，
     * 挡住 SqlGuard 可能漏掉的写法（例如 WITH 体内嵌 DELETE）。
     */
    private Map<String, Object> executeQuery(DataSourceContext ctx, String sql, int maxRows) {
        Connection connection = DataSourceUtils.getConnection(ctx.dataSource());
        boolean readOnlyTx = false;
        try {
            readOnlyTx = beginReadOnlyIfNeeded(ctx, connection);
            Map<String, Object> out = runQuery(ctx, connection, sql, maxRows);
            if (readOnlyTx) {
                connection.rollback();
            }
            return out;
        } catch (Exception e) {
            throw new IllegalStateException("SQL 执行失败（数据源 " + ctx.id() + "）: " + e.getMessage(), e);
        } finally {
            if (readOnlyTx) {
                try {
                    connection.rollback();
                } catch (Exception ignored) {
                    // 连接已坏时忽略，交给 releaseConnection
                }
            }
            DataSourceUtils.releaseConnection(connection, ctx.dataSource());
        }
    }

    /** 只读源进入数据库级只读；返回是否开启了需回滚的只读事务。 */
    private boolean beginReadOnlyIfNeeded(DataSourceContext ctx, Connection connection) {
        if (!ctx.readOnly()) {
            return false;
        }
        if (ctx.isMysql()) {
            // MySQL：会话级只读（失败则忽略，仍靠 SqlGuard）
            try (Statement session = connection.createStatement()) {
                session.execute("SET SESSION TRANSACTION READ ONLY");
            } catch (Exception ignored) {
                // 部分账号/版本不支持
            }
            return false;
        }
        // PostgreSQL：关自动提交 + 只读事务，写操作会被数据库直接拒绝
        try {
            connection.setAutoCommit(false);
            connection.setReadOnly(true);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    /** 真正执行并组装结果。 */
    private Map<String, Object> runQuery(DataSourceContext ctx, Connection connection, String sql, int maxRows)
            throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.setQueryTimeout(Math.max(1, ctx.queryTimeoutSeconds()));
            statement.setMaxRows(maxRows);
            boolean hasResult = statement.execute(sql);
            List<Map<String, Object>> rows = new ArrayList<>();
            if (hasResult) {
                try (ResultSet rs = statement.getResultSet()) {
                    ResultSetMetaData meta = rs.getMetaData();
                    int columnCount = meta.getColumnCount();
                    while (rs.next()) {
                        Map<String, Object> row = new LinkedHashMap<>();
                        for (int i = 1; i <= columnCount; i++) {
                            row.put(meta.getColumnLabel(i), rs.getObject(i));
                        }
                        rows.add(row);
                    }
                }
            }
            Map<String, Object> sanitizeMeta = resultSanitizer.sanitize(rows, ctx.maxCellLength());
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("kind", "query");
            out.put("count", rows.size());
            out.put("maxRows", maxRows);
            out.putAll(sanitizeMeta);
            out.put("rows", rows);
            out.put("connection", ConnectionInfoService.snapshot(ctx));
            return out;
        }
    }
}
