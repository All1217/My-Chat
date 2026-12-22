package com.mychat.apps.papertrade.analysis;

import com.mychat.apps.market.entity.vo.KlinePointVO;
import com.mychat.apps.market.entity.vo.MarketQuoteVO;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 四层低点判定：阈值、3/4 触发、数据不足 fail-closed 与未收盘 K 线过滤。 */
class PaperDipSignalEvaluatorTest {

    private final PaperDipSignalEvaluator evaluator = new PaperDipSignalEvaluator();
    private static final LocalDate END = LocalDate.of(2025, 7, 19);
    private static final LocalDateTime NOW = LocalDateTime.of(2025, 7, 20, 9, 0);

    /** 四层全部满足时触发。 */
    @Test
    void shouldTriggerWhenAllFourLayersPass() {
        MarketQuoteVO quote = quote(bars(80.5, 79.0, 1500L));

        PaperDipSignalEvaluator.DipEvaluation result = evaluator.evaluate(quote, NOW);

        assertThat(result.dataOk()).isTrue();
        assertThat(result.score()).isEqualTo(4);
        assertThat(result.triggered()).isTrue();
        assertThat(result.layers()).extracting(PaperDipSignalEvaluator.DipLayer::code)
                .containsExactly("TREND", "RSI2", "LOWER_BAND", "REVERSAL");
    }

    /** 四层满足 3 层（未出现收阳确认）仍触发。 */
    @Test
    void shouldTriggerAtThreeOfFour() {
        MarketQuoteVO quote = quote(bars(80.5, 81.0, 1500L));

        PaperDipSignalEvaluator.DipEvaluation result = evaluator.evaluate(quote, NOW);

        assertThat(result.dataOk()).isTrue();
        assertThat(result.score()).isEqualTo(3);
        assertThat(result.triggered()).isTrue();
    }

    /** 仅 2/4 通过时不触发。 */
    @Test
    void shouldNotTriggerAtTwoOfFour() {
        MarketQuoteVO quote = quote(bars(90.0, 89.0, 1500L));

        PaperDipSignalEvaluator.DipEvaluation result = evaluator.evaluate(quote, NOW);

        assertThat(result.dataOk()).isTrue();
        assertThat(result.score()).isEqualTo(2);
        assertThat(result.triggered()).isFalse();
    }

    /** 配置为 2/4 时，2 层通过即触发（账户设置可调）。 */
    @Test
    void shouldTriggerAtTwoOfFourWhenConfigured() {
        MarketQuoteVO quote = quote(bars(90.0, 89.0, 1500L));

        PaperDipSignalEvaluator.DipEvaluation result = evaluator.evaluate(quote, NOW, 2);

        assertThat(result.score()).isEqualTo(2);
        assertThat(result.triggered()).isTrue();
    }

    /** 历史不足 200 根时 fail-closed。 */
    @Test
    void shouldFailClosedWhenHistoryTooShort() {
        List<KlinePointVO> bars = new ArrayList<>(bars(80.5, 79.0, 1500L).subList(0, 120));
        MarketQuoteVO quote = quote(bars);

        PaperDipSignalEvaluator.DipEvaluation result = evaluator.evaluate(quote, NOW);

        assertThat(result.dataOk()).isFalse();
        assertThat(result.triggered()).isFalse();
        assertThat(result.layers()).isEmpty();
        assertThat(result.dataNote()).contains("不足");
    }

    /** 成交量缺失时 fail-closed，避免误触发。 */
    @Test
    void shouldFailClosedWhenVolumeMissing() {
        List<KlinePointVO> bars = bars(80.5, 79.0, 1500L);
        bars.get(bars.size() - 1).setVolume(null);

        PaperDipSignalEvaluator.DipEvaluation result = evaluator.evaluate(quote(bars), NOW);

        assertThat(result.dataOk()).isFalse();
        assertThat(result.triggered()).isFalse();
    }

    /** 盘中存在当日未收盘 K 线时应剔除，只用上一交易日。 */
    @Test
    void shouldIgnoreUnfinishedTodayBarBeforeClose() {
        List<KlinePointVO> bars = bars(80.5, 79.0, 1500L);
        bars.add(bar(END.plusDays(1), 80.5, 1.0, 1500L));
        LocalDateTime beforeClose = LocalDateTime.of(2025, 7, 20, 10, 0);

        PaperDipSignalEvaluator.DipEvaluation result = evaluator.evaluate(quote(bars), beforeClose);

        assertThat(result.dataOk()).isTrue();
        assertThat(result.tradeDate()).isEqualTo(END);
    }

    /**
     * 构造 200 根日 K：前段低位、后段平台，最后两日一跌一反弹。
     */
    private static List<KlinePointVO> bars(double lastClose, double lastOpen, Long lastVolume) {
        List<KlinePointVO> bars = new ArrayList<>();
        LocalDate start = END.minusDays(199);
        for (int i = 0; i < 180; i++) {
            bars.add(bar(start.plusDays(i), 60, 60, 500L));
        }
        for (int i = 180; i < 198; i++) {
            bars.add(bar(start.plusDays(i), 100, 100, 1000L));
        }
        bars.add(bar(start.plusDays(198), 98, 80, 1200L));
        bars.add(bar(start.plusDays(199), lastOpen, lastClose, lastVolume));
        return bars;
    }

    private static KlinePointVO bar(LocalDate date, double open, double close, Long volume) {
        return new KlinePointVO(date.toString(), open, close,
                Math.max(open, close), Math.min(open, close), volume, null, null);
    }

    private static MarketQuoteVO quote(List<KlinePointVO> bars) {
        MarketQuoteVO quote = new MarketQuoteVO();
        quote.setSymbol("600519");
        quote.setName("测试股票");
        quote.setHistory(bars);
        return quote;
    }
}
