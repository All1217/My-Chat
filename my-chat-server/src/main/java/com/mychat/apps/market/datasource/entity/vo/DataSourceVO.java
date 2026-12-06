package com.mychat.apps.market.datasource.entity.vo;

/** 数据源配置视图。 */
public record DataSourceVO(
        String sourceKey,
        String label,
        String kind,
        String description,
        boolean enabled,
        int sortOrder,
        boolean builtIn) {
}
