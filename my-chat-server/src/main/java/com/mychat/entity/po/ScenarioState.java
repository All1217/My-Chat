package com.mychat.entity.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 长期记忆：用户在单个场景下的演进状态，按 {@code (user_key, scenario)} 唯一。
 * <p>
 * {@code state} 是 JSONB 列，Java 侧用 String 承载 JSON 原文，由
 * {@link com.mychat.mapper.ScenarioStateMapper} 的自定义 SQL 显式 CAST 写入 / 读出。
 * {@code version} 由服务层在「已存在」时递增，便于调用方判断状态是否变化。
 */
@Data
@TableName("scenario_state")
public class ScenarioState {

    @TableId(type = IdType.INPUT)
    private String id;

    @TableField("user_key")
    private String userKey;

    @TableField("scenario")
    private String scenario;

    /** 场景状态 JSON 原文（jsonb）。 */
    private String state;

    /** 乐观版本号：新建为 1，之后每写一次 +1。 */
    private Integer version;

    @TableField("updated_at")
    private OffsetDateTime updatedAt;
}
