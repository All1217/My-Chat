package com.mcpserver.sql;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * SQL 安全校验：拦截多语句、注释绕过、只读模式下的写操作，以及表级 DDL 白名单。
 */
public final class SqlGuard {

    private static final Pattern BLOCK_COMMENT = Pattern.compile("/\\*.*?\\*/", Pattern.DOTALL);
    private static final Pattern LINE_COMMENT = Pattern.compile("--.*?$", Pattern.MULTILINE);
    private static final Pattern DANGEROUS = Pattern.compile(
            "(?i)(?:\\bdrop\\s+database\\b|\\bdrop\\s+schema\\b|\\balter\\s+system\\b|\\bcopy\\s+.*?\\bto\\b"
                    + "|\\bpg_read_file\\b|\\blo_import\\b|\\bload_file\\s*\\(|\\binto\\s+outfile\\b|\\binto\\s+dumpfile\\b)");

    /** 表/索引/视图级 DDL 白名单（作用于去掉注释与尾部分号后的 SQL）。 */
    private static final Pattern DDL_ALLOWED = Pattern.compile(
            "(?is)^(?:"
                    + "create\\s+(?:or\\s+replace\\s+)?(?:(?:global\\s+|local\\s+)?(?:temporary|temp)\\s+)?(?:unique\\s+)?(?:table|index|view)\\b"
                    + "|alter\\s+(?:table|index|view)\\b"
                    + "|drop\\s+(?:table|index|view)\\b"
                    + "|truncate\\s+(?:table\\s+)?\\S"
                    + "|rename\\s+table\\b"
                    + "|comment\\s+on\\s+(?:table|column|view)\\b"
                    + ")");

    /** DML 首关键字：execute_ddl 拒绝并提示改用 CRUD 工具。 */
    private static final Pattern DML_START = Pattern.compile(
            "(?is)^(?:insert|update|delete|merge|replace)\\b");

    /** 查询类首关键字：execute_ddl 拒绝并提示使用 execute_sql。 */
    private static final Pattern QUERY_START = Pattern.compile(
            "(?is)^(?:select|with|explain|show|describe|desc|table|values)\\b");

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
        String cleaned = cleanAndValidate(sql);

        // 1) 只读模式仅允许查询类语句（含 MySQL SHOW / DESC）
        if (readOnly && !isQuery(cleaned)) {
            throw new IllegalArgumentException("当前为只读模式，仅允许 SELECT / WITH / EXPLAIN / SHOW / DESCRIBE / DESC");
        }

        // 2) 只读模式下 EXPLAIN ANALYZE 会真实执行被包裹的语句，禁止它包裹写语句
        if (readOnly) {
            rejectExplainAnalyzeWrite(cleaned);
        }
        return cleaned;
    }

    /**
     * 校验 execute_ddl 的单条语句：只允许表/索引/视图级 DDL。
     *
     * @param sql 原始 SQL
     * @return 去掉注释与结尾分号后的可执行 DDL
     */
    public static String validateDdl(String sql) {
        String cleaned = cleanAndValidate(sql);
        if (DML_START.matcher(cleaned).find()) {
            throw new IllegalArgumentException(
                    "execute_ddl 只接受表/索引/视图级 DDL；DML 请改用 insert_row / update_row / delete_row 工具");
        }
        if (QUERY_START.matcher(cleaned).find()) {
            throw new IllegalArgumentException(
                    "execute_ddl 只接受表/索引/视图级 DDL，不支持查询语句；查询请使用 execute_sql");
        }
        if (!DDL_ALLOWED.matcher(cleaned).find()) {
            throw new IllegalArgumentException(
                    "execute_ddl 只接受表/索引/视图级 DDL（CREATE/ALTER/DROP TABLE|INDEX|VIEW、TRUNCATE、RENAME TABLE、COMMENT ON）；"
                            + "禁止库级/系统级及其它语句");
        }
        return cleaned;
    }

    /** 清理注释、去掉单个结尾分号，并执行空语句/多语句/危险语句检查。 */
    private static String cleanAndValidate(String sql) {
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
