package com.mcpserver.config;

import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 数据源 id 的归一化与容错解析。
 *
 * <p>AI 客户端常传入大小写不一致、带空格、只写方言名或只写前缀的 id，
 * 这里按「精确 → 唯一前缀 → 方言名 → 默认源」顺序兜底，全不命中时抛出含可用列表的错误，
 * 让调用方下一轮就能改对。
 */
public final class DataSourceIdResolver {

    private DataSourceIdResolver() {
    }

    /** 去首尾空白并转小写；null 视为空串。 */
    public static String normalize(String raw) {
        return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * 解析数据源 id。
     *
     * @param raw       调用方传入的原始值，可为空
     * @param knownIds  已注册的数据源 id（保留原始大小写）
     * @param dialectOf id → 方言，用于方言名兜底
     * @param defaultId 默认数据源 id，可为空
     * @return 命中的原始 id（与 knownIds 中某一项完全一致）
     */
    public static String resolve(String raw,
                                 Collection<String> knownIds,
                                 Map<String, String> dialectOf,
                                 String defaultId) {
        String wanted = normalize(raw);

        // 1) 未传：走默认源
        if (!StringUtils.hasText(wanted)) {
            if (StringUtils.hasText(defaultId)) {
                return defaultId;
            }
            throw new IllegalArgumentException("未指定数据源且未配置默认源，可用数据源: "
                    + joinIds(knownIds) + "；默认: 未配置");
        }

        // 2) 精确命中（大小写/空格已归一化）
        for (String id : knownIds) {
            if (normalize(id).equals(wanted)) {
                return id;
            }
        }

        // 3) 唯一前缀命中：pg → pg_local
        List<String> prefixHits = new ArrayList<>();
        for (String id : knownIds) {
            if (normalize(id).startsWith(wanted)) {
                prefixHits.add(id);
            }
        }
        if (prefixHits.size() == 1) {
            return prefixHits.get(0);
        }

        // 4) 方言名命中：postgres / postgresql / mysql，且该方言只有一个源
        String wantedDialect = normalizeDialect(wanted);
        List<String> dialectHits = new ArrayList<>();
        for (String id : knownIds) {
            if (wantedDialect.equals(normalizeDialect(dialectOf.get(id)))) {
                dialectHits.add(id);
            }
        }
        if (dialectHits.size() == 1) {
            return dialectHits.get(0);
        }

        // 5) 全不命中：错误信息必须自解释
        throw new IllegalArgumentException("未知数据源 id '" + (raw == null ? "" : raw.trim())
                + "'，可用数据源: " + joinIds(knownIds)
                + "；默认: " + (StringUtils.hasText(defaultId) ? defaultId : "未配置")
                + "。请调用 list_datasources 查看准确 id。");
    }

    /** postgres → postgresql，其余原样；用于方言名兜底。 */
    static String normalizeDialect(String dialect) {
        String d = normalize(dialect);
        if ("postgres".equals(d) || "pg".equals(d) || "pgsql".equals(d)) {
            return "postgresql";
        }
        return d;
    }

    /** 逗号拼接可用 id，保持配置顺序。 */
    private static String joinIds(Collection<String> knownIds) {
        Set<String> ids = new LinkedHashSet<>(knownIds);
        return ids.isEmpty() ? "（无）" : String.join(", ", ids);
    }
}
