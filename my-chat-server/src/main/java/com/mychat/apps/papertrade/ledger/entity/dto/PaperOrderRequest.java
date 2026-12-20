package com.mychat.apps.papertrade.ledger.entity.dto;

import lombok.Data;

import java.math.BigDecimal;

/** 市价下单请求；止盈/止损/冷却由平台按品种策略固定写入。 */
@Data
public class PaperOrderRequest {

    private String symbol;
    private String side;
    private Integer qty;

    /** MANUAL / AI / EXIT，默认 MANUAL。 */
    private String source;

    /** 关联 AI 决策 ID。 */
    private String decisionId;

    /** 执行幂等键；AI/规则退出订单由服务端生成。 */
    private String idempotencyKey;

    /** AI 参考价，仅用于价格笼子校验。 */
    private BigDecimal referencePrice;

    /** 卖出原因：STOP_LOSS / TAKE_PROFIT / MAX_HOLD / AI / MANUAL。 */
    private String exitReason;
}
