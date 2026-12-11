package com.mychat.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mychat.entity.po.PerformanceHistory;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 长期记忆：历史表现 Mapper（只追加）。
 * <p>
 * jsonb 列由本接口自定义 SQL 显式转换（写 {@code CAST(#{metrics} AS jsonb)}、读 {@code metrics::text}）。
 */
@Mapper
public interface PerformanceHistoryMapper extends BaseMapper<PerformanceHistory> {

    /** 追加一条历史表现。 */
    @Insert("""
            INSERT INTO performance_history (id, user_key, scenario, run_id, score, metrics, created_at)
            VALUES (#{id}, #{userKey}, #{scenario}, #{runId}, #{score},
                    CAST(#{metrics} AS jsonb), #{createdAt})
            """)
    int insertHistory(PerformanceHistory history);

    /**
     * 按用户 + 场景取最近 {@code limit} 条，按记录时间倒序。
     * <p>
     * {@code limit} 由服务层校验并封顶，不直接暴露外部输入。
     */
    @Select("""
            SELECT id,
                   user_key   AS userKey,
                   scenario,
                   run_id     AS runId,
                   score,
                   metrics::text AS metrics,
                   created_at AS createdAt
            FROM performance_history
            WHERE user_key = #{userKey}
              AND scenario = #{scenario}
            ORDER BY created_at DESC
            LIMIT #{limit}
            """)
    List<PerformanceHistory> selectRecent(@Param("userKey") String userKey,
                                          @Param("scenario") String scenario,
                                          @Param("limit") int limit);
}
