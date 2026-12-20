package com.mychat.apps.papertrade.risk;

import com.mychat.apps.papertrade.risk.entity.po.PaperRiskSettings;
import com.mychat.apps.papertrade.trader.entity.po.PaperAiDecision;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 平台固定风控参数：按普通股 / ETF / QDII 取配置并覆盖 AI 值。 */
class PaperRiskPolicyTest {

    @Test
    void shouldOverrideAiRiskParamsByAssetClass() {
        PaperRiskSettingsService service = mock(PaperRiskSettingsService.class);
        PaperRiskSettings risk = new PaperRiskSettings();
        risk.setStockTakeProfitPct(0.04);
        risk.setStockStopLossPct(0.03);
        risk.setStockMaxHoldDays(10);
        risk.setEtfTakeProfitPct(0.03);
        risk.setEtfStopLossPct(0.02);
        risk.setEtfMaxHoldDays(15);
        risk.setQdiiTakeProfitPct(0.045);
        risk.setQdiiStopLossPct(0.03);
        risk.setQdiiMaxHoldDays(10);
        risk.setCooldownDaysStock(2);
        risk.setCooldownDaysEtf(1);
        when(service.requireSettings()).thenReturn(risk);
        PaperRiskPolicy policy = new PaperRiskPolicy(service);

        PaperAiDecision stock = decision("600519", "贵州茅台");
        policy.applyBuyPolicy(stock);
        assertThat(stock.getTakeProfitPct()).isEqualByComparingTo("0.04");
        assertThat(stock.getStopLossPct()).isEqualByComparingTo("0.03");
        assertThat(stock.getMaxHoldDays()).isEqualTo(10);
        assertThat(stock.getCooldownDays()).isNull();

        PaperAiDecision etf = decision("510300", "沪深300ETF");
        policy.applyBuyPolicy(etf);
        assertThat(etf.getTakeProfitPct()).isEqualByComparingTo("0.03");
        assertThat(etf.getStopLossPct()).isEqualByComparingTo("0.02");
        assertThat(etf.getMaxHoldDays()).isEqualTo(15);

        PaperAiDecision qdii = decision("513100", "纳指ETF");
        policy.applyBuyPolicy(qdii);
        assertThat(qdii.getTakeProfitPct()).isEqualByComparingTo("0.045");
        assertThat(qdii.getStopLossPct()).isEqualByComparingTo("0.03");
        assertThat(policy.policyFor("513100", "纳指ETF").cooldownDays()).isEqualTo(1);
    }

    private static PaperAiDecision decision(String symbol, String name) {
        PaperAiDecision d = new PaperAiDecision();
        d.setSymbol(symbol);
        d.setName(name);
        // AI 给出的极端值必须被忽略
        d.setTakeProfitPct(new BigDecimal("0.9"));
        d.setStopLossPct(new BigDecimal("0.8"));
        d.setMaxHoldDays(999);
        d.setCooldownDays(99);
        return d;
    }
}
