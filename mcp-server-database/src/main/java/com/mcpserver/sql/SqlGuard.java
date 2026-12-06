package com.mcpserver.sql;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * SQL 安全校验：拦截多语句、注释绕过与只读模式下的写操作。
 */
public final class SqlGuard {

    private static final Pattern BLOCK_COMMENT = Pattern.compile("/\\*.*?\\*/", Pattern.DOTALL);
    private static final Pattern LINE_COMMENT = Pattern.compile("--.*?$", Pattern.MULTILINE);
    private static final Pattern DANGEROUS = Pattern.compile(
            "(?i)\\b(drop\\s+database|drop\\s+schema|alter\\s+system|copy\\s+.*\\bto\\b|pg_read_file|lo_import|load_file\\s*\\(|into\\s+outfile|into\\s+dumpfile)\\b");

    /** EXPLAIN 头部：可选括号参数 + 后续语句，用于识别 ANALYZE 包裹。 */
    private static final Pattern EXPLAIN_HEAD = Pattern.compile("(?is)^\\s*explain\\s*(?:\\(([^)]*)\\))?\\s*(.*)$");

    private SqlGuard() {
    }

    /**
     * 规范化并校验 SQL；通过后返回可执行文本。
     *
     * @param sql      原始 SQL
     * @param readOnly 是否只读模式
     */
    public static String validate(String sql, boolean readOnly) {
        if (sql == null || sql.isBlank()) {
            throw new IllegalArgumentException("SQL 不能为空");
        }

        // 1) 去掉注释，降低 -- / /* */ 绕过风险
        String cleaned = LINE_COMMENT.matcher(sql).replaceAll(" ");
        cleaned = BLOCK_COMMENT.matcher(cleaned).replaceAll(" ");
        cleaned = cleaned.trim();
        if (cleaned.endsWith(";")) {
            cleaned = cleaned.substring(0, cleaned.length() - 1).trim();
        }
        if (cleaned.isEmpty()) {
            throw new IllegalArgumentException("SQL 不能为空");
        }

        // 2) 禁止多语句
        if (cleaned.contains(";")) {
            throw new IllegalArgumentException("禁止一次执行多条 SQL");
        }

        // 3) 始终拦截明显危险语句
        if (DANGEROUS.matcher(cleaned).find()) {
            throw new IllegalArgumentException("禁止执行该危险 SQL");
        }

        // 4) 只读模式仅允许查询类语句（含 MySQL SHOW / DESC）
        if (readOnly && !isQuery(cleaned)) {
            throw new IllegalArgumentException("当前为只读模式，仅允许 SELECT / WITH / EXPLAIN / SHOW / DESCRIBE / DESC");
        }

        // 5) 只读模式下 EXPLAIN ANALYZE 会真实执行被包裹的语句，禁止它包裹写语句
        if (readOnly) {
            rejectExplainAnalyzeWrite(cleaned);
        }
        return cleaned;
    }

    /**
     * 拦截「EXPLAIN ANALYZE + 写语句」。
     *
     * <p>只靠首词判断时 {@code EXPLAIN ANALYZE DELETE ...} 会被当成查询执行，
     * 而 PG 的 ANALYZE 会真实执行并提交 DML，因此这里单独拆出被包裹的语句再看首词。
     */
    private static void rejectExplainAnalyzeWrite(String sql) {
        Matcher matcher = EXPLAIN_HEAD.matcher(sql);
        if (!matcher.matches()) {
            return;
        }
        String options = matcher.group(1) == null ? "" : matcher.group(1).toLowerCase(Locale.ROOT);
        String rest = matcher.group(2) == null ? "" : matcher.group(2).trim();

        // 1) ANALYZE 可能写在括号参数里，也可能直接跟在 EXPLAIN 后
        String statement;
        if (options.contains("analyze")) {
            statement = rest;
        } else if (rest.toLowerCase(Locale.ROOT).startsWith("analyze")) {
            statement = rest.substring("analyze".length()).trim();
        } else {
            return;
        }

        // 2) 只有被包裹的语句是纯查询时才放行
        String upper = statement.toUpperCase(Locale.ROOT);
        if (!upper.startsWith("SELECT") && !upper.startsWith("WITH") && !upper.startsWith("TABLE")) {
            throw new IllegalArgumentException("只读模式下禁止 EXPLAIN ANALYZE 包裹写语句（ANALYZE 会真实执行并提交）："
                    + "请去掉 ANALYZE，或改用不带 ANALYZE 的 EXPLAIN");
        }
    }

    /** 是否为查询类语句（决定用 query 还是 update）。 */
    public static boolean isQuery(String validatedSql) {
        String upper = validatedSql.toUpperCase(Locale.ROOT).trim();
        return upper.startsWith("SELECT")
                || upper.startsWith("WITH")
                || upper.startsWith("EXPLAIN")
                || upper.startsWith("SHOW")
                || upper.startsWith("DESC"); // DESC / DESCRIBE
    }
}
