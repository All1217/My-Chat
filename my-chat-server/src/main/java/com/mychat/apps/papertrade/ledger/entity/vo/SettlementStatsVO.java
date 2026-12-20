package com.mychat.apps.papertrade.ledger.entity.vo;

/** 一轮挂单结算统计。 */
public record SettlementStatsVO(int processed, int filled, int rejected, int pending, int eventsApplied) {
}
