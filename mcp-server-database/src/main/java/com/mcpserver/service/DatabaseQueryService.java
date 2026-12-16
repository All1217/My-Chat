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

/** 在指定数据源上执行受 SqlGuard 约束的只读 SQL，并限制行数、超时、脱敏与截断。 */
@Service
public class DatabaseQueryService {

    private final DataSourceRegistry registry;
    private final ResultSanitizer resultSanitizer;

    public DatabaseQueryService(DataSourceRegistry registry, ResultSanitizer resultSanitizer) {
        this.registry = registry;
        this.resultSanitizer = resultSanitizer;
    }

    /** 校验并在目标数据源执行只读 SQL；maxRowsOverride 为空则用该源上限。 */
    public Map<String, Object> execute(String datasourceId, String sql, Integer maxRowsOverride) {
        return registry.call(datasourceId, ctx -> executeOn(ctx, sql, maxRowsOverride));
    }

    /** 单源执行：execute_sql 固定只读（即使数据源 read-only=false 也不允许写）。 */
    private Map<String, Object> executeOn(DataSourceContext ctx, String sql, Integer maxRowsOverride) {
        String validated = SqlGuard.validate(sql, true);
        return executeQuery(ctx, validated, resolveMaxRows(ctx, maxRowsOverride));
    }

    /** 本次最大行数：不超过该源上限。 */
    private int resolveMaxRows(DataSourceContext ctx, Integer maxRowsOverride) {
        int global = Math.max(1, ctx.maxRows());
        if (maxRowsOverride == null || maxRowsOverride <= 0) {
            return global;
        }
        return Math.min(maxRowsOverride, global);
    }

    /**
     * 查询类执行：手动 Statement 以设置超时与 maxRows，再脱敏截断。
     *
     * <p>execute_sql 在任何源上都固定只读，因此始终加一道数据库级只读兜底：
     * PG 用只读事务、MySQL 用只读事务/会话只读，挡住 SqlGuard 可能漏掉的写法
     * （例如 WITH 体内嵌 DELETE）。连接归还池前恢复 autoCommit / readOnly 状态，
     * 避免污染同一连接池上的写工具。
     */
    private Map<String, Object> executeQuery(DataSourceContext ctx, String sql, int maxRows) {
        Connection connection = DataSourceUtils.getConnection(ctx.dataSource());
        boolean originalAutoCommit = true;
        boolean originalReadOnly = false;
        boolean rawSessionReadOnly = false;
        boolean began = false;
        try {
            originalAutoCommit = connection.getAutoCommit();
            originalReadOnly = connection.isReadOnly();
            connection.setAutoCommit(false);
            try {
                connection.setReadOnly(true);
            } catch (Exception ignored) {
                // 部分账号/版本不支持 setReadOnly；MySQL 退回会话级只读
                if (ctx.isMysql()) {
                    try (Statement session = connection.createStatement()) {
                        session.execute("SET SESSION TRANSACTION READ ONLY");
                        rawSessionReadOnly = true;
                    } catch (Exception ignoredToo) {
                        // 仍由 SqlGuard 兜底
                    }
                }
            }
            began = true;
            Map<String, Object> out = runQuery(ctx, connection, sql, maxRows);
            connection.rollback();
            began = false;
            return out;
        } catch (Exception e) {
            if (began) {
                try {
                    connection.rollback();
                } catch (Exception ignored) {
                    // 交给 releaseConnection
                }
            }
            throw new IllegalStateException("SQL 执行失败（数据源 " + ctx.id() + "）: " + e.getMessage(), e);
        } finally {
            if (rawSessionReadOnly) {
                try (Statement session = connection.createStatement()) {
                    session.execute("SET SESSION TRANSACTION READ WRITE");
                } catch (Exception ignored) {
                    // 连接可能已坏
                }
            }
            try {
                connection.setReadOnly(originalReadOnly);
            } catch (Exception ignored) {
                // 连接可能已坏
            }
            try {
                connection.setAutoCommit(originalAutoCommit);
            } catch (Exception ignored) {
                // 连接可能已坏
            }
            DataSourceUtils.releaseConnection(connection, ctx.dataSource());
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
