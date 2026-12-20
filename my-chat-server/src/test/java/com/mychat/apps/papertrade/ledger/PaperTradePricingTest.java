package com.mychat.apps.papertrade.ledger;

import com.mychat.apps.market.entity.vo.KlinePointVO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/** 下一交易日开盘价、滑点价差、高低价夹取与成交量占比。 */
class PaperTradePricingTest {

    @Test
    void buyPriceAddsSlippageAndHalfSpread() {
        // open 10.00, slip 5bp + half spread 1bp = 6bp -> 10.006
        assertThat(PaperTradePricing.executionPrice(
                new BigDecimal("10.00"), new BigDecimal("11.00"), new BigDecimal("9.00"),
                "BUY", 5, 2)).isEqualByComparingTo("10.0060");
    }

    @Test
    void sellPriceSubtractsSlippageAndHalfSpread() {
        assertThat(PaperTradePricing.executionPrice(
                new BigDecimal("10.00"), new BigDecimal("11.00"), new BigDecimal("9.00"),
                "SELL", 5, 2)).isEqualByComparingTo("9.9940");
    }

    @Test
    void executionPriceClampsToDailyHighLow() {
        assertThat(PaperTradePricing.executionPrice(
                new BigDecimal("10.00"), new BigDecimal("10.001"), new BigDecimal("9.00"),
                "BUY", 5, 2)).isEqualByComparingTo("10.0010");
        assertThat(PaperTradePricing.executionPrice(
                new BigDecimal("10.00"), new BigDecimal("11.00"), new BigDecimal("9.999"),
                "SELL", 5, 2)).isEqualByComparingTo("9.9990");
    }

    @Test
    void tradableSharesPrefersAmountOverClose() {
        KlinePointVO bar = new KlinePointVO("2026-12-21", 10.0, 10.0, 11.0, 9.0,
                100L, 5_000_000.0, null);
        assertThat(PaperTradePricing.tradableShares(bar, 100)).isEqualTo(500_000L);
    }

    @Test
    void tradableSharesFallsBackToVolumeMultiplier() {
        KlinePointVO bar = new KlinePointVO("2026-12-21", 10.0, 10.0, 11.0, 9.0,
                1000L, null, null);
        assertThat(PaperTradePricing.tradableShares(bar, 100)).isEqualTo(100_000L);
    }

    @Test
    void volumeParticipationCapsAndRoundsBoardLot() {
        // 1% of 50,000 = 500 shares -> cap order 800 to 500
        assertThat(PaperTradePricing.maxFillQty(50_000L, 0.01, 800, "BUY", true))
                .isEqualTo(500);
        // 1% of 9,900 = 99 -> below one lot -> 0
        assertThat(PaperTradePricing.maxFillQty(9_900L, 0.01, 800, "BUY", true))
                .isZero();
    }

    @Test
    void sellDoesNotRoundOddLotDown() {
        // 卖出 120 股零股，按成交量上限与委托量取小，不强制整手
        assertThat(PaperTradePricing.maxFillQty(50_000L, 0.01, 120, "SELL", true))
                .isEqualTo(120);
    }
}
