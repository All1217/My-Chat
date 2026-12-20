package com.mychat.apps.papertrade.ledger;

import com.mychat.apps.market.ResolvedSymbol;
import com.mychat.apps.market.entity.vo.KlinePointVO;
import com.mychat.apps.market.entity.vo.MarketQuoteVO;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;

/**
 * 盘后收盘价模拟的统一执行守卫：只允许交易日收盘后下单，拦截节假日、停牌和陈旧行情。
 */
@Component
public class PaperTradingSessionGuard {

    private static final ZoneId CN_ZONE = ZoneId.of("Asia/Shanghai");
    private static final ZoneId US_ZONE = ZoneId.of("America/New_York");
    private static final LocalTime CN_READY = LocalTime.of(15, 5);
    private static final LocalTime US_READY = LocalTime.of(16, 5);

    /**
     * 返回拒绝原因；null 表示允许执行。shanghaiNow 使用上海本地时间，内部按市场转换。
     */
    public String rejectReason(ResolvedSymbol resolved, MarketQuoteVO quote, LocalDateTime shanghaiNow) {
        if (resolved == null) {
            return "QUOTE_UNAVAILABLE";
        }
        ZoneId zone = resolved.cn() ? CN_ZONE : US_ZONE;
        LocalDateTime shanghai = shanghaiNow == null ? LocalDateTime.now(CN_ZONE) : shanghaiNow;
        ZonedDateTime marketNow = shanghai.atZone(CN_ZONE).withZoneSameInstant(zone);
        LocalTime ready = resolved.cn() ? CN_READY : US_READY;
        if (marketNow.toLocalTime().isBefore(ready)) {
            return "OUTSIDE_TRADING_WINDOW";
        }
        List<KlinePointVO> history = quote == null ? null : quote.getHistory();
        if (history == null || history.isEmpty()) {
            return "QUOTE_UNAVAILABLE";
        }
        KlinePointVO last = history.get(history.size() - 1);
        LocalDate barDate = parseDate(last);
        if (barDate == null) {
            return "QUOTE_UNAVAILABLE";
        }
        // 盘后模式下，最新日 K 必须是该市场当天，否则视为休市或行情陈旧
        if (!barDate.equals(marketNow.toLocalDate())) {
            return "MARKET_CLOSED";
        }
        if (last.getVolume() == null) {
            return "QUOTE_UNAVAILABLE";
        }
        if (last.getVolume() <= 0) {
            return "SUSPENDED";
        }
        return null;
    }

    private static LocalDate parseDate(KlinePointVO bar) {
        if (bar == null || bar.getDate() == null || bar.getDate().isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(bar.getDate().trim());
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
