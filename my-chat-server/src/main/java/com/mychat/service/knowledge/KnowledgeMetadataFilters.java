package com.mychat.service.knowledge;

import com.mychat.service.knowledge.api.KnowledgeMetadataKeys;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 知识检索 metadata 过滤白名单与表达式构造。
 * <p>当前仅支持 {@code arc} 过滤（角色目录自动知识库按篇章隔离）；其它 key 仍明确拒绝。</p>
 */
public final class KnowledgeMetadataFilters {

    /** 篇章标识安全字符集：禁引号/空白，避免进入向量 FilterExpression 造成注入。 */
    private static final Pattern SAFE_ARC = Pattern.compile("^[A-Za-z0-9_\\-]{1,64}$");

    private KnowledgeMetadataFilters() {
    }

    /** 校验 metadataFilters 只含受支持的 key 且值合法；空/null 直接通过。 */
    public static void validate(Map<String, Object> filters) {
        if (filters == null || filters.isEmpty()) {
            return;
        }
        for (String key : filters.keySet()) {
            if (!KnowledgeMetadataKeys.ARC.equals(key)) {
                throw new IllegalArgumentException("暂不支持 metadata 过滤: " + key);
            }
            arcValues(filters);
        }
    }

    /** 解析 arc 过滤值（String 或集合），去重并校验安全字符集。 */
    public static List<String> arcValues(Map<String, Object> filters) {
        if (filters == null || filters.isEmpty()) {
            return List.of();
        }
        Object raw = filters.get(KnowledgeMetadataKeys.ARC);
        if (raw == null) {
            return List.of();
        }
        Set<String> values = new LinkedHashSet<>();
        if (raw instanceof String s) {
            addArcValue(values, s);
        } else if (raw instanceof Collection<?> collection) {
            for (Object item : collection) {
                if (item != null) {
                    addArcValue(values, String.valueOf(item));
                }
            }
        } else {
            throw new IllegalArgumentException("metadata 过滤 arc 仅支持字符串或字符串集合");
        }
        return new ArrayList<>(values);
    }

    /** 构造向量 SearchRequest 的 FilterExpression；无过滤时返回 null。 */
    public static String vectorExpression(Map<String, Object> filters) {
        List<String> arcs = arcValues(filters);
        if (arcs.isEmpty()) {
            return null;
        }
        if (arcs.size() == 1) {
            return KnowledgeMetadataKeys.ARC + " == '" + arcs.get(0) + "'";
        }
        StringBuilder expr = new StringBuilder("(");
        for (int i = 0; i < arcs.size(); i++) {
            if (i > 0) {
                expr.append(" || ");
            }
            expr.append(KnowledgeMetadataKeys.ARC).append(" == '").append(arcs.get(i)).append('\'');
        }
        return expr.append(')').toString();
    }

    private static void addArcValue(Set<String> values, String raw) {
        if (!StringUtils.hasText(raw)) {
            return;
        }
        String value = raw.trim();
        if (!SAFE_ARC.matcher(value).matches()) {
            throw new IllegalArgumentException("metadata 过滤 arc 非法: " + value);
        }
        values.add(value);
    }
}
