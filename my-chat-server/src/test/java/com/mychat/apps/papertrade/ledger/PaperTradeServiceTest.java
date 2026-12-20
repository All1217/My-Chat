package com.mychat.apps.papertrade.ledger;

import com.mychat.apps.market.MarketQuoteClient;
import com.mychat.apps.market.entity.vo.MarketQuoteVO;
import com.mychat.apps.papertrade.PaperTradeProperties;
import com.mychat.apps.papertrade.ledger.entity.dto.PaperOrderRequest;
import com.mychat.apps.papertrade.ledger.entity.po.PaperAccount;
import com.mychat.apps.papertrade.ledger.entity.po.PaperCooldown;
import com.mychat.apps.papertrade.ledger.entity.po.PaperOrder;
import com.mychat.apps.papertrade.ledger.entity.po.PaperPosition;
import com.mychat.apps.papertrade.ledger.entity.vo.PaperOrderVO;
import com.mychat.apps.papertrade.ledger.mapper.PaperAccountMapper;
import com.mychat.apps.papertrade.ledger.mapper.PaperCooldownMapper;
import com.mychat.apps.papertrade.ledger.mapper.PaperOrderMapper;
import com.mychat.apps.papertrade.ledger.mapper.PaperPositionMapper;
import com.mychat.apps.papertrade.risk.PaperRiskPolicy;
import com.mychat.apps.papertrade.risk.PaperRiskSettingsService;
import com.mychat.apps.papertrade.risk.entity.po.PaperRiskSettings;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** P0 账本：幂等、行锁入口、T+1 实时可卖、价格笼子与盘后守卫拒单。 */
class PaperTradeServiceTest {

    private PaperAccountMapper accountMapper;
    private PaperPositionMapper positionMapper;
    private PaperOrderMapper orderMapper;
    private PaperCooldownMapper cooldownMapper;
    private MarketQuoteClient quoteClient;
    private PaperRiskSettingsService riskSettingsService;
    private PaperRiskPolicy riskPolicy;
    private PaperTradingSessionGuard sessionGuard;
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
        props = new PaperTradeProperties();
        props.setInitialCash(new BigDecimal("1000000"));
        props.setCommissionRate(BigDecimal.ZERO);
        props.setStampDutyRate(BigDecimal.ZERO);
        props.setMinCommission(BigDecimal.ZERO);
        props.setPriceCollarPct(0.02);
        PaperRiskSettings risk = new PaperRiskSettings();
        risk.setLossStreakLimit(3);
        risk.setBuyPauseDays(2);
        when(riskSettingsService.requireSettings()).thenReturn(risk);
        when(riskPolicy.policyFor(any(), any())).thenReturn(new PaperRiskPolicy.ExitPolicy(
                new BigDecimal("0.040000"), new BigDecimal("0.030000"), 10, 2));
        when(sessionGuard.rejectReason(any(), any(), any())).thenReturn(null);
        service = newService(props);
    }

    private PaperTradeService newService(PaperTradeProperties properties) {
        return new PaperTradeService(accountMapper, positionMapper, orderMapper, cooldownMapper,
                quoteClient, properties, riskSettingsService, riskPolicy, sessionGuard);
    }

    @Test
    void buyFillsWithPlatformRiskPolicyAndLocksT1() {
        PaperAccount account = account(new BigDecimal("1000000"));
        when(accountMapper.selectByIdForUpdate(PaperAccount.DEFAULT_ID)).thenReturn(account);
        when(quoteClient.fetchFresh("600519", "1M")).thenReturn(quote(1700.0));
        when(positionMapper.selectByAccountAndSymbolForUpdate(PaperAccount.DEFAULT_ID, "600519")).thenReturn(null);

        PaperOrderVO vo = service.placeOrder(request("BUY", 100, null, null));

        assertEquals(PaperOrder.STATUS_FILLED, vo.getStatus());
        assertEquals(0, new BigDecimal("1700.0000").compareTo(vo.getFillPrice()));
        assertEquals(0, new BigDecimal("830000.0000").compareTo(account.getCash()));
        ArgumentCaptor<PaperPosition> posCap = ArgumentCaptor.forClass(PaperPosition.class);
        verify(positionMapper).insert(posCap.capture());
        PaperPosition saved = posCap.getValue();
        assertEquals(100, saved.getQty());
        assertEquals(100, saved.getLockedQty());
        assertEquals(LocalDate.now(ZoneId.of("Asia/Shanghai")), saved.getLockedBuyDate());
        assertEquals(0, new BigDecimal("0.04").compareTo(saved.getTakeProfitPct()));
        assertEquals(0, new BigDecimal("0.03").compareTo(saved.getStopLossPct()));
        assertEquals(10, saved.getMaxHoldDays());
        verify(quoteClient).fetchFresh("600519", "1M");
        verify(quoteClient, never()).fetch(anyString(), anyString());
    }

    @Test
    void buyRejectsWhenCashInsufficient() {
        PaperAccount account = account(new BigDecimal("1000"));
        when(accountMapper.selectByIdForUpdate(PaperAccount.DEFAULT_ID)).thenReturn(account);
        when(quoteClient.fetchFresh("600519", "1M")).thenReturn(quote(1700.0));

        PaperOrderVO vo = service.placeOrder(request("BUY", 100, null, null));

        assertEquals(PaperOrder.STATUS_REJECTED, vo.getStatus());
        assertTrue(vo.getRejectReason().contains("现金不足"));
        verify(positionMapper, never()).insert(any(PaperPosition.class));
        verify(orderMapper).insert(any(PaperOrder.class));
        assertEquals(0, new BigDecimal("1000").compareTo(account.getCash()));
    }

    @Test
    void buyChargesMinimumCommission() {
        props.setMinCommission(new BigDecimal("5"));
        PaperTradeService priced = newService(props);
        PaperAccount account = account(new BigDecimal("1000000"));
        when(accountMapper.selectByIdForUpdate(PaperAccount.DEFAULT_ID)).thenReturn(account);
        when(quoteClient.fetchFresh("600519", "1M")).thenReturn(quote(1700.0));
        when(positionMapper.selectByAccountAndSymbolForUpdate(PaperAccount.DEFAULT_ID, "600519")).thenReturn(null);

        PaperOrderVO vo = priced.placeOrder(request("BUY", 100, null, null));

        assertEquals(PaperOrder.STATUS_FILLED, vo.getStatus());
        assertEquals(0, new BigDecimal("5.0000").compareTo(vo.getFee()));
        assertEquals(0, new BigDecimal("829995.0000").compareTo(account.getCash()));
    }

    @Test
    void cnLotMustBeMultipleOf100() {
        PaperOrderRequest req = request("BUY", 50, null, null);
        assertThrows(IllegalArgumentException.class, () -> service.placeOrder(req));
    }

    /** 同一决策幂等键重复下单只返回原订单，不重复动账。 */
    @Test
    void sameDecisionIdempotencyKeyReturnsExistingOrder() {
        PaperOrder existing = new PaperOrder();
        existing.setId("ord-existing");
        existing.setAccountId(PaperAccount.DEFAULT_ID);
        existing.setSide("BUY");
        existing.setSymbol("600519");
        existing.setMarket("CN");
        existing.setQty(100);
        existing.setFillPrice(new BigDecimal("1700"));
        existing.setFee(BigDecimal.ZERO);
        existing.setStatus(PaperOrder.STATUS_FILLED);
        existing.setIdempotencyKey("decision:d1");
        when(orderMapper.selectOne(any())).thenReturn(existing);

        PaperOrderVO vo = service.placeOrder(request("BUY", 100, null, "decision:d1"));

        assertEquals("ord-existing", vo.getId());
        verify(accountMapper, never()).selectByIdForUpdate(anyString());
        verify(accountMapper, never()).updateById(any(PaperAccount.class));
        verify(positionMapper, never()).insert(any(PaperPosition.class));
    }

    /** 锁内二次幂等命中：并发场景下另一线程已落单，本线程直接返回原订单。 */
    @Test
    void idempotencyRecheckedAfterAccountLock() {
        PaperOrder existing = new PaperOrder();
        existing.setId("ord-race");
        existing.setAccountId(PaperAccount.DEFAULT_ID);
        existing.setSide("BUY");
        existing.setSymbol("600519");
        existing.setMarket("CN");
        existing.setQty(100);
        existing.setFillPrice(new BigDecimal("1700"));
        existing.setFee(BigDecimal.ZERO);
        existing.setStatus(PaperOrder.STATUS_FILLED);
        existing.setIdempotencyKey("decision:race");
        PaperAccount account = account(new BigDecimal("1000000"));
        when(accountMapper.selectByIdForUpdate(PaperAccount.DEFAULT_ID)).thenReturn(account);
        when(quoteClient.fetchFresh("600519", "1M")).thenReturn(quote(1700.0));
        when(orderMapper.selectOne(any())).thenReturn(null, existing);

        PaperOrderVO vo = service.placeOrder(request("BUY", 100, null, "decision:race"));

        assertEquals("ord-race", vo.getId());
        verify(accountMapper).selectByIdForUpdate(PaperAccount.DEFAULT_ID);
        verify(orderMapper, never()).insert(any(PaperOrder.class));
        verify(positionMapper, never()).insert(any(PaperPosition.class));
    }

    /** AI 参考价偏离执行价超过 2% 直接拒单。 */
    @Test
    void priceCollarRejectsAiOrder() {
        PaperAccount account = account(new BigDecimal("1000000"));
        when(accountMapper.selectByIdForUpdate(PaperAccount.DEFAULT_ID)).thenReturn(account);
        when(quoteClient.fetchFresh("600519", "1M")).thenReturn(quote(10.50));
        PaperOrderRequest req = request("BUY", 100, new BigDecimal("10.00"), "decision:d2");
        req.setSource(PaperOrder.SOURCE_AI);

        PaperOrderVO vo = service.placeOrder(req);

        assertEquals(PaperOrder.STATUS_REJECTED, vo.getStatus());
        assertTrue(vo.getRejectReason().startsWith("PRICE_COLLAR"));
        verify(positionMapper, never()).insert(any(PaperPosition.class));
    }

    /** 非盘后/休市/陈旧行情守卫拒单并落 REJECTED。 */
    @Test
    void sessionGuardRejectPersistsRejectedOrder() {
        PaperAccount account = account(new BigDecimal("1000000"));
        when(accountMapper.selectByIdForUpdate(PaperAccount.DEFAULT_ID)).thenReturn(account);
        when(quoteClient.fetchFresh("600519", "1M")).thenReturn(quote(1700.0));
        when(sessionGuard.rejectReason(any(), any(), any())).thenReturn("MARKET_CLOSED");

        PaperOrderVO vo = service.placeOrder(request("BUY", 100, null, null));

        assertEquals(PaperOrder.STATUS_REJECTED, vo.getStatus());
        assertTrue(vo.getRejectReason().startsWith("MARKET_CLOSED"));
        verify(positionMapper, never()).insert(any(PaperPosition.class));
        verify(orderMapper).insert(any(PaperOrder.class));
    }

    /** 当日买入锁定不可卖；次日按日期自动释放。 */
    @Test
    void t1AvailabilityIsDateBasedInvariant() {
        LocalDate today = LocalDate.of(2025, 7, 18);
        PaperPosition pos = new PaperPosition();
        pos.setQty(300);
        pos.setLockedQty(100);
        pos.setLockedBuyDate(today);
        assertEquals(200, PaperTradeService.availableQty(pos, today));
        assertEquals(300, PaperTradeService.availableQty(pos, today.plusDays(1)));
    }

    @Test
    void sellRejectsSameDayLockedShares() {
        PaperAccount account = account(new BigDecimal("1000"));
        when(accountMapper.selectByIdForUpdate(PaperAccount.DEFAULT_ID)).thenReturn(account);
        when(quoteClient.fetchFresh("600519", "1M")).thenReturn(quote(1700.0));
        PaperPosition pos = new PaperPosition();
        pos.setId("pos-1");
        pos.setAccountId(PaperAccount.DEFAULT_ID);
        pos.setSymbol("600519");
        pos.setQty(100);
        pos.setLockedQty(100);
        pos.setLockedBuyDate(LocalDate.now(ZoneId.of("Asia/Shanghai")));
        when(positionMapper.selectByAccountAndSymbolForUpdate(PaperAccount.DEFAULT_ID, "600519")).thenReturn(pos);

        PaperOrderVO vo = service.placeOrder(request("SELL", 100, null, "decision:sell-1"));

        assertEquals(PaperOrder.STATUS_REJECTED, vo.getStatus());
        assertTrue(vo.getRejectReason().contains("T+1"));
        verify(accountMapper, never()).updateById(any(PaperAccount.class));
    }

    @Test
    void sellNextDayUsesPlatformCooldownAndDoesNotNeedReleaseJob() {
        PaperAccount account = account(new BigDecimal("1000"));
        when(accountMapper.selectByIdForUpdate(PaperAccount.DEFAULT_ID)).thenReturn(account);
        when(quoteClient.fetchFresh("600519", "1M")).thenReturn(quote(1700.0));
        PaperPosition pos = new PaperPosition();
        pos.setId("pos-1");
        pos.setAccountId(PaperAccount.DEFAULT_ID);
        pos.setSymbol("600519");
        pos.setQty(100);
        pos.setLockedQty(100);
        pos.setLockedBuyDate(LocalDate.now(ZoneId.of("Asia/Shanghai")).minusDays(1));
        pos.setAvgCost(new BigDecimal("1600"));
        when(positionMapper.selectByAccountAndSymbolForUpdate(PaperAccount.DEFAULT_ID, "600519")).thenReturn(pos);
        when(cooldownMapper.selectOne(any())).thenReturn(null);

        PaperOrderVO vo = service.placeOrder(request("SELL", 100, null, "decision:sell-2"));

        assertEquals(PaperOrder.STATUS_FILLED, vo.getStatus());
        verify(positionMapper).deleteById("pos-1");
        verify(cooldownMapper).insert(any(PaperCooldown.class));
        assertEquals(0, new BigDecimal("171000").compareTo(account.getCash()));
    }

    private static PaperOrderRequest request(String side, int qty, BigDecimal refPrice, String idemKey) {
        PaperOrderRequest req = new PaperOrderRequest();
        req.setSymbol("600519");
        req.setSide(side);
        req.setQty(qty);
        req.setReferencePrice(refPrice);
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

    private static MarketQuoteVO quote(double last) {
        MarketQuoteVO q = new MarketQuoteVO();
        q.setSymbol("600519");
        q.setMarket("CN");
        q.setLastPrice(last);
        return q;
    }
}
