package com.mychat.apps.papertrade.ledger;

import com.mychat.apps.market.ResolvedSymbol;
import com.mychat.apps.papertrade.PaperTradeProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** 完整费用计算：A 股佣金+过户费+印花税，ETF 仅佣金，美股仅佣金。 */
@Component
@RequiredArgsConstructor
public class PaperFeeCalculator {

    private final PaperTradeProperties properties;

    /** 费用拆分；金额均保留 4 位小数。 */
    public record FeeBreakdown(BigDecimal commission, BigDecimal stampDuty,
                               BigDecimal transferFee, BigDecimal total) {
    }

    /** 按方向与品种计算费用。 */
    public FeeBreakdown calculate(String side, ResolvedSymbol resolved, BigDecimal notional, boolean etf) {
        BigDecimal amount = notional == null ? BigDecimal.ZERO : notional;
        BigDecimal commissionRate = properties.getCommissionRate() == null
                ? BigDecimal.ZERO : properties.getCommissionRate();
        BigDecimal commission = amount.multiply(commissionRate).setScale(4, RoundingMode.HALF_UP);
        BigDecimal min = properties.getMinCommission() == null
                ? BigDecimal.ZERO : properties.getMinCommission();
        if (commission.compareTo(min) < 0) {
            commission = min.setScale(4, RoundingMode.HALF_UP);
        }
        BigDecimal stamp = BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP);
        BigDecimal transfer = BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP);
        boolean cn = resolved != null && resolved.cn();
        if (cn && !etf) {
            BigDecimal transferRate = properties.getTransferFeeRate() == null
                    ? BigDecimal.ZERO : properties.getTransferFeeRate();
            transfer = amount.multiply(transferRate).setScale(4, RoundingMode.HALF_UP);
            if ("SELL".equalsIgnoreCase(side)) {
                BigDecimal stampRate = properties.getStampDutyRate() == null
                        ? BigDecimal.ZERO : properties.getStampDutyRate();
                stamp = amount.multiply(stampRate).setScale(4, RoundingMode.HALF_UP);
            }
        }
        BigDecimal total = commission.add(stamp).add(transfer).setScale(4, RoundingMode.HALF_UP);
        return new FeeBreakdown(commission, stamp, transfer, total);
    }
}
