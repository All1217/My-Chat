package com.mychat.entity.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 长期记忆：用户画像（偏好 / 备注），按 {@code user_key} 唯一。
 * <p>
 * {@code preferences} 是 JSONB 列，Java 侧用 String 承载 JSON 原文：
 * 写由 {@link com.mychat.mapper.UserProfileMapper} 的自定义 SQL 以
 * {@code CAST(#{preferences} AS jsonb)} 完成，读时以 {@code preferences::text} 取出，
 * 避免 JDBC varchar 参数直接写 jsonb 列时的类型错配。
 * <p>
 * 时间列是 {@code TIMESTAMPTZ}，对应 {@link OffsetDateTime}（与 ChatSessionSummary 同口径）。
 */
@Data
@TableName("user_profile")
public class UserProfile {

    @TableId(type = IdType.INPUT)
    private String id;

    @TableField("user_key")
    private String userKey;

    @TableField("display_name")
    private String displayName;

    /** 偏好画像 JSON 原文（jsonb；空值表示未设置）。 */
    private String preferences;

    /** 自由文本备注。 */
    private String notes;

    @TableField("updated_at")
    private OffsetDateTime updatedAt;
}
