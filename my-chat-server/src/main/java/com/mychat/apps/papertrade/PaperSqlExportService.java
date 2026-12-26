package com.mychat.apps.papertrade;

import com.mychat.apps.papertrade.entity.vo.PaperHistoryExportVO;
import com.mychat.apps.papertrade.entity.vo.PaperSqlExportVO;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** 历史表白名单全表导出：SQL INSERT、CSV、TXT 与多表总导出。 */
@Service
public class PaperSqlExportService {

    private static final DateTimeFormatter FILE_TS = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");
    private static final DateTimeFormatter SQL_TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** 固定顺序，保证单表下拉和总导出内容可复现。 */
    private static final List<String> ALLOWED_TABLES = List.of(
            "paper_stage_summary",
            "paper_ai_decision",
            "paper_ai_run",
            "paper_research_run",
            "paper_research_note",
            "paper_warehouse_analyst_run",
            "paper_warehouse_cleanup_run",
            "paper_trade_evaluator_run",
            "paper_trade_fill",
            "paper_cash_ledger",
            "paper_equity_snapshot");
    private static final Set<String> ALLOWED = Set.copyOf(ALLOWED_TABLES);

    private final DataSource dataSource;

    public PaperSqlExportService(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /** 兼容旧调用：单表导出 INSERT.sql。 */
    public PaperSqlExportVO exportTable(String rawTable) {
        TableData table = readTable(normalizeTable(rawTable));
        String timestamp = LocalDateTime.now().format(FILE_TS);
        return new PaperSqlExportVO(table.name(),
                table.name() + "_" + timestamp + ".sql", buildSql(table));
    }

    /** 单表导出，支持 sql / csv / txt。 */
    public PaperHistoryExportVO exportTable(String rawTable, String rawFormat) {
        String table = normalizeTable(rawTable);
        String format = normalizeFormat(rawFormat);
        TableData data = readTable(table);
        String timestamp = LocalDateTime.now().format(FILE_TS);
        if ("csv".equals(format)) {
            return new PaperHistoryExportVO(table, format, table + "_" + timestamp + ".csv",
                    "text/csv;charset=utf-8", "text", buildCsv(List.of(data)));
        }
        if ("txt".equals(format)) {
            return new PaperHistoryExportVO(table, format, table + "_" + timestamp + ".txt",
                    "text/plain;charset=utf-8", "text", buildTxt(List.of(data)));
        }
        return new PaperHistoryExportVO(table, format, table + "_" + timestamp + ".sql",
                "application/sql;charset=utf-8", "text", buildSql(data));
    }

    /** 总导出全部白名单表（含空表），支持 sql / txt / csv（CSV 为多文件 ZIP）。 */
    public PaperHistoryExportVO exportAll(String rawFormat) {
        String format = normalizeFormat(rawFormat);
        String timestamp = LocalDateTime.now().format(FILE_TS);
        List<TableData> tables = new ArrayList<>();
        for (String table : ALLOWED_TABLES) {
            tables.add(readTable(table));
        }
        if ("csv".equals(format)) {
            try {
                byte[] zip = buildCsvZip(tables, timestamp);
                return new PaperHistoryExportVO("ALL", format, "paper_history_csv_" + timestamp + ".zip",
                        "application/zip", "base64", Base64.getEncoder().encodeToString(zip));
            } catch (Exception e) {
                throw new IllegalStateException("导出失败: " + e.getMessage(), e);
            }
        }
        String filename = "paper_history_all_" + timestamp + (("txt".equals(format)) ? ".txt" : ".sql");
        String contentType = "txt".equals(format)
                ? "text/plain;charset=utf-8" : "application/sql;charset=utf-8";
        String content = "txt".equals(format) ? buildTxt(tables) : buildAllSql(tables);
        return new PaperHistoryExportVO("ALL", format, filename, contentType, "text", content);
    }

    /** 允许导出的表清单（只读，固定顺序）。 */
    public Map<String, String> allowedTables() {
        Map<String, String> map = new LinkedHashMap<>();
        for (String table : ALLOWED_TABLES) {
            map.put(table, table);
        }
        return map;
    }

    /** 校验表名并统一小写。 */
    private static String normalizeTable(String rawTable) {
        String table = rawTable == null ? "" : rawTable.trim().toLowerCase();
        if (!ALLOWED.contains(table)) {
            throw new IllegalArgumentException("不支持导出该表");
        }
        return table;
    }

    /** 校验导出格式；空值按旧行为回退 sql。 */
    private static String normalizeFormat(String rawFormat) {
        String format = rawFormat == null || rawFormat.isBlank() ? "sql" : rawFormat.trim().toLowerCase();
        if (!"sql".equals(format) && !"csv".equals(format) && !"txt".equals(format)) {
            throw new IllegalArgumentException("不支持导出格式: " + rawFormat);
        }
        return format;
    }

    /** 读取整表元数据与数据；空表也保留列定义。 */
    private TableData readTable(String table) {
        try (Connection conn = dataSource.getConnection();
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT * FROM " + table)) {
            ResultSetMetaData meta = rs.getMetaData();
            int cols = meta.getColumnCount();
            List<Column> columns = new ArrayList<>(cols);
            for (int i = 1; i <= cols; i++) {
                columns.add(new Column(meta.getColumnName(i), meta.getColumnType(i)));
            }
            List<Object[]> rows = new ArrayList<>();
            while (rs.next()) {
                Object[] row = new Object[cols];
                for (int i = 0; i < cols; i++) {
                    row[i] = rs.getObject(i + 1);
                }
                rows.add(row);
            }
            return new TableData(table, List.copyOf(columns), List.copyOf(rows));
        } catch (Exception e) {
            throw new IllegalStateException("导出失败: " + e.getMessage(), e);
        }
    }

    /** 单表 SQL：注释 + INSERT，空表保留注释。 */
    private String buildSql(TableData table) {
        StringBuilder sql = new StringBuilder();
        sql.append("-- export ").append(table.name()).append(' ')
                .append(LocalDateTime.now().format(SQL_TS)).append('\n');
        appendInsertRows(sql, table);
        return sql.toString();
    }

    /** 多表 SQL：逐表注释 + INSERT，包含空表注释段。 */
    private String buildAllSql(List<TableData> tables) {
        StringBuilder sql = new StringBuilder();
        sql.append("-- export all paper history tables ")
                .append(LocalDateTime.now().format(SQL_TS)).append('\n');
        for (TableData table : tables) {
            sql.append("\n-- ===== ").append(table.name()).append(" (").append(table.rows().size())
                    .append(" rows) =====\n");
            appendInsertRows(sql, table);
        }
        return sql.toString();
    }

    /** 按行追加 INSERT；0 行表写明确空表注释。 */
    private void appendInsertRows(StringBuilder sql, TableData table) {
        if (table.rows().isEmpty()) {
            sql.append("-- empty table\n");
            return;
        }
        for (Object[] row : table.rows()) {
            sql.append("INSERT INTO ").append(table.name()).append(" (");
            for (int i = 0; i < table.columns().size(); i++) {
                if (i > 0) {
                    sql.append(", ");
                }
                sql.append(quoteIdent(table.columns().get(i).name()));
            }
            sql.append(") VALUES (");
            for (int i = 0; i < table.columns().size(); i++) {
                if (i > 0) {
                    sql.append(", ");
                }
                sql.append(sqlLiteral(row[i], table.columns().get(i).jdbcType()));
            }
            sql.append(");\n");
        }
    }

    /** CSV 总导出：每表一个 UTF-8 BOM 文件，空表仍生成仅含表头的 CSV；返回 ZIP 字节。 */
    private byte[] buildCsvZip(List<TableData> tables, String timestamp) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
            StringBuilder manifest = new StringBuilder();
            manifest.append("table,rows,columns\n");
            for (TableData table : tables) {
                zip.putNextEntry(new ZipEntry(table.name() + ".csv"));
                zip.write(buildCsv(List.of(table)).getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
                manifest.append(table.name()).append(',').append(table.rows().size()).append(',')
                        .append(table.columns().size()).append('\n');
            }
            zip.putNextEntry(new ZipEntry("manifest.csv"));
            zip.write(("\uFEFF" + manifest).getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return bytes.toByteArray();
    }

    /** CSV：UTF-8 BOM + 表头 + 全表行；值按 RFC4180 转义。 */
    private static String buildCsv(List<TableData> tables) {
        StringBuilder csv = new StringBuilder("\uFEFF");
        boolean firstTable = true;
        for (TableData table : tables) {
            if (!firstTable) {
                csv.append("\r\n");
            }
            firstTable = false;
            for (int i = 0; i < table.columns().size(); i++) {
                if (i > 0) {
                    csv.append(',');
                }
                csv.append(csvValue(table.columns().get(i).name()));
            }
            csv.append("\r\n");
            for (Object[] row : table.rows()) {
                for (int i = 0; i < table.columns().size(); i++) {
                    if (i > 0) {
                        csv.append(',');
                    }
                    csv.append(csvValue(row[i]));
                }
                csv.append("\r\n");
            }
        }
        return csv.toString();
    }

    /** TXT：逐表分区；空表仍输出表头与 (0 rows)。 */
    private static String buildTxt(List<TableData> tables) {
        StringBuilder txt = new StringBuilder();
        txt.append("Paper 历史记录导出\n");
        txt.append("导出时间：").append(LocalDateTime.now().format(SQL_TS)).append('\n');
        txt.append("表数量：").append(tables.size()).append("\n\n");
        for (TableData table : tables) {
            txt.append("===== ").append(table.name()).append(" (").append(table.rows().size())
                    .append(" rows) =====\n");
            for (int i = 0; i < table.columns().size(); i++) {
                if (i > 0) {
                    txt.append('\t');
                }
                txt.append(table.columns().get(i).name());
            }
            txt.append('\n');
            if (table.rows().isEmpty()) {
                txt.append("(0 rows)\n\n");
                continue;
            }
            for (Object[] row : table.rows()) {
                for (int i = 0; i < table.columns().size(); i++) {
                    if (i > 0) {
                        txt.append('\t');
                    }
                    txt.append(txtValue(row[i]));
                }
                txt.append('\n');
            }
            txt.append('\n');
        }
        return txt.toString();
    }

    private static String csvValue(Object value) {
        if (value == null) {
            return "";
        }
        String text = String.valueOf(value);
        if (text.indexOf(',') >= 0 || text.indexOf('"') >= 0
                || text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0) {
            return '"' + text.replace("\"", "\"\"") + '"';
        }
        return text;
    }

    private static String txtValue(Object value) {
        if (value == null) {
            return "NULL";
        }
        return String.valueOf(value).replace('\t', ' ').replace('\n', ' ').replace('\r', ' ');
    }

    private static String quoteIdent(String name) {
        return "\"" + name.replace("\"", "\"\"") + "\"";
    }

    /** 按 JDBC 类型写成 PostgreSQL 字面量。 */
    private static String sqlLiteral(Object value, int jdbcType) {
        if (value == null) {
            return "NULL";
        }
        return switch (jdbcType) {
            case Types.BOOLEAN, Types.BIT -> {
                if (value instanceof Boolean b) {
                    yield b ? "TRUE" : "FALSE";
                }
                String text = String.valueOf(value).toLowerCase();
                yield ("true".equals(text) || "1".equals(text) || "t".equals(text)) ? "TRUE" : "FALSE";
            }
            case Types.SMALLINT, Types.INTEGER, Types.BIGINT -> {
                if (value instanceof Number n) {
                    yield String.valueOf(n.longValue());
                }
                yield String.valueOf(value);
            }
            case Types.NUMERIC, Types.DECIMAL, Types.REAL, Types.FLOAT, Types.DOUBLE -> {
                if (value instanceof Number n) {
                    yield new BigDecimal(n.toString()).toPlainString();
                }
                yield quoteLiteral(String.valueOf(value));
            }
            case Types.DATE -> (value instanceof Date d) ? "'" + d.toLocalDate() + "'"
                    : (value instanceof java.time.LocalDate d) ? "'" + d + "'"
                    : (value instanceof Timestamp ts) ? "'" + ts.toLocalDateTime().toLocalDate() + "'"
                    : quoteLiteral(String.valueOf(value));
            case Types.TIMESTAMP, Types.TIMESTAMP_WITH_TIMEZONE -> {
                if (value instanceof Timestamp ts) {
                    yield "'" + ts.toLocalDateTime().format(SQL_TS) + "'";
                }
                if (value instanceof java.time.LocalDateTime t) {
                    yield "'" + t.format(SQL_TS) + "'";
                }
                yield quoteLiteral(String.valueOf(value));
            }
            default -> quoteLiteral(String.valueOf(value));
        };
    }

    private static String quoteLiteral(String s) {
        return "'" + s.replace("'", "''") + "'";
    }

    private record Column(String name, int jdbcType) {
    }

    private record TableData(String name, List<Column> columns, List<Object[]> rows) {
    }
}
