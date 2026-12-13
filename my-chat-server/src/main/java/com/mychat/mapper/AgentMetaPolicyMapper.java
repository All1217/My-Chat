package com.mychat.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mychat.entity.po.AgentMetaPolicy;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 元认知权重策略 Mapper。 */
@Mapper
public interface AgentMetaPolicyMapper extends BaseMapper<AgentMetaPolicy> {

    /** 取场景当前 ACTIVE 策略；没有时返回 null 表示退回内置默认权重。 */
    @Select("""
            SELECT * FROM agent_meta_policy
            WHERE scenario = #{scenario} AND status = 'ACTIVE'
            LIMIT 1
            """)
    AgentMetaPolicy findActive(@Param("scenario") String scenario);
}
