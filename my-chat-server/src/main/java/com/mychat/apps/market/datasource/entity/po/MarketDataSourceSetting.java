package com.mychat.apps.market.datasource.entity.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 全平台行情/ETF 溢价数据源配置。 */
@TableName("market_data_source_settings")
@Data
public class MarketDataSourceSetting {

    @TableId(value = "source_key", type = IdType.INPUT)
    private String sourceKey;

    private String kind;

    private String label;

    private Boolean enabled;

    @TableField("sort_order")
    private Integer sortOrder;

    @TableField("built_in")
    private Boolean builtIn;

    @TableField("updated_at")
    private LocalDateTime updatedAt;
}
