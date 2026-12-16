package com.mcpserver.sql;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 构建结构化增删改的参数化 SQL：
 * <ul>
 *   <li>表名 / schema / 列名按方言引用并转义；</li>
 *   <li>字段值一律走 {@code ?} 占位参数；</li>
 *   <li>where 中值为 null 的列生成 {@code IS NULL}；</li>
 *   <li>update / delete 必须提供非空 where。</li>
 * </ul>
 */
public final class WriteSqlBuilder {

    private WriteSqlBuilder() {
    }

    /** 构建结果：SQL 与按出现顺序排列的参数。 */
    public record SqlWithParams(String sql, List<Object> params) {
    }

    /** 按方言引用单个标识符；禁止空白标识符。 */
    public static String quoteIdentifier(String raw, boolean mysql) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("SQL 标识符不能为空");
        }
        String name = raw.trim();
        if (mysql) {
            return "`" + name.replace("`", "``") + "`";
        }
        return "\"" + name.replace("\"", "\"\"") + "\"";
    }

    /** 构建单行 INSERT；row 不能为空，值只能是标量或 null。 */
    public static SqlWithParams buildInsert(boolean mysql, String schema, String table,
                                            Map<String, Object> row) {
        if (row == null || row.isEmpty()) {
            throw new IllegalArgumentException("insert 的 row 不能为空");
        }
        String qualified = qualified(mysql, schema, table);
        List<String> columns = new ArrayList<>();
        List<String> placeholders = new ArrayList<>();
        List<Object> params = new ArrayList<>();
        for (Map.Entry<String, Object> entry : row.entrySet()) {
            String column = quoteIdentifier(entry.getKey(), mysql);
            columns.add(column);
            placeholders.add("?");
            params.add(requireScalar(entry.getValue(), entry.getKey()));
        }
        String sql = "INSERT INTO " + qualified + " (" + String.join(", ", columns) + ") VALUES ("
                + String.join(", ", placeholders) + ")";
        return new SqlWithParams(sql, Collections.unmodifiableList(params));
    }

    /** 构建 UPDATE；values 与 where 均不能为空。 */
    public static SqlWithParams buildUpdate(boolean mysql, String schema, String table,
                                            Map<String, Object> values, Map<String, Object> where) {
        if (values == null || values.isEmpty()) {
            throw new IllegalArgumentException("update 的 values 不能为空");
        }
        if (where == null || where.isEmpty()) {
            throw new IllegalArgumentException("update 的 where 不能为空（禁止无条件全表更新）");
        }
        String qualified = qualified(mysql, schema, table);
        List<String> assignments = new ArrayList<>();
        List<Object> params = new ArrayList<>();
        for (Map.Entry<String, Object> entry : values.entrySet()) {
            assignments.add(quoteIdentifier(entry.getKey(), mysql) + " = ?");
            params.add(requireScalar(entry.getValue(), entry.getKey()));
        }
        WhereClause whereClause = buildWhere(mysql, where);
        params.addAll(whereClause.params());
        String sql = "UPDATE " + qualified + " SET " + String.join(", ", assignments)
                + " WHERE " + whereClause.sql();
        return new SqlWithParams(sql, Collections.unmodifiableList(params));
    }

    /** 构建 DELETE；where 不能为空。 */
    public static SqlWithParams buildDelete(boolean mysql, String schema, String table,
                                            Map<String, Object> where) {
        if (where == null || where.isEmpty()) {
            throw new IllegalArgumentException("delete 的 where 不能为空（禁止无条件全表删除）");
        }
        String qualified = qualified(mysql, schema, table);
        WhereClause whereClause = buildWhere(mysql, where);
        String sql = "DELETE FROM " + qualified + " WHERE " + whereClause.sql();
        return new SqlWithParams(sql, Collections.unmodifiableList(whereClause.params()));
    }

    private static String qualified(boolean mysql, String schema, String table) {
        return quoteIdentifier(schema, mysql) + "." + quoteIdentifier(table, mysql);
    }

    private record WhereClause(String sql, List<Object> params) {
    }

    private static WhereClause buildWhere(boolean mysql, Map<String, Object> where) {
        List<String> clauses = new ArrayList<>();
        List<Object> params = new ArrayList<>();
        for (Map.Entry<String, Object> entry : where.entrySet()) {
            String column = quoteIdentifier(entry.getKey(), mysql);
            Object value = requireScalar(entry.getValue(), entry.getKey());
            if (value == null) {
                clauses.add(column + " IS NULL");
            } else {
                clauses.add(column + " = ?");
                params.add(value);
            }
        }
        return new WhereClause(String.join(" AND ", clauses), params);
    }

    /** 值仅支持标量（字符串/数字/布尔/null；Character 按字符串处理）。 */
    private static Object requireScalar(Object value, String column) {
        if (value == null || value instanceof String || value instanceof Number || value instanceof Boolean) {
            return value;
        }
        throw new IllegalArgumentException("字段 " + column + " 的值只支持标量（字符串/数字/布尔/null）");
    }
}
