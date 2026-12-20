package com.mychat.apps.papertrade.ledger;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.apps.market.MarketQuoteClient;
import com.mychat.apps.market.entity.vo.KlinePointVO;
import com.mychat.apps.market.entity.vo.MarketQuoteVO;
import com.mychat.apps.papertrade.PaperTradeProperties;
import com.mychat.apps.papertrade.corporate.PaperCorporateActionService;
import com.mychat.apps.papertrade.ledger.entity.po.PaperAccount;
import com.mychat.apps.papertrade.ledger.entity.po.PaperCashLedger;
import com.mychat.apps.papertrade.ledger.entity.po.PaperOrder;
import com.mychat.apps.papertrade.ledger.entity.po.PaperPosition;
import com.mychat.apps.papertrade.ledger.entity.po.PaperTradeFill;
import com.mychat.apps.papertrade.ledger.entity.vo.SettlementStatsVO;
import com.mychat.apps.papertrade.ledger.mapper.PaperAccountMapper;
import com.mychat.apps.papertrade.ledger.mapper.PaperCashLedgerMapper;
import com.mychat.apps.papertrade.ledger.mapper.PaperOrderMapper;
import com.mychat.apps.papertrade.ledger.mapper.PaperPositionMapper;
import com.mychat.apps.papertrade.ledger.mapper.PaperTradeFillMapper;
import com.mychat.apps.papertrade.research.PaperResearchService;
import com.mychat.apps.papertrade.trader.entity.po.PaperAiDecision;
import com.mychat.apps.papertrade.trader.mapper.PaperAiDecisionMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 次日开盘结算：目标日/滑点/缩量/费用/流水/拒单/FIFO。 */
class PaperOrderSettlementServiceTest {

    private static final LocalDate YESTERDAY = LocalDate.now(ZoneId.of("Asia/Shanghai")).minusDays(1);
    private PaperTradeService tradeService;
    private PaperOrderMapper orderMapper;
    private PaperTradeFillMapper fillMapper;
    private PaperCashLedgerMapper cashLedgerMapper;
    private PaperPositionMapper positionMapper;
    private PaperAccountMapper accountMapper;
    private MarketQuoteClient quoteClient;
    private PaperAiDecisionMapper decisionMapper;
    private PaperResearchService researchService;
    private PaperCorporateActionService corporateActionService;
    private PaperTradeProperties props;
    private PaperOrderSettlementService service;

    @BeforeEach
    void setUp() {
        tradeService = mock(PaperTradeService.class);
        orderMapper = mock(PaperOrderMapper.class);
        fillMapper = mock(PaperTradeFillMapper.class);
        cashLedgerMapper = mock(PaperCashLedgerMapper.class);
        positionMapper = mock(PaperPositionMapper.class);
        accountMapper = mock(PaperAccountMapper.class);
        quoteClient = mock(MarketQuoteClient.class);
        decisionMapper = mock(PaperAiDecisionMapper.class);
        researchService = mock(PaperResearchService.class);
        corporateActionService = mock(PaperCorporateActionService.class);
        props = new PaperTradeProperties();
        props.setCommissionRate(new BigDecimal("0.0003"));
        props.setMinCommission(new BigDecimal("5"));
        props.setStampDutyRate(new BigDecimal("0.0005"));
        props.setTransferFeeRate(new BigDecimal("0.00001"));
        props.setSlippageBps(5);
        props.setSpreadBps(2);
        props.setMaxVolumeParticipationPct(1.0);
        service = new PaperOrderSettlementService(tradeService, orderMapper, fillMapper,
                cashLedgerMapper, positionMapper, accountMapper, quoteClient, props,
                new PaperFeeCalculator(props), decisionMapper, researchService, corporateActionService);
        when(orderMapper.markFilled(any(PaperOrder.class))).thenReturn(1);
        when(orderMapper.markRejected(anyString(), anyString())).thenReturn(1);
    }

    @Test
    void fillsAtTargetOpenWithSlippageFeesAndCashLedger() {
        PaperAccount account = account("100000");
        PaperOrder order = pending("BUY", 100, YESTERDAY.toString(), null);
        when(orderMapper.selectList(any())).thenReturn(List.of(order));
        when(tradeService.requireAccountForUpdate()).thenReturn(account);
        when(tradeService.isInCooldown("default", "600519", YESTERDAY)).thenReturn(false);
        when(positionMapper.selectByAccountAndSymbolForUpdate("default", "600519")).thenReturn(null);
        when(quoteClient.fetchFresh("600519", "1M")).thenReturn(quote(YESTERDAY.toString(), 10, 11, 9, 1_000_000L, 10_000_000d));
        doAnswer(inv -> {
            account.setCash(account.getCash().subtract((BigDecimal) inv.getArgument(5))
                    .subtract((BigDecimal) inv.getArgument(6)));
            return null;
        }).when(tradeService).applyBuy(any(), any(), any(), anyInt(), any(), any(), any(), any());

        SettlementStatsVO stats = service.settleDue();

        assertThat(stats.filled()).isEqualTo(1);
        assertThat(order.getStatus()).isEqualTo(PaperOrder.STATUS_FILLED);
        assertThat(order.getFilledQty()).isEqualTo(100);
        assertThat(order.getFillPrice()).isEqualByComparingTo("10.0060");
        assertThat(order.getTradeDate()).isEqualTo(YESTERDAY);
        // 买入费用：佣金最低 5 + 过户费 0.0100
        assertThat(order.getFee()).isEqualByComparingTo("5.0100");
        ArgumentCaptor<PaperTradeFill> fillCap = ArgumentCaptor.forClass(PaperTradeFill.class);
        verify(fillMapper).insert(fillCap.capture());
        assertThat(fillCap.getValue().getTotalFee()).isEqualByComparingTo("5.0100");
        assertThat(fillCap.getValue().getCommission()).isEqualByComparingTo("5.0000");
        assertThat(fillCap.getValue().getOpenPrice()).isEqualByComparingTo("10.0000");
        ArgumentCaptor<PaperCashLedger> ledger = ArgumentCaptor.forClass(PaperCashLedger.class);
        verify(cashLedgerMapper, times(3)).insert(ledger.capture());
        assertThat(ledger.getAllValues()).extracting(PaperCashLedger::getBizType)
                .containsExactly("TRADE_BUY", "COMMISSION", "TRANSFER_FEE");
        assertThat(ledger.getAllValues().get(2).getBalanceAfter()).isEqualByComparingTo("98994.3900");
        assertThat(account.getCash()).isEqualByComparingTo("98994.3900");
        verify(researchService).applyFillValueTier("600519", "BUY");
    }

    @Test
    void volumeCapShrinksFilledQuantity() {
        PaperAccount account = account("100000");
        PaperOrder order = pending("BUY", 500, YESTERDAY.toString(), null);
        when(orderMapper.selectList(any())).thenReturn(List.of(order));
        when(tradeService.requireAccountForUpdate()).thenReturn(account);
        when(positionMapper.selectByAccountAndSymbolForUpdate("default", "600519")).thenReturn(null);
        // amount/close = 10000 shares, 1% = 100 shares
        when(quoteClient.fetchFresh("600519", "1M")).thenReturn(quote(YESTERDAY.toString(), 10, 11, 9, 100_000L, 100_000d));
        props.setMaxVolumeParticipationPct(0.01);
        service = new PaperOrderSettlementService(tradeService, orderMapper, fillMapper,
                cashLedgerMapper, positionMapper, accountMapper, quoteClient, props,
                new PaperFeeCalculator(props), decisionMapper, researchService, corporateActionService);
        when(orderMapper.markFilled(any(PaperOrder.class))).thenReturn(1);

        service.settleDue();

        assertThat(order.getStatus()).isEqualTo(PaperOrder.STATUS_FILLED);
        assertThat(order.getFilledQty()).isEqualTo(100);
        assertThat(order.getQty()).isEqualTo(500);
    }

    @Test
    void insufficientCashRejectsWithoutFillOrLedger() {
        PaperAccount account = account("500");
        PaperOrder order = pending("BUY", 100, YESTERDAY.toString(), null);
        when(orderMapper.selectList(any())).thenReturn(List.of(order));
        when(tradeService.requireAccountForUpdate()).thenReturn(account);
        when(quoteClient.fetchFresh("600519", "1M")).thenReturn(quote(YESTERDAY.toString(), 10, 11, 9, 1_000_000L, 10_000_000d));

        service.settleDue();

        assertThat(order.getStatus()).isEqualTo(PaperOrder.STATUS_REJECTED);
        assertThat(order.getRejectReason()).contains("现金不足");
        verify(fillMapper, never()).insert(any(PaperTradeFill.class));
        verify(cashLedgerMapper, never()).insert(any(PaperCashLedger.class));
        verify(tradeService, never()).applyBuy(any(), any(), any(), anyInt(), any(), any(), any(), any());
    }

    @Test
    void missingTargetBarStaysPending() {
        PaperOrder order = pending("BUY", 100, YESTERDAY.toString(), null);
        when(orderMapper.selectList(any())).thenReturn(List.of(order));
        when(tradeService.requireAccountForUpdate()).thenReturn(account("100000"));
        when(quoteClient.fetchFresh("600519", "1M")).thenReturn(quote(YESTERDAY.minusDays(3).toString(), 10, 11, 9, 1_000_000L, 10_000_000d));

        var stats = service.settleDue();

        assertThat(order.getStatus()).isEqualTo(PaperOrder.STATUS_PENDING);
        assertThat(stats.pending()).isEqualTo(1);
        verify(orderMapper, never()).markFilled(any(PaperOrder.class));
    }

    @Test
    void suspendedBarRejects() {
        PaperOrder order = pending("BUY", 100, YESTERDAY.toString(), null);
        when(orderMapper.selectList(any())).thenReturn(List.of(order));
        when(tradeService.requireAccountForUpdate()).thenReturn(account("100000"));
        when(quoteClient.fetchFresh("600519", "1M")).thenReturn(quote(YESTERDAY.toString(), 10, 10, 10, 0L, 0d));

        service.settleDue();

        assertThat(order.getStatus()).isEqualTo(PaperOrder.STATUS_REJECTED);
        assertThat(order.getRejectReason()).startsWith("SUSPENDED");
    }

    @Test
    void sellUsesTradeDateT1AndWritesRealizedPnl() {
        PaperAccount account = account("1000");
        PaperOrder order = pending("SELL", 100, YESTERDAY.toString(), null);
        PaperPosition pos = new PaperPosition();
        pos.setId("pos-1");
        pos.setAccountId("default");
        pos.setSymbol("600519");
        pos.setMarket("CN");
        pos.setQty(1000);
        pos.setAvgCost(new BigDecimal("10.0000"));
        pos.setLockedQty(100);
        pos.setLockedBuyDate(YESTERDAY);
        when(orderMapper.selectList(any())).thenReturn(List.of(order));
        when(tradeService.requireAccountForUpdate()).thenReturn(account);
        when(quoteClient.fetchFresh("600519", "1M")).thenReturn(quote(YESTERDAY.toString(), 10, 11, 9, 1_000_000L, 10_000_000d));
        when(positionMapper.selectByAccountAndSymbolForUpdate("default", "600519")).thenReturn(pos);

        service.settleDue();

        assertThat(order.getStatus()).isEqualTo(PaperOrder.STATUS_FILLED);
        // 卖出价 10 * (1 - 6bp) = 9.9940
        assertThat(order.getFillPrice()).isEqualByComparingTo("9.9940");
        ArgumentCaptor<PaperTradeFill> fillCap = ArgumentCaptor.forClass(PaperTradeFill.class);
        verify(fillMapper).insert(fillCap.capture());
        // realized = 100*(9.994-10) - (5 + 0.4997 + 0.0100)
        assertThat(fillCap.getValue().getRealizedPnl()).isEqualByComparingTo("-6.1097");
        verify(cashLedgerMapper, times(4)).insert(any(PaperCashLedger.class));
        verify(tradeService).applySell(any(), eq(pos), eq(100), any(), any(), eq(YESTERDAY));
    }

    @Test
    void sellRejectsWhenTradeDateSharesLocked() {
        PaperOrder order = pending("SELL", 100, YESTERDAY.toString(), null);
        PaperPosition pos = new PaperPosition();
        pos.setQty(100);
        pos.setLockedQty(100);
        pos.setLockedBuyDate(YESTERDAY);
        when(orderMapper.selectList(any())).thenReturn(List.of(order));
        when(tradeService.requireAccountForUpdate()).thenReturn(account("1000"));
        when(quoteClient.fetchFresh("600519", "1M")).thenReturn(quote(YESTERDAY.toString(), 10, 11, 9, 1_000_000L, 10_000_000d));
        when(positionMapper.selectByAccountAndSymbolForUpdate("default", "600519")).thenReturn(pos);

        service.settleDue();

        assertThat(order.getStatus()).isEqualTo(PaperOrder.STATUS_REJECTED);
        assertThat(order.getRejectReason()).contains("T+1");
    }

    @Test
    void aiPriceCollarCheckedAtSettlement() {
        PaperAccount account = account("100000");
        PaperOrder order = pending("BUY", 100, YESTERDAY.toString(), "decision-1");
        order.setSource(PaperOrder.SOURCE_AI);
        order.setReferencePrice(new BigDecimal("10.0000"));
        PaperAiDecision decision = new PaperAiDecision();
        decision.setId("decision-1");
        decision.setExecStatus(PaperAiDecision.EXEC_ORDERED);
        when(orderMapper.selectList(any())).thenReturn(List.of(order));
        when(tradeService.requireAccountForUpdate()).thenReturn(account);
        when(quoteClient.fetchFresh("600519", "1M")).thenReturn(quote(YESTERDAY.toString(), 10.5, 11, 9, 1_000_000L, 10_000_000d));
        when(decisionMapper.selectByIdForUpdate("decision-1")).thenReturn(decision);

        service.settleDue();

        assertThat(order.getStatus()).isEqualTo(PaperOrder.STATUS_REJECTED);
        assertThat(order.getRejectReason()).startsWith("PRICE_COLLAR");
        assertThat(decision.getExecStatus()).isEqualTo(PaperAiDecision.EXEC_REJECTED);
    }

    @Test
    void fifoRejectsSecondBuyWhenCashExhausted() {
        PaperAccount account = account("1500");
        PaperOrder first = pending("BUY", 100, YESTERDAY.toString(), null);
        first.setId("o1");
        PaperOrder second = pending("BUY", 100, YESTERDAY.toString(), null);
        second.setId("o2");
        when(orderMapper.selectList(any())).thenReturn(List.of(first, second));
        when(tradeService.requireAccountForUpdate()).thenReturn(account);
        when(positionMapper.selectByAccountAndSymbolForUpdate("default", "600519")).thenReturn(null);
        when(quoteClient.fetchFresh("600519", "1M")).thenReturn(quote(YESTERDAY.toString(), 10, 11, 9, 1_000_000L, 10_000_000d));
        doAnswer(inv -> {
            account.setCash(account.getCash().subtract((BigDecimal) inv.getArgument(5))
                    .subtract((BigDecimal) inv.getArgument(6)));
            return null;
        }).when(tradeService).applyBuy(any(), any(), any(), anyInt(), any(), any(), any(), any());

        service.settleDue();

        assertThat(first.getStatus()).isEqualTo(PaperOrder.STATUS_FILLED);
        assertThat(second.getStatus()).isEqualTo(PaperOrder.STATUS_REJECTED);
        assertThat(second.getRejectReason()).contains("现金不足");
    }

    @Test
    void noPendingOrdersStillAppliesDueCorporateActions() {
        PaperAccount account = account("1000");
        when(orderMapper.selectList(any())).thenReturn(List.of());
        when(tradeService.requireAccountForUpdate()).thenReturn(account);
        when(corporateActionService.applyDueForAccount(account, LocalDate.now(ZoneId.of("Asia/Shanghai"))))
                .thenReturn(1);

        SettlementStatsVO stats = service.settleDue();

        assertThat(stats.eventsApplied()).isEqualTo(1);
        verify(corporateActionService).applyDueForAccount(account, LocalDate.now(ZoneId.of("Asia/Shanghai")));
    }

    private static PaperAccount account(String cash) {
        PaperAccount a = new PaperAccount();
        a.setId("default");
        a.setName("default");
        a.setCash(new BigDecimal(cash));
        a.setInitialCash(new BigDecimal("100000"));
        return a;
    }

    private static PaperOrder pending(String side, int qty, String earliest, String decisionId) {
        PaperOrder o = new PaperOrder();
        o.setId("order-" + side + "-" + qty);
        o.setAccountId("default");
        o.setSide(side);
        o.setSymbol("600519");
        o.setMarket("CN");
        o.setQty(qty);
        o.setFee(BigDecimal.ZERO);
        o.setSource(PaperOrder.SOURCE_MANUAL);
        o.setDecisionId(decisionId);
        o.setStatus(PaperOrder.STATUS_PENDING);
        o.setEarliestTradeDate(LocalDate.parse(earliest));
        return o;
    }

    private static MarketQuoteVO quote(String date, double open, double high, double low,
                                       long volume, double amount) {
        MarketQuoteVO q = new MarketQuoteVO();
        q.setSymbol("600519");
        q.setMarket("CN");
        q.setVolumeMultiplier(1);
        q.setHistory(List.of(new KlinePointVO(date, open, 10.0, high, low, volume, amount, null)));
        return q;
    }
}
