package com.mychat.apps.papertrade.ledger;

import com.mychat.apps.market.ResolvedSymbol;
import com.mychat.apps.market.entity.vo.KlinePointVO;
import com.mychat.apps.market.entity.vo.MarketQuoteVO;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 盘后执行守卫：盘前盘中、休市/陈旧、停牌与行情缺失。 */
class PaperTradingSessionGuardTest {

    private final PaperTradingSessionGuard guard = new PaperTradingSessionGuard();
    private static final ResolvedSymbol CN = new ResolvedSymbol("600519", "CN", "1.600519");
    private static final LocalDateTime AFTER_CLOSE = LocalDateTime.of(2025, 7, 18, 15, 6);

    @Test
    void shouldRejectBeforePostCloseWindow() {
        LocalDateTime before = LocalDateTime.of(2025, 7, 18, 14, 59);
        assertThat(guard.rejectReason(CN, quote("2025-07-18", 100L), before))
                .isEqualTo("OUTSIDE_TRADING_WINDOW");
    }

    @Test
    void shouldAllowCnAfterCloseWhenBarDateMatches() {
        assertThat(guard.rejectReason(CN, quote("2025-07-18", 100L), AFTER_CLOSE)).isNull();
    }

    @Test
    void shouldRejectHolidayOrStaleBar() {
        assertThat(guard.rejectReason(CN, quote("2025-07-17", 100L), AFTER_CLOSE))
                .isEqualTo("MARKET_CLOSED");
    }

    @Test
    void shouldRejectSuspendedBar() {
        assertThat(guard.rejectReason(CN, quote("2025-07-18", 0L), AFTER_CLOSE))
                .isEqualTo("SUSPENDED");
    }

    @Test
    void shouldRejectMissingQuote() {
        MarketQuoteVO noHistory = new MarketQuoteVO();
        assertThat(guard.rejectReason(CN, noHistory, AFTER_CLOSE))
                .isEqualTo("QUOTE_UNAVAILABLE");
    }

    @Test
    void shouldUseUsLocalPostCloseWindow() {
        ResolvedSymbol us = new ResolvedSymbol("AAPL", "US", "105.AAPL");
        ZonedDateTime ny = ZonedDateTime.of(2025, 7, 18, 16, 10, 0, 0, ZoneId.of("America/New_York"));
        LocalDateTime shanghai = ny.withZoneSameInstant(ZoneId.of("Asia/Shanghai")).toLocalDateTime();
        assertThat(guard.rejectReason(us, quote("2025-07-18", 100L), shanghai)).isNull();
    }

    private static MarketQuoteVO quote(String date, long volume) {
        MarketQuoteVO q = new MarketQuoteVO();
        q.setHistory(List.of(new KlinePointVO(date, 10.0, 10.0, 10.0, 10.0, volume, null, null)));
        return q;
    }
}
