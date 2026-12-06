package com.mychat.apps.market.datasource.entity.vo;

/** 单源连通测试结果。 */
public record DataSourceTestVO(
        String sourceKey,
        boolean ok,
        long latencyMs,
        String message,
        String testedAt) {
}
