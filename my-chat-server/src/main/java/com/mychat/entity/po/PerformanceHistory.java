package com.mychat.entity.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * 长期记忆：用户在某场景的一次历史表现（评分 + 指标明细），只追加。
 * <p>
 * {@code metrics} 是 JSONB 列，Java 侧用 String 承载 JSON 原文，由
 * {@link com.mychat.mapper.PerformanceHistoryMapper} 的自定义 SQL 显式 CAST 写入 / 读出。
 * {@code runId} 是逻辑引用（agent_run.id），不建外键，允许 Run 清理后保留历史。
 */
@Data
@TableName("performance_history")
public class PerformanceHistory {

    @TableId(type = IdType.INPUT)
    private String id;

    @TableField("user_key")
    private String userKey;

    @TableField("scenario")
    private String scenario;

    @TableField("run_id")
    private String runId;

    /** 综合评分；列类型 numeric(6,3)，可空。 */
    private BigDecimal score;

    /** 指标明细 JSON 原文（jsonb），可空。 */
    private String metrics;

    @TableField("created_at")
    private OffsetDateTime createdAt;
}
