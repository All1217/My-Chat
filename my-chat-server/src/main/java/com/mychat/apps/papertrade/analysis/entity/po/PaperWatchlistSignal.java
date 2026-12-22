package com.mychat.apps.papertrade.analysis.entity.po;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 自选股某一交易日的低点分层信号。 */
@TableName("paper_watchlist_signal")
@Data
public class PaperWatchlistSignal {

    @TableId(type = IdType.INPUT)
    private String id;

    private String symbol;

    private String name;

    @TableField("trade_date")
    private LocalDate tradeDate;

    @TableField("close_price")
    private BigDecimal closePrice;

    private Integer score;

    @TableField("layers_json")
    private String layersJson;

    private Boolean triggered;

    /** 2/4 观察名单（未达到触发层数）。 */
    private Boolean watch;

    @TableField("data_ok")
    private Boolean dataOk;

    @TableField("data_note")
    private String dataNote;

    @TableField("email_status")
    private String emailStatus;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}
