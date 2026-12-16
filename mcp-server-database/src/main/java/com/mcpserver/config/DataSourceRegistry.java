package com.mcpserver.config;

import com.mcpserver.catalog.CatalogDialect;
import com.mcpserver.catalog.MysqlCatalogDialect;
import com.mcpserver.catalog.PostgresCatalogDialect;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Function;

/**
 * 多数据源注册表：按配置构建连接池与方言、解析工具传入的 id、启动并行探活、关闭时释放。
 *
 * <p>配置错误（id 为空/重复、jdbc-url 缺失、dialect 非法）在构造期抛异常，启动即失败；
 * default-id 配错只告警并回退第一个源；连接不可用只标记 state=down 并告警，不影响其他数据源。
 */
@Component
public class DataSourceRegistry implements ApplicationRunner, DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(DataSourceRegistry.class);

    /** id（原始大小写）→ 上下文，保持配置顺序。 */
    private final Map<String, DataSourceContext> contexts = new LinkedHashMap<>();

    /** 归一化 id → 原始 id，用于大小写不敏感去重。 */
    private final Map<String, String> normalizedIds = new LinkedHashMap<>();

    private final String defaultId;
    private final boolean probeOnStartup;
    private final int probeTimeoutSeconds;

    /** 读取配置并构建全部连接池；配置非法直接抛异常。 */
    public DataSourceRegistry(DatabaseMcpProperties properties) {
        this.probeOnStartup = properties.isProbeOnStartup();
        this.probeTimeoutSeconds = Math.max(1, properties.getProbeTimeoutSeconds());

        // 1) 逐个注册启用的数据源，校验 id 与 jdbc-url
        for (DataSourceDef def : properties.getDatasources()) {
            if (def == null || !def.isEnabled()) {
                continue;
            }
            String id = requireText(def.getId(), "app.database.datasources[].id");
            requireText(def.getJdbcUrl(), "数据源 " + id + " 的 jdbc-url");
            String normalized = DataSourceIdResolver.normalize(id);
            String previous = normalizedIds.putIfAbsent(normalized, id);
            if (previous != null) {
                throw new IllegalArgumentException("数据源 id 重复（大小写不敏感）：" + previous + " / " + id);
            }
            contexts.put(id, build(def, properties, id));
        }

        // 2) 解析默认源：未配置则取第一个，配错则报错
        this.defaultId = resolveDefaultId(properties.getDefaultId());

        // 3) 空清单不阻断启动，但要给出可操作的错误提示
        if (contexts.isEmpty()) {
            log.error("未配置任何数据源：请检查 mcp-server-database/datasources.yaml 的 app.database.datasources");
        } else {
            log.info("已注册 {} 个数据源：{}（默认 {}）", contexts.size(), contexts.keySet(), defaultId);
            List<String> writableIds = contexts.values().stream()
                    .filter(ctx -> !ctx.readOnly())
                    .map(DataSourceContext::id)
                    .toList();
            if (writableIds.isEmpty()) {
                log.info("所有数据源均为只读，写工具不可用");
            } else {
                log.warn("当前可写数据源：{}；写工具与 execute_ddl 会修改这些库，请确认客户端已开启逐次审批",
                        writableIds);
            }
        }
    }

    /** 启动后并行探活（可关闭）；失败只告警。 */
    @Override
    public void run(ApplicationArguments args) {
        if (!probeOnStartup || contexts.isEmpty()) {
            return;
        }
        probeAll();
    }

    /** 并行探活全部数据源，单个失败不影响其余。 */
    public void probeAll() {
        if (contexts.isEmpty()) {
            return;
        }
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(contexts.size(), 4));
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (DataSourceContext ctx : contexts.values()) {
                futures.add(pool.submit(() -> probe(ctx)));
            }
            for (Future<?> future : futures) {
                try {
                    future.get();
                } catch (Exception e) {
                    log.warn("探活任务异常：{}", e.getMessage());
                }
            }
        } finally {
            pool.shutdownNow();
        }
    }

    /** 单源探活：SELECT 1，成功标记 up，失败标记 down 并记原因。 */
    private void probe(DataSourceContext ctx) {
        try {
            // 用独立 JdbcTemplate，避免把 3 秒的探活超时写到共享模板上（会影响后续写操作）
            JdbcTemplate probeTemplate = new JdbcTemplate(ctx.dataSource());
            probeTemplate.setQueryTimeout(probeTimeoutSeconds);
            probeTemplate.queryForObject("SELECT 1", Integer.class);
            ctx.markUp();
            log.info("[datasource] {}（{}）探活成功", ctx.id(), ctx.dialect());
        } catch (Exception e) {
            String reason = rootMessage(e);
            ctx.markDown(reason);
            log.warn("[datasource] {}（{}）探活失败：{}", ctx.id(), ctx.dialect(), reason);
        }
    }

    /** 全部启用中的数据源（配置顺序）。 */
    public List<DataSourceContext> all() {
        return new ArrayList<>(contexts.values());
    }

    /**
     * 按调用方传入的 id 取上下文；支持空值走默认、大小写、唯一前缀与方言名。
     *
     * @throws IllegalArgumentException 无可用数据源或 id 无法解析
     */
    public DataSourceContext get(String rawId) {
        if (contexts.isEmpty()) {
            throw new IllegalStateException("未配置任何数据源，请检查 mcp-server-database/datasources.yaml");
        }
        String resolved = DataSourceIdResolver.resolve(rawId, contexts.keySet(), dialectMap(), defaultId);
        return contexts.get(resolved);
    }

    /**
     * 在指定数据源上执行一次调用，成功即标记该源可用。
     *
     * <p>失败不改状态：SQL 写错、表不存在属于调用方错误，不能据此把整个源判成不可用。
     *
     * @throws IllegalArgumentException 无可用数据源或 id 无法解析
     */
    public <T> T call(String rawId, Function<DataSourceContext, T> action) {
        DataSourceContext ctx = get(rawId);
        T result = action.apply(ctx);
        ctx.markUp();
        return result;
    }

    /** 默认数据源；未配置任何源时为 null。 */
    public DataSourceContext getDefault() {
        return defaultId == null ? null : contexts.get(defaultId);
    }

    /** 默认数据源 id；未配置时为 null。 */
    public String defaultId() {
        return defaultId;
    }

    /** 是否一个源都没配。 */
    public boolean isEmpty() {
        return contexts.isEmpty();
    }

    /** 关闭全部连接池。 */
    @Override
    public void destroy() {
        contexts.values().forEach(ctx -> {
            try {
                ctx.close();
            } catch (Exception e) {
                log.debug("关闭数据源 {} 失败：{}", ctx.id(), e.getMessage());
            }
        });
    }

    /** 构建单个数据源的连接池、JdbcTemplate 与方言。 */
    private DataSourceContext build(DataSourceDef def, DatabaseMcpProperties properties, String id) {
        String dialect = resolveDialect(def, id);
        int timeout = def.getQueryTimeoutSeconds() != null
                ? Math.max(1, def.getQueryTimeoutSeconds())
                : Math.max(1, properties.getQueryTimeoutSeconds());

        // 1) Hikari 池：initializationFailTimeout=-1 保证「库没开」不会让服务起不来
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(def.getJdbcUrl());
        if (StringUtils.hasText(def.getUsername())) {
            config.setUsername(def.getUsername());
        }
        config.setPassword(def.getPassword() == null ? "" : def.getPassword());
        config.setPoolName("mcpdb-" + id);
        config.setMaximumPoolSize(3);
        config.setMinimumIdle(0);
        config.setConnectionTimeout(3000);
        config.setValidationTimeout(2000);
        config.setInitializationFailTimeout(-1);
        HikariDataSource dataSource = new HikariDataSource(config);

        // 2) JdbcTemplate 与方言绑定同一个池
        JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);
        jdbcTemplate.setQueryTimeout(timeout);
        CatalogDialect catalogDialect = "mysql".equals(dialect)
                ? new MysqlCatalogDialect(jdbcTemplate)
                : new PostgresCatalogDialect(jdbcTemplate);

        // 3) 按源覆盖策略，未覆盖的继承全局
        boolean readOnly = def.getReadOnly() != null ? def.getReadOnly() : properties.isReadOnly();
        int maxRows = def.getMaxRows() != null ? Math.max(1, def.getMaxRows()) : Math.max(1, properties.getMaxRows());
        int maxCellLength = def.getMaxCellLength() != null
                ? Math.max(1, def.getMaxCellLength())
                : Math.max(1, properties.getMaxCellLength());
        return new DataSourceContext(def, id, dialect, dataSource, jdbcTemplate, catalogDialect,
                readOnly, maxRows, maxCellLength, timeout);
    }

    /** 方言取配置值，缺省按 jdbc-url 前缀推断。 */
    private String resolveDialect(DataSourceDef def, String id) {
        String configured = def.getDialect();
        if (StringUtils.hasText(configured)) {
            String normalized = DataSourceIdResolver.normalizeDialect(configured);
            if ("mysql".equals(normalized) || "postgresql".equals(normalized)) {
                return normalized;
            }
            throw new IllegalArgumentException("数据源 " + id + " 的 dialect 只支持 postgresql / mysql，当前："
                    + configured);
        }
        String url = def.getJdbcUrl().trim().toLowerCase(Locale.ROOT);
        return url.startsWith("jdbc:mysql:") ? "mysql" : "postgresql";
    }

    /**
     * 默认源：空配置取第一个；其余走与工具参数相同的容错解析（大小写 / 唯一前缀 / 方言名）。
     * 实在解析不出来时告警并回退第一个源——默认源配错不该让整个服务起不来。
     */
    private String resolveDefaultId(String configured) {
        if (contexts.isEmpty()) {
            return null;
        }
        String first = contexts.keySet().iterator().next();
        if (!StringUtils.hasText(configured)) {
            return first;
        }
        try {
            return DataSourceIdResolver.resolve(configured, contexts.keySet(), dialectMap(), null);
        } catch (IllegalArgumentException e) {
            log.warn("app.database.default-id 无法解析为已配置的数据源：{}，已回退为第一个源 {}（可用数据源：{}）",
                    configured, first, String.join(", ", contexts.keySet()));
            return first;
        }
    }

    /** id → 方言，供解析器做方言名兜底。 */
    private Map<String, String> dialectMap() {
        Map<String, String> map = new LinkedHashMap<>();
        contexts.forEach((id, ctx) -> map.put(id, ctx.dialect()));
        return map;
    }

    /** 必填文本校验。 */
    private static String requireText(String value, String field) {
        if (!StringUtils.hasText(value)) {
            throw new IllegalArgumentException("配置缺失：" + field + " 不能为空");
        }
        return value.trim();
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
