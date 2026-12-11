package com.mychat.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mychat.entity.po.ScenarioState;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * 长期记忆：场景状态 Mapper。
 * <p>
 * jsonb 列由本接口自定义 SQL 显式转换（写 {@code CAST(... AS jsonb)}、读 {@code state::text}）。
 * 版本号递增放在服务层：先读后写，已存在则 {@code version + 1}，
 * 单进程顺序写安全；并发首建由 {@code UNIQUE(user_key, scenario)} 兜底。
 */
@Mapper
public interface ScenarioStateMapper extends BaseMapper<ScenarioState> {

    /** 按用户 + 场景查状态；未建档返回 {@code null}。 */
    @Select("""
            SELECT id,
                   user_key   AS userKey,
                   scenario,
                   state::text AS state,
                   version,
                   updated_at AS updatedAt
            FROM scenario_state
            WHERE user_key = #{userKey}
              AND scenario = #{scenario}
            """)
    ScenarioState selectByUserAndScenario(@Param("userKey") String userKey,
                                          @Param("scenario") String scenario);

    /** 新建状态，version 由服务层置 1。 */
    @Insert("""
            INSERT INTO scenario_state (id, user_key, scenario, state, version, updated_at)
            VALUES (#{id}, #{userKey}, #{scenario},
                    CAST(#{state} AS jsonb), #{version}, #{updatedAt})
            """)
    int insertState(ScenarioState state);

    /** 按 (user_key, scenario) 覆盖状态与版本号。 */
    @Update("""
            UPDATE scenario_state
            SET state      = CAST(#{state} AS jsonb),
                version    = #{version},
                updated_at = #{updatedAt}
            WHERE user_key = #{userKey}
              AND scenario = #{scenario}
            """)
    int updateState(ScenarioState state);
}
