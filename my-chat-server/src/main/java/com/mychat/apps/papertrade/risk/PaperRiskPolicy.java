package com.mychat.apps.papertrade.risk;

import com.mychat.apps.market.EtfPremiumClient;
import com.mychat.apps.papertrade.risk.entity.po.PaperRiskSettings;
import com.mychat.apps.papertrade.trader.entity.po.PaperAiDecision;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 平台固定风控参数：按普通股 / 境内 ETF / QDII ETF 读取运行时风控配置。
 * AI 提供的止盈、止损、持有天数、冷却天数一律不采用。
 */
@Component
@RequiredArgsConstructor
public class PaperRiskPolicy {

    private final PaperRiskSettingsService riskSettingsService;

    /** 某一类标的生效的退出与冷却参数。 */
    public record ExitPolicy(BigDecimal takeProfitPct, BigDecimal stopLossPct,
                             int maxHoldDays, int cooldownDays) {
    }

    /** 按代码与名称解析品种并返回平台参数。 */
    public ExitPolicy policyFor(String symbol, String name) {
        PaperRiskSettings risk = riskSettingsService.requireSettings();
        boolean etf = EtfPremiumClient.looksLikeEtf(symbol, name);
        boolean qdii = etf && EtfPremiumClient.looksLikeQdii(symbol, name);
        if (qdii) {
            return new ExitPolicy(
                    pct(risk.getQdiiTakeProfitPct(), 0.045),
                    pct(risk.getQdiiStopLossPct(), 0.03),
                    positive(risk.getQdiiMaxHoldDays(), 10),
                    nonNegative(risk.getCooldownDaysEtf(), 1));
        }
        if (etf) {
            return new ExitPolicy(
                    pct(risk.getEtfTakeProfitPct(), 0.03),
                    pct(risk.getEtfStopLossPct(), 0.02),
                    positive(risk.getEtfMaxHoldDays(), 15),
                    nonNegative(risk.getCooldownDaysEtf(), 1));
        }
        return new ExitPolicy(
                pct(risk.getStockTakeProfitPct(), 0.04),
                pct(risk.getStockStopLossPct(), 0.03),
                positive(risk.getStockMaxHoldDays(), 10),
                nonNegative(risk.getCooldownDaysStock(), 2));
    }

    /** 用平台参数覆盖买入决策上的风控字段，供闸门展示与审计。 */
    public void applyBuyPolicy(PaperAiDecision decision) {
        if (decision == null) {
            return;
        }
        ExitPolicy policy = policyFor(decision.getSymbol(), decision.getName());
        decision.setTakeProfitPct(policy.takeProfitPct());
        decision.setStopLossPct(policy.stopLossPct());
        decision.setMaxHoldDays(policy.maxHoldDays());
        decision.setCooldownDays(null);
    }

    private static BigDecimal pct(Double value, double fallback) {
        double v = value == null || value <= 0 ? fallback : value;
        return BigDecimal.valueOf(v).setScale(6, RoundingMode.HALF_UP);
    }

    private static int positive(Integer value, int fallback) {
        return value == null || value <= 0 ? fallback : value;
    }

    private static int nonNegative(Integer value, int fallback) {
        return value == null || value < 0 ? fallback : value;
    }
}
