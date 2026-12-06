package com.mychat.apps.market.datasource.entity.dto;

import java.util.List;

/** 数据源保存请求。 */
public record DataSourceUpdateRequest(List<SourceUpdate> sources) {

    /** 单源更新项。 */
    public record SourceUpdate(String sourceKey, boolean enabled, int sortOrder) {
    }
}
