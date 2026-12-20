package com.mychat.apps.papertrade.analysis.entity.po;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 模拟炒股“股市分析”自选股。 */
@TableName("paper_watchlist")
@Data
public class PaperWatchlistItem {

    @TableId(type = IdType.INPUT)
    private String symbol;

    private String name;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
}
