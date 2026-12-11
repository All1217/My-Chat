package com.mychat.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mychat.entity.po.UserProfile;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * 长期记忆：用户画像 Mapper。
 * <p>
 * jsonb 列不在实体上挂 TypeHandler，而由本接口的自定义 SQL 显式转换：
 * 写入 {@code CAST(#{preferences} AS jsonb)}，读取 {@code preferences::text}。
 * 这样 Java 侧可以用 String 承载 JSON 原文，又不会出现
 * 「列类型 jsonb，表达式类型 character varying」的 JDBC 参数类型错配。
 */
@Mapper
public interface UserProfileMapper extends BaseMapper<UserProfile> {

    /** 按业务用户键查画像；未建档返回 {@code null}。 */
    @Select("""
            SELECT id,
                   user_key     AS userKey,
                   display_name AS displayName,
                   preferences::text AS preferences,
                   notes,
                   updated_at   AS updatedAt
            FROM user_profile
            WHERE user_key = #{userKey}
            """)
    UserProfile selectByUserKey(@Param("userKey") String userKey);

    /** 新建画像；{@code preferences} 为 null 时写 JSONB NULL。 */
    @Insert("""
            INSERT INTO user_profile (id, user_key, display_name, preferences, notes, updated_at)
            VALUES (#{id}, #{userKey}, #{displayName},
                    CAST(#{preferences} AS jsonb), #{notes}, #{updatedAt})
            """)
    int insertProfile(UserProfile profile);

    /** 按 user_key 覆盖更新画像；字段为 null 即清空对应列。 */
    @Update("""
            UPDATE user_profile
            SET display_name = #{displayName},
                preferences  = CAST(#{preferences} AS jsonb),
                notes        = #{notes},
                updated_at   = #{updatedAt}
            WHERE user_key = #{userKey}
            """)
    int updateProfile(UserProfile profile);
}
