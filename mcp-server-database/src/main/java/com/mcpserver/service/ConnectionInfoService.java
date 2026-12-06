package com.mcpserver.service;

import com.mcpserver.config.DataSourceContext;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** 从 JDBC URL 解析连接摘要，并按数据源上下文产出工具响应里的 connection 块。 */
public final class ConnectionInfoService {

    private ConnectionInfoService() {
    }

    /** 工具响应里的 connection 块；每个字段都来自指定的数据源上下文。 */
    public static Map<String, Object> snapshot(DataSourceContext ctx) {
        Parsed parsed = parse(ctx.def().getJdbcUrl());
        Map<String, Object> out = new LinkedHashMap<>();
        // label 保留旧字段名（历史文档按 label 自检），值与 datasourceId 相同
        out.put("label", ctx.id());
        out.put("datasourceId", ctx.id());
        out.put("name", ctx.name());
        out.put("dialect", ctx.dialect());
        out.put("jdbcHost", parsed.host());
        out.put("jdbcPort", parsed.port());
        out.put("jdbcDatabase", parsed.database());
        out.put("schemaHint", parsed.schemaHint());
        out.put("readOnly", ctx.readOnly());
        out.put("maxRows", ctx.maxRows());
        out.put("maxCellLength", ctx.maxCellLength());
        out.put("queryTimeoutSeconds", ctx.queryTimeoutSeconds());
        return out;
    }

    /**
     * 解析 jdbc:postgresql://… 或 jdbc:mysql://…。
     * MySQL 无 currentSchema 时 schemaHint 取 URL 路径中的库名（可为空）。
     */
    static Parsed parse(String url) {
        if (!StringUtils.hasText(url)) {
            return new Parsed("postgresql", "", null, "", "public");
        }
        try {
            String raw = url.trim();
            String dialect = "postgresql";
            if (raw.toLowerCase(Locale.ROOT).startsWith("jdbc:mysql:")) {
                dialect = "mysql";
            } else if (raw.toLowerCase(Locale.ROOT).startsWith("jdbc:postgresql:")) {
                dialect = "postgresql";
            }
            String normalized = raw.startsWith("jdbc:") ? raw.substring(5) : raw;
            URI uri = URI.create(normalized);
            String host = uri.getHost() != null ? uri.getHost() : "";
            Integer port = uri.getPort() >= 0 ? uri.getPort() : null;
            String path = uri.getPath() != null ? uri.getPath() : "";
            String database = path.startsWith("/") ? path.substring(1) : path;
            if (database.contains("/")) {
                database = database.substring(0, database.indexOf('/'));
            }
            String schemaHint = "mysql".equals(dialect)
                    ? (StringUtils.hasText(database) ? database : "")
                    : "public";
            String query = uri.getQuery();
            if (StringUtils.hasText(query)) {
                for (String part : query.split("&")) {
                    int eq = part.indexOf('=');
                    if (eq > 0 && "currentSchema".equalsIgnoreCase(part.substring(0, eq))) {
                        schemaHint = part.substring(eq + 1);
                        break;
                    }
                }
            }
            return new Parsed(dialect, host, port, database, schemaHint);
        } catch (Exception e) {
            return new Parsed("unparsed", "unparsed", null, "", "public");
        }
    }

    record Parsed(String dialect, String host, Integer port, String database, String schemaHint) {
    }
}
