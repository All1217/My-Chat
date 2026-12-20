package com.mychat.apps.papertrade.ledger;

import com.mychat.apps.market.ResolvedSymbol;
import com.mychat.apps.papertrade.PaperTradeProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/** A 股/ETF/美股费用拆分与最低佣金。 */
class PaperFeeCalculatorTest {

    private PaperFeeCalculator calculator;
    private static final ResolvedSymbol CN = new ResolvedSymbol("600519", "CN", "1.600519");
    private static final ResolvedSymbol US = new ResolvedSymbol("AAPL", "US", "105.AAPL");

    @BeforeEach
    void setUp() {
        PaperTradeProperties props = new PaperTradeProperties();
        props.setCommissionRate(new BigDecimal("0.0003"));
        props.setMinCommission(new BigDecimal("5"));
        props.setStampDutyRate(new BigDecimal("0.0005"));
        props.setTransferFeeRate(new BigDecimal("0.00001"));
        calculator = new PaperFeeCalculator(props);
    }

    @Test
    void cnStockSellIncludesStampAndTransferFee() {
        var fee = calculator.calculate("SELL", CN, new BigDecimal("100000"), false);
        // commission 30, stamp 50, transfer 1
        assertThat(fee.commission()).isEqualByComparingTo("30.0000");
        assertThat(fee.stampDuty()).isEqualByComparingTo("50.0000");
        assertThat(fee.transferFee()).isEqualByComparingTo("1.0000");
        assertThat(fee.total()).isEqualByComparingTo("81.0000");
    }

    @Test
    void cnStockBuyHasNoStamp() {
        var fee = calculator.calculate("BUY", CN, new BigDecimal("100000"), false);
        assertThat(fee.commission()).isEqualByComparingTo("30.0000");
        assertThat(fee.stampDuty()).isZero();
        assertThat(fee.transferFee()).isEqualByComparingTo("1.0000");
        assertThat(fee.total()).isEqualByComparingTo("31.0000");
    }

    @Test
    void etfHasNoStampAndNoTransferFee() {
        var fee = calculator.calculate("SELL", CN, new BigDecimal("100000"), true);
        assertThat(fee.commission()).isEqualByComparingTo("30.0000");
        assertThat(fee.stampDuty()).isZero();
        assertThat(fee.transferFee()).isZero();
        assertThat(fee.total()).isEqualByComparingTo("30.0000");
    }

    @Test
    void minCommissionAppliesAndUsHasOnlyCommission() {
        var fee = calculator.calculate("BUY", US, new BigDecimal("1000"), false);
        assertThat(fee.commission()).isEqualByComparingTo("5.0000");
        assertThat(fee.stampDuty()).isZero();
        assertThat(fee.transferFee()).isZero();
        assertThat(fee.total()).isEqualByComparingTo("5.0000");
    }
}
