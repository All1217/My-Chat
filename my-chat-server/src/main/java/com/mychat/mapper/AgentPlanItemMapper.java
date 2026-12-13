package com.mychat.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mychat.entity.po.AgentPlanItem;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/** 待办账本 Mapper。 */
@Mapper
public interface AgentPlanItemMapper extends BaseMapper<AgentPlanItem> {

    /** 按 Run 与计划版本取账本，按项号排序。 */
    @Select("""
            SELECT * FROM agent_plan_item
            WHERE run_id = #{runId} AND plan_version = #{planVersion}
            ORDER BY item_no
            """)
    List<AgentPlanItem> listByRunVersion(@Param("runId") String runId,
                                        @Param("planVersion") int planVersion);

    /** 取某 Run 当前最大计划版本；无账本返回 0。 */
    @Select("SELECT COALESCE(MAX(plan_version), 0) FROM agent_plan_item WHERE run_id = #{runId}")
    int maxPlanVersion(@Param("runId") String runId);

    /** 把旧版本未完成的项整体标记为已作废。 */
    @Update("""
            UPDATE agent_plan_item
            SET status = 'DROPPED', superseded_by = #{newVersion}, updated_at = CURRENT_TIMESTAMP
            WHERE run_id = #{runId} AND plan_version = #{oldVersion} AND status <> 'DONE'
            """)
    int dropVersion(@Param("runId") String runId, @Param("oldVersion") int oldVersion,
                    @Param("newVersion") int newVersion);
}
