package com.mychat.apps.papertrade.ledger;

import com.mychat.apps.market.entity.vo.KlinePointVO;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** 开盘价成交模型：单边滑点+半价差、日高低价夹取、成交量占比缩量。 */
public final class PaperTradePricing {

    private PaperTradePricing() {
    }

    /** 计算含滑点/价差的成交价，并夹取到当日最高最低价之间。 */
    public static BigDecimal executionPrice(BigDecimal open, BigDecimal high, BigDecimal low,
                                            String side, double slippageBps, double spreadBps) {
        if (open == null || open.compareTo(BigDecimal.ZERO) <= 0) {
            return null;
        }
        double bps = Math.max(0, slippageBps) + Math.max(0, spreadBps) / 2.0;
        BigDecimal factor = BigDecimal.ONE.add(BigDecimal.valueOf(bps)
                .divide(BigDecimal.valueOf(10000), 10, RoundingMode.HALF_UP));
        BigDecimal price = "SELL".equalsIgnoreCase(side)
                ? open.multiply(BigDecimal.ONE.subtract(factor.subtract(BigDecimal.ONE)))
                : open.multiply(factor);
        price = price.setScale(4, RoundingMode.HALF_UP);
        if (high != null && high.compareTo(BigDecimal.ZERO) > 0 && price.compareTo(high) > 0) {
            price = high.setScale(4, RoundingMode.HALF_UP);
        }
        if (low != null && low.compareTo(BigDecimal.ZERO) > 0 && price.compareTo(low) < 0) {
            price = low.setScale(4, RoundingMode.HALF_UP);
        }
        return price;
    }

    /** 估算当日可成交股数：优先成交额/收盘价，缺失时用成交量×数据源单位。 */
    public static long tradableShares(KlinePointVO bar, int volumeMultiplier) {
        if (bar == null) {
            return 0;
        }
        Double amount = bar.getAmount();
        Double close = bar.getClose();
        if (amount != null && amount > 0 && close != null && close > 0) {
            return (long) Math.floor(amount / close);
        }
        Long volume = bar.getVolume();
        if (volume == null || volume <= 0) {
            return 0;
        }
        return volume * Math.max(1, volumeMultiplier);
    }

    /** 按成交量占比上限计算实际可成交数量；A 股按 100 股整手向下取整。 */
    public static int maxFillQty(long tradableShares, double participationPct,
                                 int requestedQty, String side, boolean cn) {
        if (tradableShares <= 0 || participationPct <= 0 || requestedQty <= 0) {
            return 0;
        }
        long cap = (long) Math.floor(tradableShares * participationPct);
        int fill = (int) Math.min(requestedQty, cap);
        if (cn && "BUY".equalsIgnoreCase(side)) {
            if (fill < 100) {
                return 0;
            }
            fill = fill - (fill % 100);
        }
        return Math.max(fill, 0);
    }
}
