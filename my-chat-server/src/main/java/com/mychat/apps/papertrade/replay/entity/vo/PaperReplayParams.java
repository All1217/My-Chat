package com.mychat.apps.papertrade.replay.entity.vo;

import lombok.Data;

import java.math.BigDecimal;

/** 回放策略参数。 */
@Data
public class PaperReplayParams {
    private int shortMa = 5;
    private int longMa = 20;
    private int maxPositions = 2;
    private BigDecimal positionPct = new BigDecimal("0.5");
    private BigDecimal takeProfitPct = new BigDecimal("0.08");
    private BigDecimal stopLossPct = new BigDecimal("0.05");
    private int maxHoldBars = 20;
    private int cooldownBars = 3;

    /** 校验参数合法性；非法抛 IllegalArgumentException。 */
    public void validate() {
        if (shortMa < 2) {
            throw new IllegalArgumentException("短均线至少 2");
        }
        if (shortMa > 120 || longMa > 250) {
            throw new IllegalArgumentException("均线窗口过大（短均线 ≤120，长均线 ≤250）");
        }
        if (longMa <= shortMa) {
            throw new IllegalArgumentException("长均线必须大于短均线");
        }
        if (maxPositions < 1 || maxPositions > 5) {
            throw new IllegalArgumentException("最多持仓须在 1–5 之间");
        }
        if (positionPct == null || positionPct.compareTo(BigDecimal.ZERO) <= 0
                || positionPct.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException("单标的仓位须在 (0,1] 之间");
        }
        if (takeProfitPct == null || takeProfitPct.compareTo(BigDecimal.ZERO) <= 0
                || takeProfitPct.compareTo(BigDecimal.ONE) >= 0) {
            throw new IllegalArgumentException("止盈比例须在 (0,1) 之间");
        }
        if (stopLossPct == null || stopLossPct.compareTo(BigDecimal.ZERO) <= 0
                || stopLossPct.compareTo(BigDecimal.ONE) >= 0) {
            throw new IllegalArgumentException("止损比例须在 (0,1) 之间");
        }
        if (maxHoldBars < 1 || maxHoldBars > 250) {
            throw new IllegalArgumentException("最长持有交易日须在 1–250 之间");
        }
        if (cooldownBars < 0 || cooldownBars > 60) {
            throw new IllegalArgumentException("冷却交易日须在 0–60 之间");
        }
    }
}
