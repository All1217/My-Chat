package com.mychat.apps.papertrade.corporate;

import com.mychat.apps.papertrade.corporate.entity.po.PaperCorporateAction;
import com.mychat.apps.papertrade.corporate.entity.po.PaperCorporateActionApply;
import com.mychat.apps.papertrade.corporate.mapper.PaperCorporateActionApplyMapper;
import com.mychat.apps.papertrade.corporate.mapper.PaperCorporateActionMapper;
import com.mychat.apps.papertrade.ledger.PaperTradeService;
import com.mychat.apps.papertrade.ledger.entity.po.PaperAccount;
import com.mychat.apps.papertrade.ledger.entity.po.PaperCashLedger;
import com.mychat.apps.papertrade.ledger.entity.po.PaperPosition;
import com.mychat.apps.papertrade.ledger.mapper.PaperAccountMapper;
import com.mychat.apps.papertrade.ledger.mapper.PaperCashLedgerMapper;
import com.mychat.apps.papertrade.ledger.mapper.PaperPositionMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 公司行为：分红/送转/拆股/配股、幂等、时间边界。 */
class PaperCorporateActionServiceTest {

    private PaperCorporateActionMapper actionMapper;
    private PaperCorporateActionApplyMapper applyMapper;
    private PaperAccountMapper accountMapper;
    private PaperPositionMapper positionMapper;
    private PaperCashLedgerMapper cashLedgerMapper;
    private PaperTradeService tradeService;
    private PaperCorporateActionService service;
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 21);

    @BeforeEach
    void setUp() {
        actionMapper = mock(PaperCorporateActionMapper.class);
        applyMapper = mock(PaperCorporateActionApplyMapper.class);
        accountMapper = mock(PaperAccountMapper.class);
        positionMapper = mock(PaperPositionMapper.class);
        cashLedgerMapper = mock(PaperCashLedgerMapper.class);
        tradeService = mock(PaperTradeService.class);
        service = new PaperCorporateActionService(actionMapper, applyMapper, accountMapper,
                positionMapper, cashLedgerMapper, tradeService);
    }

    @Test
    void cashDividendAddsNetCashAndLedgerOnce() {
        PaperAccount account = account("1000");
        PaperPosition pos = position(100, "10");
        PaperCorporateAction event = event(PaperCorporateAction.TYPE_CASH_DIVIDEND);
        event.setCashPerShare(new BigDecimal("0.5"));
        event.setTaxRate(new BigDecimal("0.1"));
        when(tradeService.requireAccountForUpdate()).thenReturn(account);
        when(actionMapper.selectList(any())).thenReturn(List.of(event));
        when(applyMapper.selectOne(any())).thenReturn(null);
        when(positionMapper.selectByAccountAndSymbolForUpdate("default", "600519")).thenReturn(pos);

        int applied = service.applyDue(TODAY);

        assertThat(applied).isEqualTo(1);
        assertThat(account.getCash()).isEqualByComparingTo("1045.0000");
        ArgumentCaptor<PaperCashLedger> ledger = ArgumentCaptor.forClass(PaperCashLedger.class);
        verify(cashLedgerMapper).insert(ledger.capture());
        assertThat(ledger.getValue().getBizType()).isEqualTo("DIVIDEND");
        assertThat(ledger.getValue().getAmount()).isEqualByComparingTo("45.0000");
        ArgumentCaptor<PaperCorporateActionApply> applyCap = ArgumentCaptor.forClass(PaperCorporateActionApply.class);
        verify(applyMapper).insert(applyCap.capture());
        assertThat(applyCap.getValue().getStatus()).isEqualTo("APPLIED");
    }

    @Test
    void stockDividendScalesQtyAndCost() {
        PaperAccount account = account("1000");
        PaperPosition pos = position(100, "10");
        pos.setLockedQty(20);
        PaperCorporateAction event = event(PaperCorporateAction.TYPE_STOCK_DIVIDEND);
        event.setSharesPerShare(new BigDecimal("0.5"));
        when(tradeService.requireAccountForUpdate()).thenReturn(account);
        when(actionMapper.selectList(any())).thenReturn(List.of(event));
        when(positionMapper.selectByAccountAndSymbolForUpdate("default", "600519")).thenReturn(pos);

        service.applyDue(TODAY);

        assertThat(pos.getQty()).isEqualTo(150);
        assertThat(pos.getAvgCost()).isEqualByComparingTo("6.6667");
        assertThat(pos.getLockedQty()).isEqualTo(30);
        verify(positionMapper).updateById(pos);
    }

    @Test
    void splitScalesQtyAndCost() {
        PaperAccount account = account("1000");
        PaperPosition pos = position(100, "10");
        PaperCorporateAction event = event(PaperCorporateAction.TYPE_SPLIT);
        event.setSplitRatio(new BigDecimal("2"));
        when(tradeService.requireAccountForUpdate()).thenReturn(account);
        when(actionMapper.selectList(any())).thenReturn(List.of(event));
        when(positionMapper.selectByAccountAndSymbolForUpdate("default", "600519")).thenReturn(pos);

        service.applyDue(TODAY);

        assertThat(pos.getQty()).isEqualTo(200);
        assertThat(pos.getAvgCost()).isEqualByComparingTo("5.0000");
    }

    @Test
    void rightsSubscribesWhenCashEnough() {
        PaperAccount account = account("1000");
        PaperPosition pos = position(100, "10");
        PaperCorporateAction event = event(PaperCorporateAction.TYPE_RIGHTS);
        event.setRightsRatio(new BigDecimal("0.5"));
        event.setSubscriptionPrice(new BigDecimal("5"));
        when(tradeService.requireAccountForUpdate()).thenReturn(account);
        when(actionMapper.selectList(any())).thenReturn(List.of(event));
        when(positionMapper.selectByAccountAndSymbolForUpdate("default", "600519")).thenReturn(pos);

        service.applyDue(TODAY);

        assertThat(account.getCash()).isEqualByComparingTo("750.0000");
        assertThat(pos.getQty()).isEqualTo(150);
        assertThat(pos.getAvgCost()).isEqualByComparingTo("8.3333");
        ArgumentCaptor<PaperCashLedger> ledger = ArgumentCaptor.forClass(PaperCashLedger.class);
        verify(cashLedgerMapper).insert(ledger.capture());
        assertThat(ledger.getValue().getBizType()).isEqualTo("RIGHTS_SUBSCRIPTION");
    }

    @Test
    void rightsSkipsWhenCashInsufficient() {
        PaperAccount account = account("100");
        PaperPosition pos = position(100, "10");
        PaperCorporateAction event = event(PaperCorporateAction.TYPE_RIGHTS);
        event.setRightsRatio(new BigDecimal("0.5"));
        event.setSubscriptionPrice(new BigDecimal("5"));
        when(tradeService.requireAccountForUpdate()).thenReturn(account);
        when(actionMapper.selectList(any())).thenReturn(List.of(event));
        when(positionMapper.selectByAccountAndSymbolForUpdate("default", "600519")).thenReturn(pos);

        service.applyDue(TODAY);

        assertThat(account.getCash()).isEqualByComparingTo("100");
        assertThat(pos.getQty()).isEqualTo(100);
        ArgumentCaptor<PaperCorporateActionApply> applyCap = ArgumentCaptor.forClass(PaperCorporateActionApply.class);
        verify(applyMapper).insert(applyCap.capture());
        assertThat(applyCap.getValue().getStatus()).isEqualTo("INSUFFICIENT_CASH");
        verify(cashLedgerMapper, never()).insert(any(PaperCashLedger.class));
    }

    @Test
    void alreadyAppliedEventIsSkipped() {
        PaperAccount account = account("1000");
        PaperCorporateAction event = event(PaperCorporateAction.TYPE_CASH_DIVIDEND);
        event.setCashPerShare(new BigDecimal("0.5"));
        when(tradeService.requireAccountForUpdate()).thenReturn(account);
        when(actionMapper.selectList(any())).thenReturn(List.of(event));
        when(applyMapper.selectOne(any())).thenReturn(new PaperCorporateActionApply());

        assertThat(service.applyDue(TODAY)).isZero();
        assertThat(account.getCash()).isEqualByComparingTo("1000");
        verify(positionMapper, never()).updateById(any(PaperPosition.class));
    }

    @Test
    void positionOpenedAfterExDateGetsNothing() {
        PaperAccount account = account("1000");
        PaperPosition pos = position(100, "10");
        pos.setOpenedAt(LocalDateTime.of(2026, 12, 22, 10, 0));
        PaperCorporateAction event = event(PaperCorporateAction.TYPE_CASH_DIVIDEND);
        event.setCashPerShare(new BigDecimal("0.5"));
        when(tradeService.requireAccountForUpdate()).thenReturn(account);
        when(actionMapper.selectList(any())).thenReturn(List.of(event));
        when(positionMapper.selectByAccountAndSymbolForUpdate("default", "600519")).thenReturn(pos);

        service.applyDue(TODAY);

        assertThat(account.getCash()).isEqualByComparingTo("1000");
        ArgumentCaptor<PaperCorporateActionApply> applyCap = ArgumentCaptor.forClass(PaperCorporateActionApply.class);
        verify(applyMapper).insert(applyCap.capture());
        assertThat(applyCap.getValue().getStatus()).isEqualTo("NO_POSITION");
    }

    private static PaperAccount account(String cash) {
        PaperAccount a = new PaperAccount();
        a.setId("default");
        a.setCash(new BigDecimal(cash));
        return a;
    }

    private static PaperPosition position(int qty, String avgCost) {
        PaperPosition p = new PaperPosition();
        p.setId("pos-1");
        p.setAccountId("default");
        p.setSymbol("600519");
        p.setMarket("CN");
        p.setQty(qty);
        p.setLockedQty(0);
        p.setAvgCost(new BigDecimal(avgCost));
        p.setOpenedAt(LocalDateTime.of(2026, 12, 1, 10, 0));
        return p;
    }

    private static PaperCorporateAction event(String type) {
        PaperCorporateAction e = new PaperCorporateAction();
        e.setId("evt-" + type);
        e.setSymbol("600519");
        e.setMarket("CN");
        e.setExDate(TODAY);
        e.setType(type);
        e.setTaxRate(BigDecimal.ZERO);
        return e;
    }
}
