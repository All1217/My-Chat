package com.mychat.apps.papertrade.trader.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mychat.apps.papertrade.trader.entity.po.PaperAiDecision;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface PaperAiDecisionMapper extends BaseMapper<PaperAiDecision> {

    /** 行锁读取决策，保证确认/忽略状态迁移原子。 */
    @Select("SELECT * FROM paper_ai_decision WHERE id = #{id} FOR UPDATE")
    PaperAiDecision selectByIdForUpdate(@Param("id") String id);
}
