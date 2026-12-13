package com.mychat.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mychat.entity.po.AgentMetaRun;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 元认知主账 Mapper。 */
@Mapper
public interface AgentMetaRunMapper extends BaseMapper<AgentMetaRun> {

    /** 按 runId 取主账；不存在返回 null。 */
    @Select("SELECT * FROM agent_meta_run WHERE id = #{runId}")
    AgentMetaRun findByRunId(@Param("runId") String runId);
}
