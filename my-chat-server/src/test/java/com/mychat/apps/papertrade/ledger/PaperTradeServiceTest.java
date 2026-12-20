package com.mychat.apps.papertrade.ledger;

import com.mychat.apps.market.MarketQuoteClient;
import com.mychat.apps.market.ResolvedSymbol;
import com.mychat.apps.papertrade.PaperTradeProperties;
import com.mychat.apps.papertrade.ledger.entity.dto.PaperOrderRequest;
import com.mychat.apps.papertrade.ledger.entity.po.PaperAccount;
import com.mychat.apps.papertrade.ledger.entity.po.PaperOrder;
import com.mychat.apps.papertrade.ledger.entity.po.PaperPosition;
import com.mychat.apps.papertrade.ledger.entity.vo.PaperOrderVO;
import com.mychat.apps.papertrade.ledger.mapper.PaperAccountMapper;
import com.mychat.apps.papertrade.ledger.mapper.PaperCashLedgerMapper;
import com.mychat.apps.papertrade.ledger.mapper.PaperCooldownMapper;
import com.mychat.apps.papertrade.ledger.mapper.PaperOrderMapper;
import com.mychat.apps.papertrade.ledger.mapper.PaperPositionMapper;
import com.mychat.apps.papertrade.ledger.mapper.PaperTradeFillMapper;
import com.mychat.apps.papertrade.corporate.mapper.PaperCorporateActionApplyMapper;
import com.mychat.apps.papertrade.risk.PaperRiskPolicy;
import com.mychat.apps.papertrade.risk.PaperRiskSettingsService;
import com.mychat.apps.papertrade.trader.mapper.PaperAiDecisionMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 挂单提交：目标开盘日、PENDING 不立即动账、幂等与取消。 */
class PaperTradeServiceTest {

    private PaperAccountMapper accountMapper;
    private PaperPositionMapper positionMapper;
    private PaperOrderMapper orderMapper;
    private PaperCooldownMapper cooldownMapper;
    private MarketQuoteClient quoteClient;
    private PaperRiskSettingsService riskSettingsService;
    private PaperRiskPolicy riskPolicy;
    private PaperTradingSessionGuard sessionGuard;
    private PaperAiDecisionMapper decisionMapper;
    private PaperTradeFillMapper fillMapper;
    private PaperCashLedgerMapper cashLedgerMapper;
    private PaperCorporateActionApplyMapper corporateApplyMapper;
    private PaperTradeProperties props;
    private PaperTradeService service;

    @BeforeEach
    void setUp() {
        accountMapper = mock(PaperAccountMapper.class);
        positionMapper = mock(PaperPositionMapper.class);
        orderMapper = mock(PaperOrderMapper.class);
        cooldownMapper = mock(PaperCooldownMapper.class);
        quoteClient = mock(MarketQuoteClient.class);
        riskSettingsService = mock(PaperRiskSettingsService.class);
        riskPolicy = mock(PaperRiskPolicy.class);
        sessionGuard = mock(PaperTradingSessionGuard.class);
        decisionMapper = mock(PaperAiDecisionMapper.class);
        fillMapper = mock(PaperTradeFillMapper.class);
        cashLedgerMapper = mock(PaperCashLedgerMapper.class);
        corporateApplyMapper = mock(PaperCorporateActionApplyMapper.class);
        props = new PaperTradeProperties();
        when(riskPolicy.policyFor(anyString(), any())).thenReturn(
                new PaperRiskPolicy.ExitPolicy(new BigDecimal("0.15"), new BigDecimal("0.08"), 5, 0));
        service = new PaperTradeService(accountMapper, positionMapper, orderMapper, cooldownMapper,
                quoteClient, props, riskSettingsService, riskPolicy, sessionGuard, decisionMapper,
                fillMapper, cashLedgerMapper, corporateApplyMapper);
    }

    @Test
    void cnOpenBeforeMarketTargetsSameDayAndAfterMovesToNextDay() {
        ResolvedSymbol cn = new ResolvedSymbol("600519", "CN", "1.600519");
        assertEquals(LocalDate.of(2026, 12, 21), service.targetTradeDate(
                cn, LocalDateTime.of(2026, 12, 21, 9, 0)));
        assertEquals(LocalDate.of(2026, 12, 22), service.targetTradeDate(
                cn, LocalDateTime.of(2026, 12, 21, 9, 31)));
    }

    @Test
    void usOpenUsesNewYorkClock() {
        ResolvedSymbol us = new ResolvedSymbol("AAPL", "US", "105.AAPL");
        ZonedDateTime preOpenNy = ZonedDateTime.of(2026, 12, 21, 9, 0, 0, 0, ZoneId.of("America/New_York"));
        ZonedDateTime postOpenNy = ZonedDateTime.of(2026, 12, 21, 10, 0, 0, 0, ZoneId.of("America/New_York"));
        LocalDateTime pre = preOpenNy.withZoneSameInstant(ZoneId.of("Asia/Shanghai")).toLocalDateTime();
        LocalDateTime post = postOpenNy.withZoneSameInstant(ZoneId.of("Asia/Shanghai")).toLocalDateTime();
        assertEquals(LocalDate.of(2026, 12, 21), service.targetTradeDate(us, pre));
        assertEquals(LocalDate.of(2026, 12, 22), service.targetTradeDate(us, post));
    }

    @Test
    void submitCreatesPendingWithoutTouchingCashOrPosition() {
        PaperAccount account = account(new BigDecimal("100000"));
        when(accountMapper.selectByIdForUpdate(PaperAccount.DEFAULT_ID)).thenReturn(account);

        PaperOrderVO vo = service.submitOrder(request("BUY", 100, null));

        assertEquals(PaperOrder.STATUS_PENDING, vo.getStatus());
        assertTrue(vo.getEarliestTradeDate() != null);
        ArgumentCaptor<PaperOrder> captor = ArgumentCaptor.forClass(PaperOrder.class);
        verify(orderMapper).insert(captor.capture());
        assertEquals(PaperOrder.STATUS_PENDING, captor.getValue().getStatus());
        assertEquals(PaperOrder.STATUS_PENDING, vo.getStatus());
        verify(accountMapper, never()).updateById(any(PaperAccount.class));
        verify(positionMapper, never()).insert(any(PaperPosition.class));
        verify(positionMapper, never()).updateById(any(PaperPosition.class));
    }

    @Test
    void duplicateIdempotencyReturnsExistingOrder() {
        PaperOrder existing = new PaperOrder();
        existing.setId("ord-existing");
        existing.setAccountId(PaperAccount.DEFAULT_ID);
        existing.setSide("BUY");
        existing.setSymbol("600519");
        existing.setMarket("CN");
        existing.setQty(100);
        existing.setFee(BigDecimal.ZERO);
        existing.setStatus(PaperOrder.STATUS_PENDING);
        existing.setIdempotencyKey("decision:d1");
        when(orderMapper.selectOne(any())).thenReturn(existing);

        PaperOrderVO vo = service.submitOrder(request("BUY", 100, "decision:d1"));

        assertEquals("ord-existing", vo.getId());
        verify(accountMapper, never()).selectByIdForUpdate(anyString());
        verify(orderMapper, never()).insert(any(PaperOrder.class));
    }

    @Test
    void cancelPendingOrderSucceeds() {
        PaperOrder pending = new PaperOrder();
        pending.setId("ord-1");
        pending.setAccountId(PaperAccount.DEFAULT_ID);
        pending.setStatus(PaperOrder.STATUS_PENDING);
        when(accountMapper.selectByIdForUpdate(PaperAccount.DEFAULT_ID)).thenReturn(account(new BigDecimal("1000")));
        when(orderMapper.selectById("ord-1")).thenReturn(pending);
        when(orderMapper.markCancelled("ord-1", "USER_CANCELLED：用户取消待成交订单")).thenReturn(1);

        PaperOrderVO vo = service.cancelOrder("ord-1");

        assertEquals(PaperOrder.STATUS_CANCELLED, vo.getStatus());
        verify(orderMapper).markCancelled("ord-1", "USER_CANCELLED：用户取消待成交订单");
        assertTrue(pending.getRejectReason().startsWith("USER_CANCELLED"));
    }

    @Test
    void cancelFilledOrderRejected() {
        PaperOrder filled = new PaperOrder();
        filled.setId("ord-2");
        filled.setStatus(PaperOrder.STATUS_FILLED);
        when(accountMapper.selectByIdForUpdate(PaperAccount.DEFAULT_ID)).thenReturn(account(new BigDecimal("1000")));
        when(orderMapper.selectById("ord-2")).thenReturn(filled);

        assertThrows(IllegalStateException.class, () -> service.cancelOrder("ord-2"));
    }

    @Test
    void cnLotMustBeMultipleOf100() {
        PaperOrderRequest req = request("BUY", 50, null);
        assertThrows(IllegalArgumentException.class, () -> service.submitOrder(req));
    }

    @Test
    void cnOddLotSellIsAllowed() {
        when(accountMapper.selectByIdForUpdate(PaperAccount.DEFAULT_ID)).thenReturn(account(new BigDecimal("1000")));
        PaperOrderRequest req = request("SELL", 120, null);
        assertEquals(PaperOrder.STATUS_PENDING, service.submitOrder(req).getStatus());
    }

    @Test
    void applyBuyUsesTradeDateForT1AndOpenedAt() {
        PaperAccount account = account(new BigDecimal("100000"));
        ResolvedSymbol cn = new ResolvedSymbol("600519", "CN", "1.600519");
        LocalDate tradeDate = LocalDate.of(2025, 1, 2);
        ArgumentCaptor<PaperPosition> captor = ArgumentCaptor.forClass(PaperPosition.class);

        service.applyBuy(account, cn, null, 100, new BigDecimal("10.0000"),
                new BigDecimal("1000.0000"), new BigDecimal("5.0000"), tradeDate);

        verify(positionMapper).insert(captor.capture());
        PaperPosition pos = captor.getValue();
        assertEquals(tradeDate, pos.getLockedBuyDate());
        assertEquals(tradeDate, pos.getOpenedAt().toLocalDate());
        assertEquals(new BigDecimal("10.0500"), pos.getAvgCost());
        assertEquals(100, pos.getLockedQty());
    }

    private static PaperOrderRequest request(String side, int qty, String idemKey) {
        PaperOrderRequest req = new PaperOrderRequest();
        req.setSymbol("600519");
        req.setSide(side);
        req.setQty(qty);
        req.setIdempotencyKey(idemKey);
        return req;
    }

    private static PaperAccount account(BigDecimal cash) {
        PaperAccount a = new PaperAccount();
        a.setId(PaperAccount.DEFAULT_ID);
        a.setName("默认模拟账户");
        a.setCash(cash);
        a.setInitialCash(new BigDecimal("1000000"));
        return a;
    }
}
