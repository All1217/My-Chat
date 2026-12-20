package com.mychat.apps.papertrade.corporate.entity.po;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 公司行为事件。 */
@TableName("paper_corporate_action")
@Data
public class PaperCorporateAction {

    public static final String TYPE_CASH_DIVIDEND = "CASH_DIVIDEND";
    public static final String TYPE_STOCK_DIVIDEND = "STOCK_DIVIDEND";
    public static final String TYPE_SPLIT = "SPLIT";
    public static final String TYPE_RIGHTS = "RIGHTS";

    @TableId(type = IdType.INPUT)
    private String id;
    private String symbol;
    private String market;
    private LocalDate exDate;
    private String type;
    private BigDecimal cashPerShare;
    private BigDecimal taxRate;
    private BigDecimal sharesPerShare;
    private BigDecimal splitRatio;
    private BigDecimal rightsRatio;
    private BigDecimal subscriptionPrice;
    private String note;
    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}
