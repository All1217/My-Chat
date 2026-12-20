package com.mychat.apps.papertrade.corporate.entity.po;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 公司行为应用记录。 */
@TableName("paper_corporate_action_apply")
@Data
public class PaperCorporateActionApply {

    @TableId(type = IdType.INPUT)
    private String id;
    private String eventId;
    private String accountId;
    private String symbol;
    private String status;
    private String detailsJson;
    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
}
