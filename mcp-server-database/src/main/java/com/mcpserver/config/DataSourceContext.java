package com.mcpserver.config;

import com.mcpserver.catalog.CatalogDialect;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** 单个数据源的运行时上下文：连接池、JdbcTemplate、方言、生效策略与探活状态。 */
public class DataSourceContext implements AutoCloseable {

    private final DataSourceDef def;
    private final String id;
    private final String name;
    private final String dialect;
    private final HikariDataSource dataSource;
    private final JdbcTemplate jdbcTemplate;
    private final CatalogDialect catalogDialect;
    private final boolean readOnly;
    private final int maxRows;
    private final int maxCellLength;
    private final int queryTimeoutSeconds;

    private volatile String state = "unknown";
    private volatile String lastError;
    private volatile Instant checkedAt;

    /** 组装上下文；name 为空时回退为 id。 */
    public DataSourceContext(DataSourceDef def, String id, String dialect, HikariDataSource dataSource,
                             JdbcTemplate jdbcTemplate, CatalogDialect catalogDialect,
                             boolean readOnly, int maxRows, int maxCellLength, int queryTimeoutSeconds) {
        this.def = def;
        this.id = id;
        this.name = StringUtils.hasText(def.getName()) ? def.getName() : id;
        this.dialect = dialect;
        this.dataSource = dataSource;
        this.jdbcTemplate = jdbcTemplate;
        this.catalogDialect = catalogDialect;
        this.readOnly = readOnly;
        this.maxRows = maxRows;
        this.maxCellLength = maxCellLength;
        this.queryTimeoutSeconds = queryTimeoutSeconds;
    }

    /** 静态配置。 */
    public DataSourceDef def() {
        return def;
    }

    /** 数据源 id（工具 datasource 参数取值）。 */
    public String id() {
        return id;
    }

    /** 展示名。 */
    public String name() {
        return name;
    }

    /** 方言：postgresql | mysql。 */
    public String dialect() {
        return dialect;
    }

    /** 是否 MySQL 方言。 */
    public boolean isMysql() {
        return "mysql".equals(dialect);
    }

    /** 连接池；仅供注册表关闭时使用。 */
    public HikariDataSource dataSource() {
        return dataSource;
    }

    /** 该源的 JdbcTemplate。 */
    public JdbcTemplate jdbcTemplate() {
        return jdbcTemplate;
    }

    /** 该源的目录方言。 */
    public CatalogDialect catalogDialect() {
        return catalogDialect;
    }

    /** 生效的只读策略（按源覆盖后）。 */
    public boolean readOnly() {
        return readOnly;
    }

    /** 生效的最大行数。 */
    public int maxRows() {
        return maxRows;
    }

    /** 生效的单单元格截断长度。 */
    public int maxCellLength() {
        return maxCellLength;
    }

    /** 生效的查询超时秒数。 */
    public int queryTimeoutSeconds() {
        return queryTimeoutSeconds;
    }

    /** 最近一次探活/调用结果：up | down | unknown。 */
    public String state() {
        return state;
    }

    /** 探活失败原因；成功时清空。 */
    public String lastError() {
        return lastError;
    }

    /** 最近一次状态更新时间。 */
    public Instant checkedAt() {
        return checkedAt;
    }

    /** 标记可用；调用成功时也会刷新，覆盖「启动时库没开、后来起来了」。 */
    public void markUp() {
        this.state = "up";
        this.lastError = null;
        this.checkedAt = Instant.now();
    }

    /** 标记不可用并记录原因；不抛出。 */
    public void markDown(String error) {
        this.state = "down";
        this.lastError = error;
        this.checkedAt = Instant.now();
    }

    /** 供 list_datasources 输出的状态片段。 */
    public Map<String, Object> status() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("state", state);
        out.put("lastError", lastError);
        out.put("checkedAt", checkedAt == null ? null : checkedAt.toString());
        return out;
    }

    @Override
    public void close() {
        dataSource.close();
    }
}
