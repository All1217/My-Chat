package com.mychat.apps.papertrade.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.apps.papertrade.trader.entity.po.PaperAiDecision;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 交易员决策编解码：非空/空/散文/DB 行四态。 */
class PaperTradeDecisionCodecTest {

    private final PaperTradeDecisionCodec codec =
            new PaperTradeDecisionCodec(new ObjectMapper());

    /** 显式空数组是合法批次。 */
    @Test
    void shouldAcceptExplicitEmptyBatch() {
        PaperTradeDecisionCodec.Batch batch = codec.parseRaw("{\"decisions\":[]}");

        assertThat(batch).isNotNull();
        assertThat(batch.decisionCount()).isZero();
        assertThat(batch.json()).contains("\"decisions\":[]");
    }

    /** 非空批次可解析。 */
    @Test
    void shouldParseNonEmptyBatch() {
        PaperTradeDecisionCodec.Batch batch = codec.parseRaw("""
                {"decisions":[{"action":"hold","symbol":"600519","confidence":0.3}]}
                """);

        assertThat(batch).isNotNull();
        assertThat(batch.decisionCount()).isEqualTo(1);
    }

    /** 散文无法判定。 */
    @Test
    void shouldReturnNullForProse() {
        assertThat(codec.parseRaw("OK，本轮无操作")).isNull();
    }

    /** DB 行能渲染成 canonical 批次。 */
    @Test
    void shouldRenderRows() {
        PaperAiDecision row = new PaperAiDecision();
        row.setAction("HOLD");
        row.setSymbol("600519");
        row.setQty(0);
        row.setConfidence(new BigDecimal("0.3"));
        row.setRationale("观望");
        row.setRisksJson("[]");

        PaperTradeDecisionCodec.Batch batch = codec.fromRows(List.of(row));

        assertThat(batch).isNotNull();
        assertThat(batch.decisionCount()).isEqualTo(1);
        assertThat(batch.json()).contains("600519");
    }
}
